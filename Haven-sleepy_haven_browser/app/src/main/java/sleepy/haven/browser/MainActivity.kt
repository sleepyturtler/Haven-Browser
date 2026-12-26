package sleepy.haven.browser

import sleepy.haven.browser.data.NodeMove
import sleepy.haven.browser.util.ScreenOrientation
import android.content.res.Configuration
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import sleepy.haven.browser.ui.motion.rememberReducedMotion
import sleepy.haven.browser.ui.motion.springStiffness
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import sleepy.haven.browser.review.PlayInAppReview
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.AppViewModel
import sleepy.haven.browser.ui.browser.BrowserPages
import sleepy.haven.browser.ui.components.DefaultBrowser
import sleepy.haven.browser.ui.components.openURLExternally
import sleepy.haven.browser.ui.screens.MiniBrowserScreen
import sleepy.haven.browser.ui.screens.MozillaSignInScreen
import sleepy.haven.browser.ui.screens.SpaceTabActions
import sleepy.haven.browser.ui.screens.incomingWebLink
import sleepy.haven.browser.ui.sheets.SettingsSheet
import sleepy.haven.browser.ui.sheets.SignInHelpSheet
import sleepy.haven.browser.ui.sheets.SyncedActivitySheet
import sleepy.haven.browser.ui.sheets.UpdateDialog
import sleepy.haven.browser.ui.sheets.WhatsNewSheet
import sleepy.haven.browser.ui.sheets.ContentBlockingSetupScreen
import sleepy.haven.browser.data.ContentBlocking
import sleepy.haven.browser.data.OnboardingStore
import sleepy.haven.browser.data.OpenPagesStore
import sleepy.haven.browser.ui.screens.OnboardingScreen
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import sleepy.haven.browser.ui.sheets.ZenSheet
import sleepy.haven.browser.ui.theme.ZenTheme
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import android.view.WindowManager
import android.os.Build

/** The browser comes up like a cover: it settles without a bounce. */
private val BrowserCoverIn = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = springStiffness(0.45),
    visibilityThreshold = 0.001f,
)
private val BrowserCoverOut = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = springStiffness(0.35),
    visibilityThreshold = 0.001f,
)

/**
 * Lets the expensive frames of a change pass before a move starts timing
 * itself: waits for two quick frames in a row, a third of a second at most.
 */
private suspend fun awaitSettledFrames() {
    val start = withFrameNanos { it }
    var last = start
    var quick = 0
    while (true) {
        val now = withFrameNanos { it }
        quick = if (now - last < 25_000_000L) quick + 1 else 0
        last = now
        // A screen that only manages 30 Hz never has quick frames: give up in time.
        if (quick >= 2 || now - start >= 333_000_000L) return
    }
}

/** The browser being open. The pages live in [BrowserPages]; [url] reopens one after the process died. */
private data class BrowserLaunch(
    val url: String?,
    val title: String?,
    val overview: Boolean,
    /**
     * Tells two launches apart, even when they name the same address: each is
     * its own browser instead of inheriting the last one's screen.
     */
    val id: String = UUID.randomUUID().toString(),
)

/** Keeps an open browser across configuration changes (theme, font size, locale). */
private val BrowserLaunchSaver = listSaver<BrowserLaunch?, Any?>(
    save = { launch ->
        if (launch == null)     emptyList() else listOf(launch.url, launch.title, launch.overview, launch.id)
    },
    restore = { values ->
        if (values.isEmpty()) null else BrowserLaunch(
            values[0] as String?,
            values[1] as String?,
            values[2] as Boolean,
            // State saved by a version without launch ids restores as a new one.
            values.getOrNull(3) as? String ?: UUID.randomUUID().toString(),
        )
    },
)

/** A web link another app handed over that has not opened yet. */
private const val PENDING_LINK_KEY = "pendingIncomingLink"

/** How often open pages are checked against the archive-after setting. */
private const val ARCHIVE_CHECK_INTERVAL_MS = 15 * 60_000L

/**
 * Entry point: the spaces browser, signed in or not (port of `HomeView`).
 */
class MainActivity : ComponentActivity() {
    /** One instance for the activity's lifetime, shared with the composition. */
    private lateinit var appViewModel: AppViewModel

    /** Follows the private-page guard: the screenshot flag and the lock. */
    private val guardScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
    )

    /** The phone's own lock screen is up: leaving to it is not leaving the app. */
    private var authenticating = false

    /** The app PIN dialog: null when it is not up. */
    private var pinPrompt by mutableStateOf<sleepy.haven.browser.ui.components.PrivatePinPrompt?>(null)

    private val credentialLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        authenticating = false
        if (result.resultCode == RESULT_OK) {
            sleepy.haven.browser.ui.browser.PrivateGuard.unlocked()
        } else {
            sleepy.haven.browser.ui.browser.PrivateGuard.unlockCancelled()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenOrientation.applyTo(this)
        appViewModel = ViewModelProvider(this, AppViewModel.Factory(applicationContext))
            .get(AppViewModel::class.java)
        enableEdgeToEdge()
        // Ask for the screen's fastest refresh rate, so scrolling is not held at 60 Hz.
        @Suppress("DEPRECATION")
        val fastest = windowManager.defaultDisplay.supportedModes.maxOf { it.refreshRate }
        window.attributes = window.attributes.apply { preferredRefreshRate = fastest }
        guardScope.launch {
            sleepy.haven.browser.ui.browser.PrivateGuard.secure.collect { secure ->
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        guardScope.launch {
            sleepy.haven.browser.ui.browser.PrivateGuard.locked.collect { locked -> if (locked) authenticate() }
        }
        guardScope.launch {
            sleepy.haven.browser.ui.browser.PrivateGuard.unlockRequests.collect { authenticate() }
        }
        // A recreation keeps the pending link in the ViewModel instead of
        // opening the launch intent a second time. After the process ended the
        // ViewModel is gone and the saved state carries the link that was
        // still waiting to open; one that was opened was never saved.
        if (savedInstanceState == null) {
            openIncomingLink(intent)
        } else {
            savedInstanceState.getString(PENDING_LINK_KEY)?.let(appViewModel::openLinkFromAnotherApp)
        }
        setContent {
            val preferences by appViewModel.preferences.collectAsState()
            val initializing by appViewModel.initializing.collectAsState()
            val initializationFailed by appViewModel.initializationFailed.collectAsState()
            ZenTheme(
                darkTheme = preferences.themeMode.isDark(isSystemInDarkTheme()),
                oledBlack = preferences.oledMode && preferences.themeMode.isDark(isSystemInDarkTheme()),
            ) {
                val viewModel = appViewModel
                LaunchedEffect(Unit) {
                    viewModel.bootstrap {
                        OpenPagesStore.shared(applicationContext)
                    }
                }

                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    when {
                        initializing -> StartupProgress()
                        initializationFailed -> StartupFailure(
                            onRetry = {
                                viewModel.retryBootstrap {
                                    OpenPagesStore.shared(applicationContext)
                                }
                            },
                        )
                        else -> SpacesBrowserRoot(viewModel = viewModel)
                    }
                    val privateLocked by sleepy.haven.browser.ui.browser.PrivateGuard.locked.collectAsState()
                    if (privateLocked) {
                        androidx.activity.compose.BackHandler(enabled = true) {}
                        sleepy.haven.browser.ui.components.PrivateLockScreen(onUnlock = { authenticate() })
                    }
                    pinPrompt?.let { prompt ->
                        sleepy.haven.browser.ui.components.PrivatePinDialog(
                            prompt = prompt,
                            onUnlocked = {
                                pinPrompt = null
                                sleepy.haven.browser.ui.browser.PrivateGuard.unlocked()
                            },
                            onSkip = {
                                pinPrompt = null
                                // Skip means no protection: the lock is turned off for private pages.
                                sleepy.haven.browser.data.PrivacySettings.setLockPrivatePages(applicationContext, false)
                                sleepy.haven.browser.ui.browser.PrivateGuard.unlocked()
                            },
                            onCancel = {
                                pinPrompt = null
                                sleepy.haven.browser.ui.browser.PrivateGuard.unlockCancelled()
                            },
                        )
                    }
                }
            }
        }
        // Gecko takes a good while to start. Begin as soon as the first frame
        // is out and the main thread is idle, alongside the bootstrap, instead of
        // when the first page asks for it and everything waits.
        android.os.Looper.myQueue().addIdleHandler {
            runCatching { sleepy.haven.browser.engine.HavenGecko.runtime(applicationContext) }
            false
        }
    }

    override fun onStart() {
        super.onStart()
        sleepy.haven.browser.ui.browser.PrivateGuard.appBack()
    }

    override fun onStop() {
        if (!authenticating) {
            val keyguard = getSystemService(android.app.KeyguardManager::class.java)
            sleepy.haven.browser.ui.browser.PrivateGuard.appLeft(
                keyguard?.isDeviceSecure == true || sleepy.haven.browser.data.PrivatePin.isSet(this),
            )
        }
        super.onStop()
    }

    override fun onDestroy() {
        guardScope.cancel()
        super.onDestroy()
    }

    /** Leaving while a video is full screen puts it in a small window instead of stopping it. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (sleepy.haven.browser.engine.HavenMedia.pageFullscreen) {
            runCatching {
                enterPictureInPictureMode(
                    android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build(),
                )
            }
        }
    }

    /** Asks for the phone's fingerprint, face or screen lock, then shows the private pages again. */
    private fun authenticate() {
        if (authenticating || pinPrompt != null) return
        val keyguard = getSystemService(android.app.KeyguardManager::class.java)
        // No screen lock on the phone: use the app's own PIN, or offer to set one (or skip).
        if (keyguard == null || !keyguard.isDeviceSecure) {
            showPinPrompt()
            return
        }
        authenticating = true
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val prompt = android.hardware.biometrics.BiometricPrompt.Builder(this)
                    .setTitle(getString(R.string.private_lock_prompt_title))
                    .setAllowedAuthenticators(
                        android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                    )
                    .build()
                prompt.authenticate(
                    android.os.CancellationSignal(),
                    mainExecutor,
                    object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) {
                            authenticating = false
                            sleepy.haven.browser.ui.browser.PrivateGuard.unlocked()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            // Cancelled or failed: the lock screen stays, with its button to try again.
                            authenticating = false
                            sleepy.haven.browser.ui.browser.PrivateGuard.unlockCancelled()
                        }
                    },
                )
            } catch (e: Exception) {
                // The system prompt is unavailable here: the app must not close.
                // Use the app's own PIN instead.
                authenticating = false
                showPinPrompt()
            }
        } else {
            @Suppress("DEPRECATION")
            val intent = keyguard.createConfirmDeviceCredentialIntent(getString(R.string.private_lock_prompt_title), null)
            if (intent == null) {
                authenticating = false
                sleepy.haven.browser.ui.browser.PrivateGuard.unlocked()
            } else {
                credentialLauncher.launch(intent)
            }
        }
    }

    /** The app's own PIN dialog: enter the saved PIN, or offer to set one (or skip). */
    private fun showPinPrompt() {
        pinPrompt = if (sleepy.haven.browser.data.PrivatePin.isSet(this)) {
            sleepy.haven.browser.ui.components.PrivatePinPrompt.ENTER
        } else {
            sleepy.haven.browser.ui.components.PrivatePinPrompt.SET
        }
    }

    // The activity handles size changes itself (see the manifest), so folding
    // or unfolding lands here instead of recreating it.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ScreenOrientation.applyTo(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Only a link that has not opened yet is kept; consuming it clears the
        // value, so a restart never reopens the page.
        outState.putString(PENDING_LINK_KEY, appViewModel.incomingLink.value)
    }

    /**
     * A link from another app while this one is already running. `singleTask`
     * delivers it here instead of building a second copy inside the caller.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // A website's notification was tapped: the page hears it, and the app is already in front.
        if (sleepy.haven.browser.engine.WebNotifications.handleTap(intent)) return
        setIntent(intent)
        openIncomingLink(intent)
    }

    /** Only `VIEW` intents with an `http`/`https` or `zsync` data URI carry a web link. */
    private fun openIncomingLink(intent: Intent?) {
        // Reopening the app from Recents can replay the launch intent that
        // brought it there, with no saved instance state, so the old link
        // would open again as a new page. The system marks such a replay; a
        // link the reader just picked never carries this flag.
        val launchedFromHistory = intent != null &&
            (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (launchedFromHistory) return
        val address = incomingWebLink(intent?.action, intent?.scheme, intent?.dataString) ?: return
        appViewModel.openLinkFromAnotherApp(address)
    }
}

@Composable
private fun StartupProgress() {
    // Most starts finish in a blink: the spinner only appears when this one does not.
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(STARTUP_SPINNER_DELAY_MS)
        slow = true
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        if (slow) CircularProgressIndicator()
    }
}

private const val STARTUP_SPINNER_DELAY_MS = 400L

@Composable
private fun StartupFailure(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.app_startup_failed),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Button(
            onClick = onRetry,
            modifier = Modifier.padding(top = 16.dp),
        ) {
            Text(stringResource(R.string.app_startup_retry))
        }
    }
}

@Composable
private fun SpacesBrowserRoot(viewModel: AppViewModel) {
    val browser by viewModel.browser.collectAsState()
    val session by viewModel.session.collectAsState()
    val preferences by viewModel.preferences.collectAsState()
    val whatsNewVisible by viewModel.whatsNewVisible.collectAsState()
    val availableUpdate by viewModel.availableUpdate.collectAsState()
    val updateDownload by viewModel.updateDownload.collectAsState()
    val updateChecking by viewModel.updateChecking.collectAsState()
    val updateCheckResult by viewModel.updateCheckResult.collectAsState()
    val blockingAsked by ContentBlocking.asked.collectAsState()
    val signedIn = session != null

    val context = LocalContext.current
    val pages = remember { BrowserPages.shared(context, viewModel.browserRepository) }
    // The private-page guard follows which pages are open and what is on screen.
    val openPageList by pages.store.pages.collectAsState()
    val shownPageId by pages.store.activeId.collectAsState()
    LaunchedEffect(openPageList, shownPageId) {
        val privateOpen = openPageList.any { it.privateProfile != null }
        val visible = privateOpen &&
            (shownPageId == null || openPageList.firstOrNull { it.id == shownPageId }?.privateProfile != null)
        sleepy.haven.browser.ui.browser.PrivateGuard.update(privateOpen, visible)
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showSignIn by remember { mutableStateOf(false) }
    var showSignInHelp by remember { mutableStateOf(false) }
    // The tabs view is the app's home: it is always up. With pages open it
    var activeBrowserLaunch by rememberSaveable(stateSaver = BrowserLaunchSaver) {
        mutableStateOf<BrowserLaunch?>(
            BrowserLaunch(null, null, overview = false),
        )
    }
    var showActivity by rememberSaveable { mutableStateOf(false) }
    /** Settings asked for the browsing history, which lives in the browser screen. */
    var historyRequested by remember { mutableStateOf(false) }
    var searchRequested by remember { mutableStateOf(false) }
    val onboardingStore = remember { OnboardingStore(context.applicationContext) }
    // Up from the first frame on a fresh install. A debug build shows it again
    // when started with `--ez showOnboarding true`.
    var showOnboarding by rememberSaveable {
        mutableStateOf(
            onboardingStore.shouldShow(
                debugPreview = BuildConfig.DEBUG &&
                    (context as? Activity)?.intent?.getBooleanExtra("showOnboarding", false) == true,
            ),
        )
    }

    // The browser's pin path follows the account, including a sign-out that
    // happened while a page stayed open.
    SideEffect { pages.setSignedIn(signedIn) }

    // The first download asks to show its notification (Android 13 and later).
    val askForNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    val notificationContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        var asked = false
        sleepy.haven.browser.ui.browser.BrowserDownloadCentre.tasks.collect { tasks ->
            if (
                !asked &&
                android.os.Build.VERSION.SDK_INT >= 33 &&
                tasks.isNotEmpty() &&
                androidx.core.content.ContextCompat.checkSelfPermission(
                    notificationContext,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                asked = true
                askForNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Archiving also runs while the app stays open: a 12-hour setting should
    // not wait for the next launch to take effect.
    LaunchedEffect(Unit) {
        while (true) {
            delay(ARCHIVE_CHECK_INTERVAL_MS)
            pages.archiveExpired()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.reviewRequests.collect {
            (context as? Activity)?.let { PlayInAppReview.request(it) }
        }
    }

    val spaces = browser.snapshot.spaces
    val currentSpace = spaces.getOrNull(browser.selectedIndex) ?: spaces.firstOrNull() ?: ZenSpaces.ZenSpace(
        id = "",
        name = "",
        icon = null,
        containerGuid = null,
        theme = null,
        pinned = emptyList(),
    )

    val browserWanted = activeBrowserLaunch != null && blockingAsked
    /** The browser is composed: up, or on its way in or out. */
    var browserComposed by remember { mutableStateOf(browserWanted) }
    /** How far the browser sits below the screen: 0 is up, 1 is gone. */
    val coverOffset = remember { Animatable(if (browserWanted) 0f else 1f) }
    /** The launch on screen, kept while the browser slides out after it ended. */
    val shownLaunch = remember { arrayOfNulls<BrowserLaunch>(1) }
    /** The reader left with pages open: they let go once the browser is gone. */
    var leavePending by rememberSaveable { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()

    fun finishLeaving() {
        if (!leavePending) return
        leavePending = false
        pages.leaveBrowser(captured = true)
    }

    // A page comes up from the bottom and goes back down, all of it at once —
    // page, bar and the color under them — like the cover on iOS. From home
    // the overview fades in over the spaces on its own, dock included, so the
    // screen itself only has to be there.
    LaunchedEffect(browserWanted) {
        if (browserWanted) {
            browserComposed = true
            if (reducedMotion || shownLaunch[0]?.overview == true) {
                coverOffset.snapTo(0f)
                return@LaunchedEffect
            }
            // The first frames build the page's WebView and are slow; a move
            // started under them would be over before it was seen.
            awaitSettledFrames()
            coverOffset.animateTo(0f, BrowserCoverIn)
        } else if (browserComposed) {
            if (!reducedMotion) {
                // Leaving shoots the page for the overview, which costs a frame.
                awaitSettledFrames()
                coverOffset.animateTo(1f, BrowserCoverOut)
            }
            browserComposed = false
            coverOffset.snapTo(1f)
            shownLaunch[0] = null
            finishLeaving()
        } else {
            // Recreated while the browser slid out: it is gone, its pages still have to go.
            finishLeaving()
        }
    }

    fun openBrowser(
        url: String?,
        title: String?,
        openedFromSpace: Boolean = false,
        fromAnotherApp: Boolean = false,
    ) {
        // A link another app handed over always opens here: sending it out
        // again would hand it straight back once Z-Sync is the default browser.
        // For the same reason the setting is ignored (and hidden in Settings)
        // while Z-Sync holds the browser role; it applies again once it doesn't.
        if (
            !fromAnotherApp &&
            url != null &&
            preferences.alwaysOpenExternally &&
            !DefaultBrowser.isDefault(context)
        ) {
            openURLExternally(context, url)
        } else {
            // Back before the last browser has slid away: its pages go first.
            finishLeaving()
            pages.updateSpaces(spaces, currentSpace.id)
            pages.open(url, title, openedFromSpace)
            activeBrowserLaunch = BrowserLaunch(url, title, overview = false)
        }
    }

    // A new observer replays ON_START, so this also covers launch. Returning
    // to the foreground (e.g. after sharing from another app) refreshes what's
    // on screen, like iOS. Stops for a configuration change (dark mode, window
    // resize) are not a trip away.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    viewModel.reload()
                    viewModel.appCameToForeground()
                    pages.archiveExpired()
                }
                Lifecycle.Event.ON_STOP ->
                    if ((context as? Activity)?.isChangingConfigurations != true) {
                        viewModel.appWentToBackground()
                        pages.appWentToBackground()
                    }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val incomingLink by viewModel.incomingLink.collectAsState()
    val searchOnOpenPending by viewModel.searchOnOpenPending.collectAsState()
    LaunchedEffect(searchOnOpenPending) {
        if (!searchOnOpenPending) return@LaunchedEffect
        // Leave an open browser, settings or activity sheet where the user left
        // it. A link from another app is the tab this launch is for.
        if (incomingLink == null && !showSettings && !showActivity) {
            searchRequested = true
        }
        viewModel.consumeSearchOnOpen()
    }

    // A web link from another app: the reader chose Z-Sync for it, so it opens
    // on top of the spaces screen — signed out included. Consumed first, so
    // recomposition cannot open it twice.
    LaunchedEffect(incomingLink) {
        val url = incomingLink ?: return@LaunchedEffect
        viewModel.consumeIncomingLink()
        // A sheet would cover the page; close it like tapping a link does.
        showSettings = false
        showActivity = false
        openBrowser(url, null, fromAnotherApp = true)
    }

    val spaceActions = remember(viewModel) {
        SpaceTabActions(
            onDeleteTab = { id -> viewModel.deleteTab(id) },
            onRenameTab = { id, label -> viewModel.renameTab(id, label) },
            onMoveTab = { id, spaceId, folderId -> viewModel.moveTab(id, spaceId, folderId) },
            onPinTab = { id, spaceId -> viewModel.pinTab(id, spaceId) },
            onPinTabAt = { id, spaceId, at -> viewModel.pinTabAt(id, spaceId, at) },
            onMakeEssential = { id, spaceId, order -> viewModel.makeEssential(id, spaceId, order) },
            onMoveNode = viewModel::moveNode,
            onReorderSpaces = viewModel::reorderSpaces,
            onReorderEssential = { id, order -> viewModel.reorderEssential(id, order) },
            onReorderTab = { spaceId, id, section, delta -> viewModel.reorderTab(spaceId, id, section, delta) },
            onReorderTabTo = { spaceId, id, section, targetIndex -> viewModel.reorderTabTo(spaceId, id, section, targetIndex) },
            onCreateFolder = { spaceId, tabId, name -> viewModel.createFolder(spaceId, tabId, name) },
            onRenameFolder = { spaceId, folderId, name -> viewModel.renameFolder(spaceId, folderId, name) },
            onUnpackFolder = { spaceId, folderId -> viewModel.unpackFolder(spaceId, folderId) },
            onDeleteFolder = { spaceId, folderId -> viewModel.deleteFolder(spaceId, folderId) },
            onSelectSpace = { viewModel.selectSpace(it) },
            onRefresh = { viewModel.refresh() },
            onSyncSilently = { viewModel.reload() },
        )
    }
    val showHome = { activeBrowserLaunch = BrowserLaunch(null, null, overview = true) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (showOnboarding) {
            OnboardingScreen(
                onSyncChoice = viewModel::setSyncChoice,
                onFinish = {
                    onboardingStore.markCompleted()
                    showOnboarding = false
                },
            )
        }

        val launch = activeBrowserLaunch
        // The first browser waits for the content-blocking answer (below), so
        // its first page already loads with the reader's choice.
        if (launch != null && blockingAsked) shownLaunch[0] = launch
        val presented = shownLaunch[0]
        if (browserComposed && presented != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = coverOffset.value * size.height },
            ) {
                // Keyed by launch: a link that arrives while the last browser is
                // showing (its overview or history up) starts a browser of its own
                // instead of putting the new page behind the old screen.
                key(presented.id) {
                    MiniBrowserScreen(
                        pages = pages,
                        signedIn = signedIn,
                        desktopTabsAvailable = signedIn && (preferences.syncSpaces || preferences.syncTabs),
                        startsInOverview = presented.overview,
                        launchUrl = presented.url,
                        launchTitle = presented.title,
                        currentSpace = currentSpace,
                        allSpaces = if (preferences.syncSpaces) spaces else emptyList(),
                        snapshot = browser.snapshot,
                        essentialsColumns = preferences.essentialsColumns,
                        spaceActions = spaceActions,
                        syncing = browser.loading,
                        onOpenSettings = { showSettings = true },
                        historyRequested = historyRequested,
                        onHistoryRequestConsumed = { historyRequested = false },
                        searchRequested = searchRequested,
                        onSearchRequestConsumed = { searchRequested = false },
                        browserRepository = viewModel.browserRepository,
                        // The tabs view is home: there is nowhere further out to go.
                        onDismiss = showHome,
                        onLeave = showHome,
                    )
                }
                // On its way out the browser takes no touch and no back.
                if (!browserWanted) {
                    BackHandler {}
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false).consume()
                                }
                            },
                    )
                }
            }
        }
    }

    if (showActivity && signedIn) {
        val activityState by viewModel.activity.collectAsState()
        SyncedActivitySheet(
            state = activityState,
            onLoad = { viewModel.loadActivity() },
            onDismiss = { showActivity = false },
            onOpenUrl = { url, title ->
                showActivity = false
                openBrowser(url, title)
            },
        )
    }

    if (showSettings) {
        SettingsSheet(
            signedIn = signedIn,
            email = session?.email,
            isDemo = session?.isDemo == true,
            preferences = preferences,
            normalTabsCapability = browser.snapshot.normalTabsCapability,
            onSignIn = {
                showSettings = false
                showSignIn = true
            },
            onSetSearchEngine = { viewModel.setSearchEngine(it) },
            onAddSearchEngine = { name, template -> viewModel.addSearchEngine(name, template) },
            onDeleteSearchEngine = { viewModel.deleteSearchEngine(it) },
            onSetAlwaysOpenExternally = { viewModel.setAlwaysOpenExternally(it) },
            onSetEssentialsColumns = { viewModel.setEssentialsColumns(it) },
            onSetSaveKind = { viewModel.setSaveKind(it) },
            onSetOpenIntoSearch = { viewModel.setOpenIntoSearch(it) },
            onSetSuggestMostVisited = { viewModel.setSuggestMostVisited(it) },
            onSetThemeMode = { viewModel.setThemeMode(it) },
            onSetOledMode = { viewModel.setOledMode(it) },
            onSetKeepOnlyChosenPages = { viewModel.setKeepOnlyChosenPages(it) },
            onSetKeptPageLifetime = { viewModel.setKeptPageLifetime(it) },
            syncing = browser.loading,
            lastSyncedAt = viewModel.lastSyncedAt,
            onSetSyncChoice = { kind, enabled -> viewModel.setSyncChoice(kind, enabled) },
            onSyncNow = { viewModel.refresh() },
            onClearWebsiteData = { sleepy.haven.browser.ui.browser.clearBrowserWebsiteData(context) },
            onSignOut = {
                showSettings = false
                // Clears the account's encrypted store and sync cache, and the
                // sign-in page's own web session. The mini-browser stays: its
                // pages, history, website data and site permissions are the
                // phone's, not the account's.
                viewModel.signOut()
            },
            onOpenUrl = { url ->
                showSettings = false
                openBrowser(url, null)
            },
            onOpenArchivedUrl = { url ->
                showSettings = false
                openBrowser(url, null)
            },
            updateChecking = updateChecking,
            updateCheckResult = updateCheckResult,
            onCheckForUpdate = { viewModel.checkForUpdateNow() },
            onDone = { showSettings = false },
        )
    }

    if (showSignIn) {
        // Modal sheet with #FBFBFC background matching the Mozilla sign-in page
        ZenSheet(
            onDismiss = { showSignIn = false },
            skipPartiallyExpanded = true,
            containerColor = Color(0xFFFBFBFC),
        ) {
            MozillaSignInScreen(
                onFinishLogin = { login ->
                    // Completes FxA + persists the session; failures rethrow so
                    // the sign-in sheet keeps its error bubble and stays open.
                    viewModel.completeWebLogin(login)
                    showSignIn = false
                },
                onCancel = { showSignIn = false },
            )
        }
    }

    if (showSignInHelp) {
        SignInHelpSheet(
            onOpenMozilla = {
                showSignInHelp = false
                openURLExternally(context, "https://accounts.firefox.com")
            },
            onDone = { showSignInHelp = false },
        )
    }

    if (whatsNewVisible) {
        WhatsNewSheet(onDismiss = { viewModel.dismissWhatsNew() })
    }

    LifecycleResumeEffect(Unit) {
        viewModel.resumeUpdate()
        onPauseOrDispose {}
    }

    availableUpdate?.let { release ->
        UpdateDialog(
            release = release,
            currentVersion = BuildConfig.VERSION_NAME,
            download = updateDownload,
            onUpdate = {
                if (release.apkUrl != null) {
                    // Download the APK in the app, then open the Android installer.
                    viewModel.downloadUpdate()
                } else {
                    // A release without an APK: open its GitHub page instead.
                    viewModel.hideUpdate()
                    openURLExternally(context, release.pageUrl)
                }
            },
            onDismiss = { viewModel.dismissUpdate() },
        )
    }

    // Asked once, in front of the first browser the reader opens, however it
    // opens — signed in or not. Back does nothing: Continue is the answer.
    if (!blockingAsked && !showOnboarding && activeBrowserLaunch != null) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ContentBlockingSetupScreen()
        }
    }
}
