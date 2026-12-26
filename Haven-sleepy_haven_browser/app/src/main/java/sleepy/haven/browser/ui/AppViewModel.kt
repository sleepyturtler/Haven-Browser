package sleepy.haven.browser.ui

import sleepy.haven.browser.data.NodeMove
import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import sleepy.haven.browser.BuildConfig
import sleepy.haven.browser.data.AccountStore
import sleepy.haven.browser.data.AppEvents
import sleepy.haven.browser.data.AndroidUpdateSkippedStore
import sleepy.haven.browser.data.AndroidWhatsNewRepository
import sleepy.haven.browser.data.ApkDownload
import sleepy.haven.browser.data.ApkInstaller
import sleepy.haven.browser.data.AppRelease
import sleepy.haven.browser.data.InstallOutcome
import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.data.KeptPageLifetime
import sleepy.haven.browser.data.DemoCatalog
import sleepy.haven.browser.data.EssentialsColumns
import sleepy.haven.browser.data.SaveKind
import sleepy.haven.browser.data.SyncKind
import sleepy.haven.browser.data.ThemeMode
import sleepy.haven.browser.data.SearchEngine
import sleepy.haven.browser.data.SearchEngines
import sleepy.haven.browser.data.SearchEngineTemplate
import sleepy.haven.browser.data.SearchEngineValidation
import sleepy.haven.browser.data.SnapshotCache
import sleepy.haven.browser.data.SpacesSyncCacheOps
import sleepy.haven.browser.data.ToolbarPlacement
import sleepy.haven.browser.data.UpdateChecker
import sleepy.haven.browser.data.UpdateCheckResult
import sleepy.haven.browser.data.WhatsNewController
import sleepy.haven.browser.data.WhatsNewRepository
import sleepy.haven.browser.favicon.FaviconLoader
import sleepy.haven.browser.sync.FxAClient
import sleepy.haven.browser.sync.FxACrypto
import sleepy.haven.browser.sync.PasswordSyncService
import sleepy.haven.browser.sync.SpacesSyncService
import sleepy.haven.browser.sync.SyncError
import sleepy.haven.browser.sync.SyncedActivityService
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.screens.FxAWeb
import sleepy.haven.browser.ui.screens.FxAWebLogin
import sleepy.haven.browser.ui.screens.sameTabUrl
import sleepy.haven.browser.util.FriendlyError
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class BrowserState(
    val snapshot: ZenSpaces.ZenSnapshot = ZenSpaces.ZenSnapshot.empty,
    val selectedIndex: Int = 0,
    val loading: Boolean = false,
    val loadErrorRes: Int? = null,
    val zeroSpaces: Boolean = false,
    val syncSetupHintDismissed: Boolean = false,
    /** Reason a delete just failed, shown briefly in the status line. */
    @StringRes val deleteErrorRes: Int? = null,
) {
    /**
     * Setup card while spaces synced but nothing in them: pinned/normal tabs
     * and essentials only sync when Zen's "Sync your sidebar across devices"
     * switch is on.
     */
    val showSyncSetupHint: Boolean
        get() = snapshot.spaces.isNotEmpty() &&
            !snapshot.hasSyncedTabs &&
            !syncSetupHintDismissed
}

/** Resolves a captured web login into the account snapshot to persist. */
interface LoginCompleter {
    suspend fun complete(login: FxAWebLogin): AccountStore.AccountSnapshot
}

/** FxA-backed default: fetch kB, hand back the snapshot for `completeSignIn`. */
internal class FxaLoginCompleter : LoginCompleter {
    override suspend fun complete(login: FxAWebLogin): AccountStore.AccountSnapshot = withContext(Dispatchers.IO) {
        val fxa = FxAClient(transport = AccountStore.authTransport)
        val result = fxa.completeWebLogin(
            email = login.email,
            uid = login.uid,
            sessionToken = login.sessionToken,
            keyFetchToken = login.keyFetchToken,
            unwrapBKeyHex = login.unwrapBKey,
        )
        AccountStore.AccountSnapshot(
            email = login.email,
            uid = result.uid,
            sessionTokenHex = result.session,
            kBHex = FxACrypto.hex(result.kB),
        )
    }
}

/**
 * Sync/browser data owner for the app shell: spaces refresh, tab writes,
 * the cached snapshot and the persisted "last space" id. UI code never talks
 * to [SpacesSyncService] directly.
 */
interface BrowserRepository {
    val cachedSnapshot: ZenSpaces.ZenSnapshot?
    fun lastSpaceId(): String?
    fun setLastSpaceId(id: String?)
    suspend fun refresh(): ZenSpaces.ZenSnapshot
    suspend fun addTab(
        url: String,
        title: String,
        spaceId: String,
        folderId: String?,
        kind: SaveKind = SaveKind.PINNED,
    ): SpacesSyncService.AddTabOutcome
    suspend fun deleteTab(id: String)
    suspend fun renameTab(id: String, label: String)
    suspend fun moveTab(id: String, spaceId: String, folderId: String?)
    suspend fun pinTab(id: String, spaceId: String)
    suspend fun makeEssential(id: String, spaceId: String) = Unit
    suspend fun reorderEssential(id: String, section: List<String>, targetIndex: Int) = Unit
    suspend fun moveNode(move: NodeMove) = Unit
    suspend fun reorderSpaces(id: String, section: List<String>, targetIndex: Int) = Unit
    suspend fun reorderTab(spaceId: String, id: String, section: List<String>, delta: Int) = Unit
    suspend fun reorderTabTo(spaceId: String, id: String, section: List<String>, targetIndex: Int) = Unit
    suspend fun createFolder(spaceId: String, folderId: String, tabId: String, name: String) = Unit
    suspend fun renameFolder(spaceId: String, folderId: String, name: String) = Unit
    suspend fun unpackFolder(spaceId: String, folderId: String) = Unit
    suspend fun deleteFolder(spaceId: String, folderId: String) = Unit
    fun isDemo(): Boolean
    suspend fun loadCachedPasswords() = Unit
    suspend fun refreshPasswords() = Unit
    /** Global pinned/normal choice for newly saved tabs. */
    fun saveKind(): SaveKind
}

internal class AndroidBrowserRepository(private val context: Context) : BrowserRepository {
    override val cachedSnapshot: ZenSpaces.ZenSnapshot?
        get() = SnapshotCache.cachedSnapshotShared

    override fun lastSpaceId(): String? = SnapshotCache.lastSpaceId(context)

    override fun setLastSpaceId(id: String?) = SnapshotCache.setLastSpaceId(context, id)

    override suspend fun refresh(): ZenSpaces.ZenSnapshot = SpacesSyncService.refresh(context)

    override suspend fun loadCachedPasswords() = PasswordSyncService.loadCached(context)

    override suspend fun refreshPasswords() {
        PasswordSyncService.refresh(context)
    }

    override suspend fun addTab(
        url: String,
        title: String,
        spaceId: String,
        folderId: String?,
        kind: SaveKind,
    ): SpacesSyncService.AddTabOutcome =
        withContext(Dispatchers.IO) {
            SpacesSyncService.addTab(context, url, title, spaceId, folderId, kind)
        }

    override suspend fun deleteTab(id: String) = withContext(Dispatchers.IO) {
        SpacesSyncService.deleteTab(context, id)
    }

    override suspend fun renameTab(id: String, label: String) = withContext(Dispatchers.IO) {
        SpacesSyncService.renameTab(context, id, label)
    }

    override suspend fun moveTab(id: String, spaceId: String, folderId: String?) = withContext(Dispatchers.IO) {
        SpacesSyncService.moveTab(context, id, spaceId, folderId)
    }

    override suspend fun reorderTab(spaceId: String, id: String, section: List<String>, delta: Int) =
        withContext(Dispatchers.IO) {
            SpacesSyncService.reorderTab(context, spaceId, id, section, delta)
        }

    override suspend fun reorderTabTo(spaceId: String, id: String, section: List<String>, targetIndex: Int) =
        withContext(Dispatchers.IO) {
            SpacesSyncService.reorderTabTo(context, spaceId, id, section, targetIndex)
        }

    override suspend fun createFolder(spaceId: String, folderId: String, tabId: String, name: String) =
        withContext(Dispatchers.IO) {
            SpacesSyncService.createFolder(context, spaceId, folderId, tabId, name)
        }

    override suspend fun renameFolder(spaceId: String, folderId: String, name: String) =
        withContext(Dispatchers.IO) {
            SpacesSyncService.renameFolder(context, spaceId, folderId, name)
        }

    override suspend fun unpackFolder(spaceId: String, folderId: String) =
        withContext(Dispatchers.IO) {
            SpacesSyncService.unpackFolder(context, spaceId, folderId)
        }

    override suspend fun deleteFolder(spaceId: String, folderId: String) =
        withContext(Dispatchers.IO) {
            SpacesSyncService.deleteFolder(context, spaceId, folderId)
        }

    override suspend fun pinTab(id: String, spaceId: String) = withContext(Dispatchers.IO) {
        SpacesSyncService.pinTab(context, id, spaceId)
    }

    override suspend fun makeEssential(id: String, spaceId: String) = withContext(Dispatchers.IO) {
        SpacesSyncService.makeEssential(context, id, spaceId)
    }

    override fun isDemo(): Boolean = AccountStore.isDemo(context)

    override fun saveKind(): SaveKind = BrowserSettings.getSaveKind(context)
}

/** User-facing preferences mirrored into the settings sheet. */
data class PreferencesState(
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    /** User-defined engines shown after the built-ins in the picker. */
    val customSearchEngines: List<SearchEngine> = emptyList(),
    val alwaysOpenExternally: Boolean = false,
    /** How many essentials share one grid row: adaptive (default) or a fixed 1-5. */
    val essentialsColumns: EssentialsColumns = EssentialsColumns.AUTOMATIC,
    /** Pinned (default) or normal tab for tabs saved from share/mini browser. */
    val saveKind: SaveKind = SaveKind.PINNED,
    /** Where the action bar sits: below the switcher (default) or above the essentials grid. */
    val toolbarPlacement: ToolbarPlacement = ToolbarPlacement.BOTTOM,
    /** Open a new search tab whenever the app comes to the foreground. */
    val openIntoSearch: Boolean = false,
    /** Whether search suggestions show most visited sites. */
    val suggestMostVisited: Boolean = true,
    /** Light, dark, or whatever the phone is set to. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Black surfaces for OLED displays, whenever the app is dark. */
    val oledMode: Boolean = false,
    /** Only the pages the user keeps stay open. */
    val keepOnlyChosenPages: Boolean = false,
    /** How long an open page stays once it was last used. */
    val keptPageLifetime: KeptPageLifetime = KeptPageLifetime.DAY,
    /** What the account syncs: each kind can be switched off in the account menu. */
    val syncSpaces: Boolean = true,
    val syncPasswords: Boolean = true,
    val syncActivity: Boolean = true,
    val syncTabs: Boolean = true,
    /** When the account last synced (epoch ms); null before the first sync. */
    val lastSyncedAt: Long? = null,
)

/**
 * Preferences owner: search engine, external-browser toggle, essentials
 * columns and the onboarding flags (sync-setup hint, share-extension tip).
 */
interface PreferencesRepository {
    fun load(): PreferencesState
    fun setSearchEngine(engine: SearchEngine)
    fun setCustomSearchEngines(engines: List<SearchEngine>)
    fun setAlwaysOpenExternally(enabled: Boolean)
    fun setEssentialsColumns(columns: EssentialsColumns)
    fun setSaveKind(kind: SaveKind)
    fun setToolbarPlacement(placement: ToolbarPlacement)
    fun setOpenIntoSearch(enabled: Boolean)
    fun setSuggestMostVisited(enabled: Boolean)
    fun setThemeMode(mode: ThemeMode)
    fun setOledMode(enabled: Boolean)
    fun setKeepOnlyChosenPages(enabled: Boolean)
    fun setKeptPageLifetime(lifetime: KeptPageLifetime)
    fun setSyncChoice(kind: SyncKind, enabled: Boolean) = Unit
    fun setLastSyncedAt(millis: Long?) = Unit
    fun syncSetupHintDismissed(): Boolean
    fun setSyncSetupHintDismissed(dismissed: Boolean)
    fun didRequestReview(): Boolean
    fun setDidRequestReview(requested: Boolean)
    fun didArmReviewPrompt(): Boolean
    fun setDidArmReviewPrompt(armed: Boolean)
    /** When the latest review prompt went out (epoch ms), or null. */
    fun lastReviewRequestedAt(): Long?
    fun setLastReviewRequestedAt(millis: Long)
}

internal class AndroidPreferencesRepository(private val context: Context) : PreferencesRepository {
    override fun load(): PreferencesState = PreferencesState(
        searchEngine = SearchEngines.resolve(context),
        customSearchEngines = SearchEngines.custom(context),
        alwaysOpenExternally = BrowserSettings.get(context),
        essentialsColumns = BrowserSettings.getEssentialsColumns(context),
        saveKind = BrowserSettings.getSaveKind(context),
        toolbarPlacement = BrowserSettings.getToolbarPlacement(context),
        openIntoSearch = BrowserSettings.getOpenIntoSearch(context),
        suggestMostVisited = BrowserSettings.getSuggestMostVisited(context),
        themeMode = BrowserSettings.getThemeMode(context),
        oledMode = BrowserSettings.getOledMode(context),
        keepOnlyChosenPages = BrowserSettings.getKeepOnlyChosenPages(context),
        keptPageLifetime = BrowserSettings.getKeptPageLifetime(context),
        syncSpaces = BrowserSettings.getSyncChoice(context, SyncKind.SPACES),
        syncPasswords = BrowserSettings.getSyncChoice(context, SyncKind.PASSWORDS),
        syncActivity = BrowserSettings.getSyncChoice(context, SyncKind.ACTIVITY),
        syncTabs = BrowserSettings.getSyncChoice(context, SyncKind.TABS),
        lastSyncedAt = BrowserSettings.getLastSyncedAt(context),
    )

    override fun setSearchEngine(engine: SearchEngine) = SearchEngines.set(context, engine)

    override fun setCustomSearchEngines(engines: List<SearchEngine>) =
        SearchEngines.setCustom(context, engines)

    override fun setAlwaysOpenExternally(enabled: Boolean) = BrowserSettings.set(context, enabled)

    override fun setEssentialsColumns(columns: EssentialsColumns) =
        BrowserSettings.setEssentialsColumns(context, columns)

    override fun setSaveKind(kind: SaveKind) = BrowserSettings.setSaveKind(context, kind)

    override fun setToolbarPlacement(placement: ToolbarPlacement) =
        BrowserSettings.setToolbarPlacement(context, placement)

    override fun setOpenIntoSearch(enabled: Boolean) =
        BrowserSettings.setOpenIntoSearch(context, enabled)

    override fun setSuggestMostVisited(enabled: Boolean) =
        BrowserSettings.setSuggestMostVisited(context, enabled)

    override fun setThemeMode(mode: ThemeMode) = BrowserSettings.setThemeMode(context, mode)

    override fun setOledMode(enabled: Boolean) = BrowserSettings.setOledMode(context, enabled)

    override fun setKeepOnlyChosenPages(enabled: Boolean) =
        BrowserSettings.setKeepOnlyChosenPages(context, enabled)

    override fun setKeptPageLifetime(lifetime: KeptPageLifetime) =
        BrowserSettings.setKeptPageLifetime(context, lifetime)

    override fun setSyncChoice(kind: SyncKind, enabled: Boolean) =
        BrowserSettings.setSyncChoice(context, kind, enabled)

    override fun setLastSyncedAt(millis: Long?) =
        BrowserSettings.setLastSyncedAt(context, millis)

    override fun syncSetupHintDismissed(): Boolean =
        onboardingPrefs().getBoolean(KEY_DISMISSED_SYNC_SETUP, false)

    override fun setSyncSetupHintDismissed(dismissed: Boolean) {
        onboardingPrefs().edit().putBoolean(KEY_DISMISSED_SYNC_SETUP, dismissed).apply()
    }

    override fun didRequestReview(): Boolean =
        onboardingPrefs().getBoolean(KEY_DID_REQUEST_REVIEW, false)

    override fun setDidRequestReview(requested: Boolean) {
        onboardingPrefs().edit().putBoolean(KEY_DID_REQUEST_REVIEW, requested).apply()
    }

    override fun didArmReviewPrompt(): Boolean =
        onboardingPrefs().getBoolean(KEY_DID_ARM_REVIEW, false)

    override fun setDidArmReviewPrompt(armed: Boolean) {
        onboardingPrefs().edit().putBoolean(KEY_DID_ARM_REVIEW, armed).apply()
    }

    override fun lastReviewRequestedAt(): Long? =
        onboardingPrefs().takeIf { it.contains(KEY_LAST_REVIEW_AT) }
            ?.getLong(KEY_LAST_REVIEW_AT, 0L)

    override fun setLastReviewRequestedAt(millis: Long) {
        onboardingPrefs().edit().putLong(KEY_LAST_REVIEW_AT, millis).apply()
    }

    private fun onboardingPrefs() =
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE)

    private companion object {
        const val KEY_DISMISSED_SYNC_SETUP = "didDismissSyncSetupHint"
        const val KEY_DID_REQUEST_REVIEW = "didRequestReview"
        const val KEY_DID_ARM_REVIEW = "didArmReviewPrompt"
        const val KEY_LAST_REVIEW_AT = "lastReviewRequestedAt"
    }
}

/** Read-only synced browsing history owner. */
interface ActivityRepository {
    suspend fun load(): SyncedActivityService.Activity
}

internal class AndroidActivityRepository(private val context: Context) : ActivityRepository {
    override suspend fun load(): SyncedActivityService.Activity = SyncedActivityService.load(context)
}

/** Loading state of the synced-activity sheet. */
data class ActivityState(
    val activity: SyncedActivityService.Activity? = null,
    val loading: Boolean = false,
    @StringRes val errorRes: Int? = null,
)

/** Progress of the in-app update download shown in the update popup. */
data class UpdateDownloadState(
    val downloading: Boolean = false,
    /** 0..1 when the server sends the file size; null otherwise. */
    val progress: Float? = null,
    val error: Boolean = false,
)

/** How long the app must be away before coming back opens a new tab. */
internal const val NEW_VISIT_AFTER_MS = 5 * 60 * 1000L

/**
 * One app-scoped ViewModel for the signed-in session (unidirectional flow).
 */
class AppViewModel(
    private val appContext: Context,
    private val loginCompleter: LoginCompleter = FxaLoginCompleter(),
    internal val browserRepository: BrowserRepository = AndroidBrowserRepository(appContext),
    private val preferencesRepository: PreferencesRepository = AndroidPreferencesRepository(appContext),
    private val activityRepository: ActivityRepository = AndroidActivityRepository(appContext),
    /** Ends the FxA session on the server at sign-out; replaceable in tests. */
    private val revokeSession: suspend (String) -> Unit = { token ->
        FxAClient(transport = AccountStore.authTransport).destroySession(token)
    },
    private val whatsNewRepository: WhatsNewRepository = AndroidWhatsNewRepository(appContext),
    private val appVersion: String = BuildConfig.VERSION_NAME,
    /** Wall clock for the repeated review prompt; replaceable in tests. */
    private val now: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Checks GitHub releases for a newer version; null disables the check (tests). */
    private val updateChecker: UpdateChecker? = null,
) : ViewModel() {
    private val _initializing = MutableStateFlow(true)
    val initializing: StateFlow<Boolean> = _initializing

    private val _initializationFailed = MutableStateFlow(false)
    val initializationFailed: StateFlow<Boolean> = _initializationFailed

    private val _session = MutableStateFlow<AccountStore.AccountSnapshot?>(null)
    val session: StateFlow<AccountStore.AccountSnapshot?> = _session

    /** Explains an automatic sign-out in the sign-in card (e.g. the Mozilla
     * account password changed on another device). */
    private val _sessionNotice = MutableStateFlow<Int?>(null)
    val sessionNotice: StateFlow<Int?> = _sessionNotice

    private val _browser = MutableStateFlow(BrowserState())
    val browser: StateFlow<BrowserState> = _browser

    private val _preferences = MutableStateFlow(PreferencesState())
    val preferences: StateFlow<PreferencesState> = _preferences

    /** Apart from the preferences: it changes on every sync, and only the Sync page shows it. */
    private val _lastSyncedAt = MutableStateFlow<Long?>(null)
    val lastSyncedAt: StateFlow<Long?> = _lastSyncedAt

    private val _activity = MutableStateFlow(ActivityState())
    val activity: StateFlow<ActivityState> = _activity

    private val whatsNew = WhatsNewController(whatsNewRepository, appVersion)
    private val _whatsNewVisible = MutableStateFlow(false)
    val whatsNewVisible: StateFlow<Boolean> = _whatsNewVisible

    /** A newer GitHub release to show in the update popup, or null. */
    private val _availableUpdate = MutableStateFlow<AppRelease?>(null)
    val availableUpdate: StateFlow<AppRelease?> = _availableUpdate

    private val _updateDownload = MutableStateFlow(UpdateDownloadState())
    val updateDownload: StateFlow<UpdateDownloadState> = _updateDownload

    /** A manual "Check now" from the Settings update card is running. */
    private val _updateChecking = MutableStateFlow(false)
    val updateChecking: StateFlow<Boolean> = _updateChecking

    /** What the last manual "Check now" found; null before the first one. */
    private val _updateCheckResult = MutableStateFlow<UpdateCheckResult?>(null)
    val updateCheckResult: StateFlow<UpdateCheckResult?> = _updateCheckResult

    private val _reviewRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val reviewRequests: SharedFlow<Unit> = _reviewRequests

    // Set when the app opens with "Open into search" on; the spaces screen
    // consumes it by opening a new tab.
    private val _searchOnOpenPending = MutableStateFlow(false)
    val searchOnOpenPending: StateFlow<Boolean> = _searchOnOpenPending

    // A web link another app handed to Z-Sync, opened by the spaces screen as
    // soon as it is up — signed in or not. Never kept for a later sign-in.
    private val _incomingLink = MutableStateFlow<String?>(null)
    val incomingLink: StateFlow<String?> = _incomingLink

    private var reloadJob: Job? = null
    /** A reload asked for while one was running; it runs right after. */
    private var reloadQueued = false
    private var activityJob: Job? = null
    private var reviewJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var awaitingInstallPermission = false
    private var reloading = false
    private var bootstrapped = false
    private var appEventsCollected = false
    private var reviewArmedThisProcess = false

    // True from process start and after each trip to the background, until
    // the next open has been considered for "Open into search".
    private var searchOnOpenArmed = true

    private fun BrowserState.withCachedSnapshot(
        cached: ZenSpaces.ZenSnapshot?,
        savedSpaceId: String?,
        syncSetupHintDismissed: Boolean,
    ): BrowserState {
        if (cached == null || cached.spaces.isEmpty()) {
            return copy(syncSetupHintDismissed = syncSetupHintDismissed)
        }
        val restoredIndex = savedSpaceId?.let { id ->
            cached.spaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }
        }
        android.util.Log.i(
            "SpacesSync",
            "restore: savedId=$savedSpaceId restoredIndex=$restoredIndex cachedSpaces=${cached.spaces.size}",
        )
        return copy(
            snapshot = cached,
            syncSetupHintDismissed = syncSetupHintDismissed,
            selectedIndex = (restoredIndex ?: selectedIndex)
                .coerceIn(0, (cached.spaces.size - 1).coerceAtLeast(0)),
        )
    }

    fun bootstrap(prepareStartup: () -> Unit = {}) {
        // Idempotent: repeated calls from recomposition must not add duplicate
        // event collectors or kick a second initial load.
        if (bootstrapped) return
        bootstrapped = true

        FaviconLoader.initialize(appContext)
        // Saved logins belong to this phone: they load whether or not an account is signed in.
        viewModelScope.launch {
            try {
                PasswordSyncService.loadCached(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("PasswordSync", "Could not load saved logins", e)
            }
        }
        viewModelScope.launch {
            try {
                val startup = withContext(ioDispatcher) {
                    prepareStartup()
                    val session = AccountStore.load(appContext)
                    val cached = if (session != null) browserRepository.cachedSnapshot else null
                    StartupState(
                        session = session,
                        preferences = preferencesRepository.load(),
                        cachedSnapshot = cached,
                        lastSpaceId = if (cached?.spaces?.isNotEmpty() == true) {
                            browserRepository.lastSpaceId()
                        } else {
                            null
                        },
                        syncSetupHintDismissed = preferencesRepository.syncSetupHintDismissed(),
                    )
                }

                _session.value = startup.session
                _preferences.value = startup.preferences
                _lastSyncedAt.value = startup.preferences.lastSyncedAt
                _browser.value = BrowserState().withCachedSnapshot(
                    cached = startup.cachedSnapshot,
                    savedSpaceId = startup.lastSpaceId,
                    syncSetupHintDismissed = startup.syncSetupHintDismissed,
                )
                _initializationFailed.value = false

                // Nothing of the account is read without one: no cached spaces and no
                // favicon work before sign-in.
                if (startup.session != null) {
                    startup.cachedSnapshot?.let { cached ->
                        if (cached.spaces.isNotEmpty()) FaviconLoader.prefetch(cached)
                    }
                    considerReviewPrompt()
                    initialLoad()
                }
                collectAppEvents()
                _initializing.value = false
                checkForUpdate()
            } catch (e: CancellationException) {
                bootstrapped = false
                throw e
            } catch (e: Exception) {
                android.util.Log.e("AppStartup", "Failed to load startup data", e)
                _initializationFailed.value = true
                _initializing.value = false
            }
        }
    }

    fun retryBootstrap(prepareStartup: () -> Unit) {
        if (!_initializationFailed.value) return
        _initializationFailed.value = false
        _initializing.value = true
        bootstrapped = false
        bootstrap(prepareStartup)
    }

    private fun collectAppEvents() {
        if (appEventsCollected) return
        appEventsCollected = true
        viewModelScope.launch {
            AppEvents.signedOut.collect { _session.value = null }
        }
        viewModelScope.launch {
            AppEvents.sessionExpired.collect { sessionExpired() }
        }
        viewModelScope.launch {
            AppEvents.snapshotStale.collect { reload() }
        }
    }

    private data class StartupState(
        val session: AccountStore.AccountSnapshot?,
        val preferences: PreferencesState,
        val cachedSnapshot: ZenSpaces.ZenSnapshot?,
        val lastSpaceId: String?,
        val syncSetupHintDismissed: Boolean,
    )

    /**
     * Persists the session before entering the signed-in state. A storage
     * failure throws [SyncError.StorageUnavailable] so a real sign-in never
     * leaves a phantom in-memory session.
     */
    fun completeSignIn(snapshot: AccountStore.AccountSnapshot) {
        AccountStore.save(appContext, snapshot)
        PasswordSyncService.clearMemory()
        SnapshotCache.invalidateMemory()
        _session.value = snapshot
        _sessionNotice.value = null
        initialLoad()
    }

    /**
     * Finishes a captured web login through [LoginCompleter] and persists the
     * resulting session. Failures rethrow so the sign-in sheet can bubble the
     * error and stay open; a storage failure carries the friendly message.
     */
    suspend fun completeWebLogin(login: FxAWebLogin) {
        val snapshot = loginCompleter.complete(login)
        try {
            completeSignIn(snapshot)
        } catch (e: SyncError.StorageUnavailable) {
            throw IllegalStateException(appContext.getString(FriendlyError.messageRes(e)), e)
        }
    }

    fun enterDemo() {
        PasswordSyncService.clearMemory()
        SnapshotCache.deleteCachedSnapshot(appContext)
        SnapshotCache.cache(DemoCatalog.snapshot)
        // Mirror iOS's explicit demo exception: the demo session stays usable
        // in memory when the secret cannot be persisted securely.
        runCatching { AccountStore.save(appContext, DemoCatalog.account) }
        _session.value = DemoCatalog.account
        _sessionNotice.value = null
        _browser.value = BrowserState(
            snapshot = DemoCatalog.snapshot,
            selectedIndex = 0,
        )
        FaviconLoader.prefetch(DemoCatalog.snapshot)
        initialLoad()
    }

    fun signOut() {
        // A refresh or history load still in flight must not repopulate the
        // signed-out app (AccountStore's generation check backs this up).
        reloadJob?.cancel()
        activityJob?.cancel()
        val account = AccountStore.load(appContext)?.takeUnless { it.isDemo }
        AccountStore.clear(appContext)
        if (account != null) PasswordSyncService.onSignedOut(appContext) else PasswordSyncService.clearMemory()
        SnapshotCache.deleteCachedSnapshot(appContext)
        SnapshotCache.invalidateMemory()
        FaviconLoader.clear()
        // Only the account goes. The mini-browser belongs to this phone, so its
        // open pages, history, website data and site permissions all stay, and
        // signing out of Mozilla leaves the websites' own logins alone. The one
        // web session that has to go is the sign-in page's own: the next
        // sign-in must not reuse it.
        runCatching { FxAWeb.wipeWebSession() }
        preferencesRepository.setSyncSetupHintDismissed(false)
        preferencesRepository.setLastSyncedAt(null)
        _lastSyncedAt.value = null
        _browser.value = BrowserState()
        _activity.value = ActivityState()
        _whatsNewVisible.value = false
        _searchOnOpenPending.value = false
        _sessionNotice.value = null
        if (account != null) {
            // Best effort, and not tied to this screen's lifetime.
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { revokeSession(account.sessionTokenHex) }
            }
        }
        AppEvents.emitSignedOut()
    }

    /**
     * The server rejected the stored session (e.g. the Mozilla account
     * password changed elsewhere): sign out and say why in the sign-in card.
     * Temporary sync failures never reach this.
     */
    private fun sessionExpired() {
        if (_session.value == null || browserRepository.isDemo()) return
        signOut()
        _sessionNotice.value = sleepy.haven.browser.R.string.session_expired
    }

    fun dismissSyncSetupHint() {
        preferencesRepository.setSyncSetupHintDismissed(true)
        _browser.value = _browser.value.copy(syncSetupHintDismissed = true)
    }

    /**
     * Presents the What's New sheet once per app version. Demo mode skips it
     * like the other onboarding prompts. Recording the version on presentation
     * means a relaunch after the user swipes it away stays quiet.
     */
    fun presentWhatsNewIfNeeded() {
        if (!whatsNew.shouldPresent(browserRepository.isDemo())) return
        whatsNew.markPresented()
        _whatsNewVisible.value = true
    }

    /**
     * Asks GitHub for releases in the background. Quiet on any failure: an
     * offline launch never shows an error for an update check.
     */
    private fun checkForUpdate() {
        val checker = updateChecker ?: return
        viewModelScope.launch {
            val release = try {
                checker.check(appVersion)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (release != null) {
                _updateDownload.value = UpdateDownloadState()
                _availableUpdate.value = release
            }
        }
    }

    /**
     * Checks GitHub now, from the Settings update card. Shows the popup when a
     * newer release exists, also when the reader skipped that release before.
     */
    fun checkForUpdateNow() {
        val checker = updateChecker ?: return
        if (_updateChecking.value) return
        _updateChecking.value = true
        _updateCheckResult.value = null
        viewModelScope.launch {
            val result = try {
                checker.checkResult(appVersion, ignoreSkipped = true)
            } catch (e: CancellationException) {
                _updateChecking.value = false
                throw e
            } catch (_: Exception) {
                UpdateCheckResult.Failed
            }
            _updateChecking.value = false
            _updateCheckResult.value = result
            if (result is UpdateCheckResult.Available) {
                _updateDownload.value = UpdateDownloadState()
                _availableUpdate.value = result.release
            }
        }
    }

    /**
     * Downloads the release APK in the app and opens the Android installer.
     * When the phone has not allowed this app to install updates yet, the
     * system settings page opens first; the popup stays so Update can be
     * tapped again after permission is granted.
     */
    fun downloadUpdate() {
        val release = _availableUpdate.value ?: return
        val url = release.apkUrl ?: return
        if (_updateDownload.value.downloading) return
        awaitingInstallPermission = false
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            _updateDownload.value = UpdateDownloadState(downloading = true)
            try {
                val file = withContext(ioDispatcher) {
                    ApkDownload.download(url, ApkInstaller.cacheFile(appContext, release.version)) { progress ->
                        _updateDownload.value = UpdateDownloadState(downloading = true, progress = progress)
                    }
                }
                when (ApkInstaller.installOrAskPermission(appContext, file)) {
                    InstallOutcome.INSTALLER_OPENED -> {
                        _updateDownload.value = UpdateDownloadState()
                        _availableUpdate.value = null
                    }
                    InstallOutcome.PERMISSION_REQUESTED -> {
                        awaitingInstallPermission = true
                        _updateDownload.value = UpdateDownloadState()
                    }
                    InstallOutcome.FAILED -> {
                        _updateDownload.value = UpdateDownloadState(error = true)
                    }
                }
            } catch (e: CancellationException) {
                _updateDownload.value = UpdateDownloadState()
                throw e
            } catch (_: Exception) {
                _updateDownload.value = UpdateDownloadState(error = true)
            }
        }
    }

    /** Back from the permission screen: opens the installer without another tap. */
    fun resumeUpdate() {
        if (awaitingInstallPermission && appContext.packageManager.canRequestPackageInstalls()) {
            downloadUpdate()
        }
    }

    private fun cancelUpdateDownload() {
        awaitingInstallPermission = false
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _updateDownload.value = UpdateDownloadState()
    }

    /** Closes the update popup but keeps it for the next launch. */
    fun hideUpdate() {
        cancelUpdateDownload()
        _availableUpdate.value = null
    }

    /** Closes the update popup and does not show it again for this release. */
    fun dismissUpdate() {
        val release = _availableUpdate.value ?: return
        cancelUpdateDownload()
        _availableUpdate.value = null
        updateChecker?.skip(release)
    }

    /** Reopens the same notes from Settings, regardless of the stored version. */
    fun openWhatsNew() {
        whatsNew.markPresented()
        _whatsNewVisible.value = true
    }

    fun dismissWhatsNew() {
        _whatsNewVisible.value = false
    }

    fun selectSpace(index: Int) {
        val space = _browser.value.snapshot.spaces.getOrNull(index) ?: return
        _browser.value = _browser.value.copy(selectedIndex = index)
        browserRepository.setLastSpaceId(space.id)
    }

    fun initialLoad() {
        // Cached snapshot was already applied synchronously at construction;
        // just kick off the background refresh.
        reload()
    }

    /**
     * Manual refresh (pull-to-refresh) — shows the sync spinner. Always hits
     * the network: if a background reload is in flight, wait for it and fetch
     * again instead of silently doing nothing.
     */
    fun refresh() {
        // Pull-to-refresh only exists with spaces, which only exist signed in.
        if (_session.value == null) return
        viewModelScope.launch {
            var waited = 0L
            while (reloading && waited < 15_000L) {
                delay(100)
                waited += 100
            }
            reloadInternal(retryAttempted = false, manual = true)
        }
    }

    /** Automatic refresh (app start, foreground, stale snapshot) — silent when content is visible. */
    fun reload() {
        // No account, nothing to sync: the signed-out home never loads a space.
        if (_session.value == null) return
        if (reloading) {
            // A write's stale signal landed mid-fetch: that fetch may predate
            // the write, so fetch again once it finishes instead of dropping it.
            reloadQueued = true
            return
        }
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch { reloadInternal(retryAttempted = false, manual = false) }
    }

    /**
     * Port of `reload(retryAttempted:)` including the 700ms cancellation retry.
     * The spinner only shows for manual refreshes, or when there is nothing to
     * show yet (no cached spaces) — a background sync with visible content
     * stays invisible instead of spinning in the pull-to-refresh indicator.
     */
    private suspend fun reloadInternal(retryAttempted: Boolean, manual: Boolean) {
        if (reloading) {
            reloadQueued = true
            return
        }
        reloadOnce(retryAttempted, manual)
        while (reloadQueued) {
            reloadQueued = false
            reloadOnce(retryAttempted = false, manual = false)
        }
    }

    private suspend fun reloadOnce(retryAttempted: Boolean, manual: Boolean) {
        reloading = true
        val showSpinner = manual || _browser.value.snapshot.spaces.isEmpty()
        try {
            _browser.value = _browser.value.copy(loading = showSpinner)
            loadCachedPasswords()
            if (!_preferences.value.syncSpaces) {
                // Desktop tabs are switched off in the account menu: only what
                // else is switched on syncs.
                _browser.value = _browser.value.copy(loading = false, loadErrorRes = null)
                if (refreshPasswords()) markSynced()
                return
            }
            val fresh = browserRepository.refresh()
            markSynced()
            if (fresh.spaces.isEmpty()) {
                // Sync worked but the account has no spaces: Zen Sync is
                // likely not enabled on the desktop yet. Dedicated help state.
                _browser.value = _browser.value.copy(
                    loading = false,
                    loadErrorRes = null,
                    zeroSpaces = true,
                    snapshot = fresh,
                )
                refreshPasswords()
                return
            }
            // Keep the space the user is on. Fall back to the persisted id
            // (e.g. no cached snapshot yet) before clamping numerically.
            val currentId = _browser.value.snapshot.spaces
                .getOrNull(_browser.value.selectedIndex)?.id
                ?: browserRepository.lastSpaceId()
            val newIndex = currentId
                ?.let { id -> fresh.spaces.indexOfFirstOrNull { it.id == id } }
                ?: _browser.value.selectedIndex.coerceIn(0, fresh.spaces.size - 1)
            fresh.spaces.getOrNull(newIndex)?.id?.let {
                browserRepository.setLastSpaceId(it)
            }
            FaviconLoader.prefetch(fresh)
            _browser.value = _browser.value.copy(
                snapshot = fresh,
                selectedIndex = newIndex,
                loading = false,
                loadErrorRes = null,
                zeroSpaces = false,
            )
            refreshPasswords()
            considerReviewPrompt()
        } catch (e: Exception) {
            when {
                e is CancellationException && !retryAttempted -> {
                    // A cancelled job (sign-out, a newer reload) stops here;
                    // only an interrupted request is worth one retry.
                    currentCoroutineContext().ensureActive()
                    _browser.value = _browser.value.copy(
                        loading = false,
                        loadErrorRes = sleepy.haven.browser.R.string.error_interrupted,
                    )
                    delay(700)
                    reloadOnce(retryAttempted = true, manual = manual)
                    return
                }
                else -> {
                    _browser.value = _browser.value.copy(
                        loading = false,
                        loadErrorRes = FriendlyError.messageRes(e),
                    )
                    // The logins do not depend on the spaces: a failed spaces
                    // fetch must not keep them from syncing.
                    if (_session.value != null) refreshPasswords()
                }
            }

        } finally {
            reloading = false
        }
    }

    /** Remembers that a sync just worked, for the "last synced" line in the account menu. */
    private fun markSynced() {
        val at = now()
        preferencesRepository.setLastSyncedAt(at)
        _lastSyncedAt.value = at
    }

    /** Chooses what the account syncs; switching something on fetches it right away. */
    fun setSyncChoice(kind: SyncKind, enabled: Boolean) {
        preferencesRepository.setSyncChoice(kind, enabled)
        _preferences.value = when (kind) {
            SyncKind.SPACES -> _preferences.value.copy(syncSpaces = enabled)
            SyncKind.PASSWORDS -> _preferences.value.copy(syncPasswords = enabled)
            SyncKind.ACTIVITY -> _preferences.value.copy(syncActivity = enabled)
            SyncKind.TABS -> _preferences.value.copy(syncTabs = enabled)
        }
        if (enabled) {
            reload()
            return
        }
        when (kind) {
            SyncKind.PASSWORDS -> PasswordSyncService.clearMemory()
            SyncKind.ACTIVITY -> {
                activityJob?.cancel()
                _activity.value = ActivityState()
            }
            SyncKind.SPACES, SyncKind.TABS -> Unit
        }
    }

    private suspend fun loadCachedPasswords() {
        if (!_preferences.value.syncPasswords) return
        try {
            browserRepository.loadCachedPasswords()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("PasswordSync", "Could not load encrypted password cache", e)
        }
    }

    /** True when the passwords were fetched; false when they are switched off or the fetch failed. */
    private suspend fun refreshPasswords(): Boolean {
        if (!_preferences.value.syncPasswords) return false
        return try {
            browserRepository.refreshPasswords()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("PasswordSync", "Could not refresh Firefox Sync passwords", e)
            false
        }
    }

    /**
     * Native Play In-App Review dialog. Google decides whether it actually
     * appears (quota-limited; debug/sideload installs usually skip it).
     * First look waits 12s after synced tabs; if the app is closed sooner,
     * the next launch asks after a short settle. After that it asks again
     * every two weeks; Google's quota decides which of those actually show.
     */
    internal fun considerReviewPrompt() {
        if (browserRepository.isDemo()) return
        if (!_browser.value.snapshot.hasSyncedTabs) return
        if (preferencesRepository.didRequestReview()) {
            considerRepeatReviewPrompt()
            return
        }
        val alreadyArmed = preferencesRepository.didArmReviewPrompt()
        if (!alreadyArmed) {
            preferencesRepository.setDidArmReviewPrompt(true)
            reviewArmedThisProcess = true
            scheduleReviewPrompt(REVIEW_FIRST_LOOK_DELAY_MS)
            return
        }
        if (reviewArmedThisProcess) return
        reviewArmedThisProcess = true
        scheduleReviewPrompt(REVIEW_NEXT_OPEN_DELAY_MS)
    }

    private fun considerRepeatReviewPrompt() {
        if (reviewArmedThisProcess) return
        val lastAskedAt = preferencesRepository.lastReviewRequestedAt()
        if (lastAskedAt == null) {
            // Asked before repeats existed: count the two weeks from now.
            preferencesRepository.setLastReviewRequestedAt(now())
            return
        }
        if (!repeatReviewDue(lastAskedAt)) return
        reviewArmedThisProcess = true
        scheduleReviewPrompt(REVIEW_FIRST_LOOK_DELAY_MS)
    }

    private fun repeatReviewDue(lastAskedAt: Long): Boolean =
        now() - lastAskedAt >= REVIEW_REPEAT_AFTER_MS

    private fun scheduleReviewPrompt(delayMs: Long) {
        reviewJob?.cancel()
        reviewJob = viewModelScope.launch {
            delay(delayMs)
            requestReviewIfEligible()
        }
    }

    internal fun requestReviewIfEligible() {
        if (browserRepository.isDemo()) return
        val firstAsk = !preferencesRepository.didRequestReview()
        if (!firstAsk) {
            val lastAskedAt = preferencesRepository.lastReviewRequestedAt() ?: return
            if (!repeatReviewDue(lastAskedAt)) return
        }
        val state = _browser.value
        if (!state.snapshot.hasSyncedTabs) return
        if (state.showSyncSetupHint) return
        if (state.loading) return
        if (firstAsk) preferencesRepository.setDidRequestReview(true)
        preferencesRepository.setLastReviewRequestedAt(now())
        _reviewRequests.tryEmit(Unit)
    }

    fun deleteTab(id: String) {
        viewModelScope.launch {
            try {
                browserRepository.deleteTab(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("SpacesSync", "delete failed: $e")
                showDeleteError(FriendlyError.messageRes(e))
            }
        }
    }

    private var deleteErrorJob: Job? = null

    private fun showDeleteError(@StringRes reason: Int) {
        deleteErrorJob?.cancel()
        _browser.value = _browser.value.copy(deleteErrorRes = reason)
        deleteErrorJob = viewModelScope.launch {
            delay(5_000)
            _browser.value = _browser.value.copy(deleteErrorRes = null)
        }
    }

    fun renameTab(id: String, label: String) {
        // Optimistic: apply the custom name to the on-screen snapshot right
        // away, then confirm the write against the server. Without this the
        // name only appeared after the conditional write *and* the follow-up
        // full reload, which read as "the rename did not take". A failed write
        // self-corrects on the next reload.
        val normalized = SpacesSyncService.normalizedStaticLabel(label)
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.renameTab(
                _browser.value.snapshot,
                id,
                normalized,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            runCatching { browserRepository.renameTab(id, label) }
        }
    }

    fun moveTab(id: String, spaceId: String, folderId: String?) {
        // Optimistic: the tab changes place before the conditional write and
        // the follow-up reload. A failed write self-corrects on the next reload.
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.moveTab(
                _browser.value.snapshot,
                id,
                folderId,
                spaceId,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            // Put the tab back where the server has it instead of showing a
            // move that never happened.
            runCatching { tabWrites.withLock { browserRepository.moveTab(id, spaceId, folderId) } }
                .onFailure { if (it !is CancellationException) reload() }
        }
    }

    fun reorderTab(spaceId: String, id: String, section: List<String>, delta: Int) {
        viewModelScope.launch {
            runCatching { browserRepository.reorderTab(spaceId, id, section, delta) }
                .onFailure {
                    if (it is CancellationException) throw it
                    android.util.Log.e("SpacesSync", "reorder failed: $it")
                    reload()
                }
        }
    }

    /** A dragged tab landed at [targetIndex] inside [section]: move it there at once. */
    fun reorderTabTo(spaceId: String, id: String, section: List<String>, targetIndex: Int) {
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.reorderTab(
                _browser.value.snapshot,
                spaceId,
                id,
                section,
                targetIndex,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            runCatching { tabWrites.withLock { browserRepository.reorderTabTo(spaceId, id, section, targetIndex) } }
                .onFailure {
                    if (it is CancellationException) throw it
                    android.util.Log.e("SpacesSync", "reorder failed: $it")
                    reload()
                }
        }
    }

    /** Makes a folder at the space root around [tabId], shown at once. */
    fun createFolder(spaceId: String, tabId: String, name: String) {
        val folderName = name.trim()
        val current = _browser.value.snapshot
        val tab = current.space(spaceId)?.pinned
            ?.firstOrNull { it is ZenSpaces.ZenItem.Tab && it.tab.id == tabId }
            ?.let { (it as ZenSpaces.ZenItem.Tab).tab }
        if (tab == null) return
        val folderId = ZenSpaces.newTabRecordId()
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.createFolder(
                current,
                spaceId,
                ZenSpaces.ZenFolder(
                    id = folderId,
                    name = folderName,
                    icon = null,
                    tabs = listOf(tab),
                    order = listOf(tabId),
                ),
                tabId,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            runCatching { browserRepository.createFolder(spaceId, folderId, tabId, folderName) }
                .onFailure {
                    if (it is CancellationException) throw it
                    android.util.Log.e("SpacesSync", "new folder failed: $it")
                    reload()
                }
        }
    }

    /** Renames a folder at once, then writes it. */
    fun renameFolder(spaceId: String, folderId: String, name: String) {
        val folderName = name.trim()
        if (folderName.isEmpty()) return
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.renameFolder(
                _browser.value.snapshot,
                folderId,
                folderName,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            runCatching { browserRepository.renameFolder(spaceId, folderId, folderName) }
                .onFailure {
                    if (it is CancellationException) throw it
                    android.util.Log.e("SpacesSync", "rename folder failed: $it")
                    reload()
                }
        }
    }

    /** Unpacks a folder at once: its tabs and sub-folders move to the parent level. */
    fun unpackFolder(spaceId: String, folderId: String) {
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.unpackFolder(
                _browser.value.snapshot,
                folderId,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            runCatching { browserRepository.unpackFolder(spaceId, folderId) }
                .onFailure {
                    if (it is CancellationException) throw it
                    android.util.Log.e("SpacesSync", "unpack folder failed: $it")
                    reload()
                }
        }
    }

    /** Deletes a folder with its tabs at once. */
    fun deleteFolder(spaceId: String, folderId: String) {
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.deleteFolder(
                _browser.value.snapshot,
                folderId,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            runCatching { browserRepository.deleteFolder(spaceId, folderId) }
                .onFailure {
                    if (it is CancellationException) throw it
                    android.util.Log.e("SpacesSync", "delete folder failed: $it")
                    reload()
                }
        }
    }

    fun pinTab(id: String, spaceId: String) {
        // Optimistic: the row leaves the normal section and reappears at the
        // space root of the pinned section before the conditional write. A
        // failed write self-corrects on the next reload.
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.pinTab(
                _browser.value.snapshot,
                id,
                spaceId,
                System.currentTimeMillis(),
            ),
        )
        viewModelScope.launch {
            // Put the tab back in the normal section instead of showing a pin
            // that never happened.
            runCatching { tabWrites.withLock { browserRepository.pinTab(id, spaceId) } }
                .onFailure { if (it !is CancellationException) reload() }
        }
    }

    /** Pins a normal tab and puts it at [index] among the pinned items. */
    fun pinTabAt(id: String, spaceId: String, index: Int) {
        val space = _browser.value.snapshot.spaces.firstOrNull { it.id == spaceId } ?: return
        val section = space.pinned.map { it.id } + id
        val now = System.currentTimeMillis()
        val pinned = SpacesSyncCacheOps.pinTab(_browser.value.snapshot, id, spaceId, now)
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.reorderTab(pinned, spaceId, id, section, index, now),
        )
        viewModelScope.launch {
            runCatching {
                tabWrites.withLock {
                    browserRepository.pinTab(id, spaceId)
                    browserRepository.reorderTabTo(spaceId, id, section, index)
                }
            }.onFailure { if (it !is CancellationException) reload() }
        }
    }

    fun moveNode(move: NodeMove) {
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.moveNode(_browser.value.snapshot, move, System.currentTimeMillis()),
        )
        writeThenReloadOnFailure { browserRepository.moveNode(move) }
    }

    fun reorderSpaces(id: String, order: List<String>) {
        val byId = _browser.value.snapshot.spaces.associateBy { it.id }
        _browser.value = _browser.value.copy(
            snapshot = _browser.value.snapshot.copy(spaces = order.mapNotNull { byId[it] }),
        )
        writeThenReloadOnFailure { browserRepository.reorderSpaces(id, order, order.indexOf(id)) }
    }

    /**
     * Shows [order] at once and returns the write that keeps [id]'s place in
     * sync. The layout stores one row per container, so only the order within
     * [id]'s container can be written; the flag says whether that is all of it.
     */
    private fun placeEssential(id: String, order: List<String>): Pair<Boolean, (suspend () -> Unit)?> {
        val section = _browser.value.snapshot.essentials.values
            .map { bucket -> bucket.map { it.id } }
            .firstOrNull { id in it } ?: return true to null
        val inBucket = order.filter { it in section }
        val index = inBucket.indexOf(id)
        if (index < 0) return true to null
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.reorderEssential(
                _browser.value.snapshot, id, section, index, System.currentTimeMillis(),
            ),
        )
        val write: suspend () -> Unit = { browserRepository.reorderEssential(id, section, index) }
        return (inBucket.size == order.size) to write
    }

    fun reorderEssential(id: String, order: List<String>): Boolean {
        val (synced, write) = placeEssential(id, order)
        if (write != null) writeThenReloadOnFailure(write)
        return synced
    }

    fun makeEssential(id: String, spaceId: String, order: List<String> = emptyList()): Boolean {
        _browser.value = _browser.value.copy(
            snapshot = SpacesSyncCacheOps.makeEssential(_browser.value.snapshot, id, spaceId, System.currentTimeMillis()),
        )
        val (synced, write) = placeEssential(id, order)
        // A refused write (such as a full essentials row) snaps the tab back.
        writeThenReloadOnFailure {
            browserRepository.makeEssential(id, spaceId)
            write?.invoke()
        }
        return synced
    }

    /** One drag can take several writes; they go out one at a time, in the order made. */
    private val tabWrites = Mutex()

    private fun writeThenReloadOnFailure(write: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { tabWrites.withLock { write() } }.onFailure { if (it !is CancellationException) reload() }
        }
    }

    fun setSearchEngine(engine: SearchEngine) {
        preferencesRepository.setSearchEngine(engine)
        _preferences.value = _preferences.value.copy(searchEngine = engine)
    }

    /**
     * Validates and appends a custom engine, selecting it on success.
     * Returns null on success, otherwise why the draft was rejected.
     */
    fun addSearchEngine(name: String, template: String): SearchEngineValidation? {
        val error = SearchEngineTemplate.validate(name, template)
        if (error != null) return error

        val engine = SearchEngine(
            id = UUID.randomUUID().toString(),
            displayName = name.trim(),
            template = template.trim(),
            isBuiltIn = false,
        )
        val custom = _preferences.value.customSearchEngines + engine
        preferencesRepository.setCustomSearchEngines(custom)
        preferencesRepository.setSearchEngine(engine)
        _preferences.value = _preferences.value.copy(customSearchEngines = custom, searchEngine = engine)
        return null
    }

    /** Removes a custom engine; a selected one falls back to DuckDuckGo. */
    fun deleteSearchEngine(id: String) {
        val custom = _preferences.value.customSearchEngines.filterNot { it.id == id }
        preferencesRepository.setCustomSearchEngines(custom)

        var engine = _preferences.value.searchEngine
        if (engine.id == id) {
            engine = SearchEngine.DUCKDUCKGO
            preferencesRepository.setSearchEngine(engine)
        }
        _preferences.value = _preferences.value.copy(customSearchEngines = custom, searchEngine = engine)
    }

    fun setAlwaysOpenExternally(enabled: Boolean) {
        preferencesRepository.setAlwaysOpenExternally(enabled)
        _preferences.value = _preferences.value.copy(alwaysOpenExternally = enabled)
    }

    fun setEssentialsColumns(columns: EssentialsColumns) {
        preferencesRepository.setEssentialsColumns(columns)
        _preferences.value = _preferences.value.copy(essentialsColumns = columns)
    }

    fun setSaveKind(kind: SaveKind) {
        preferencesRepository.setSaveKind(kind)
        _preferences.value = _preferences.value.copy(saveKind = kind)
    }

    fun setToolbarPlacement(placement: ToolbarPlacement) {
        preferencesRepository.setToolbarPlacement(placement)
        _preferences.value = _preferences.value.copy(toolbarPlacement = placement)
    }

    fun setOpenIntoSearch(enabled: Boolean) {
        preferencesRepository.setOpenIntoSearch(enabled)
        _preferences.value = _preferences.value.copy(openIntoSearch = enabled)
    }

    fun setSuggestMostVisited(enabled: Boolean) {
        preferencesRepository.setSuggestMostVisited(enabled)
        _preferences.value = _preferences.value.copy(suggestMostVisited = enabled)
    }

    fun setThemeMode(mode: ThemeMode) {
        preferencesRepository.setThemeMode(mode)
        _preferences.value = _preferences.value.copy(themeMode = mode)
    }

    fun setOledMode(enabled: Boolean) {
        preferencesRepository.setOledMode(enabled)
        _preferences.value = _preferences.value.copy(oledMode = enabled)
    }

    fun setKeepOnlyChosenPages(enabled: Boolean) {
        preferencesRepository.setKeepOnlyChosenPages(enabled)
        _preferences.value = _preferences.value.copy(keepOnlyChosenPages = enabled)
    }

    fun setKeptPageLifetime(lifetime: KeptPageLifetime) {
        preferencesRepository.setKeptPageLifetime(lifetime)
        _preferences.value = _preferences.value.copy(keptPageLifetime = lifetime)
    }

    /** When the app last left the screen; null on a fresh start. */
    private var leftAt: Long? = null

    /**
     * The spaces screen started: on launch, or back from the background. Asks
     * for a new tab once per open when the setting is on. Signed in it waits
     * for a space to pin into; signed out there is none, so the tab opens
     * right away.
     */
    fun appCameToForeground(now: Long = System.currentTimeMillis()) {
        if (!searchOnOpenArmed) return
        searchOnOpenArmed = false
        // A quick trip to another app or to the downloads list is not a new visit.
        val away = leftAt?.let { now - it }
        leftAt = null
        if (away != null && away < NEW_VISIT_AFTER_MS) return
        val hasWhereToOpen = _session.value == null || _browser.value.snapshot.spaces.isNotEmpty()
        if (_preferences.value.openIntoSearch && hasWhereToOpen) {
            _searchOnOpenPending.value = true
        }
    }

    fun appWentToBackground(now: Long = System.currentTimeMillis()) {
        searchOnOpenArmed = true
        leftAt = now
    }

    fun consumeSearchOnOpen() {
        _searchOnOpenPending.value = false
    }

    /**
     * Takes a web link from another app, to be opened once the spaces screen is
     * up — signed out it opens over the skeleton home at once. Only
     * `http`/`https` is kept, so a crafted intent cannot put anything else in
     * front of the browser.
     */
    fun openLinkFromAnotherApp(url: String) {
        val address = sameTabUrl(url) ?: return
        _incomingLink.value = address
    }

    /** The spaces screen took the link: it opens exactly once. */
    fun consumeIncomingLink() {
        _incomingLink.value = null
    }

    /** Loads (or retries) the synced browsing history into [activity]. */
    fun loadActivity() {
        // The synced history is the account's; signed out there is nothing to ask for.
        if (_session.value == null || !_preferences.value.syncActivity) return
        activityJob?.cancel()
        activityJob = viewModelScope.launch {
            val current = _activity.value
            _activity.value = current.copy(loading = current.activity == null, errorRes = null)
            try {
                val loaded = activityRepository.load()
                _activity.value = ActivityState(activity = loaded, loading = false, errorRes = null)
            } catch (e: Exception) {
                _activity.value = _activity.value.copy(
                    loading = false,
                    errorRes = FriendlyError.messageRes(e),
                )
            }
        }
    }

    private fun <T> List<T>.indexOfFirstOrNull(predicate: (T) -> Boolean): Int? =
        indexOfFirst(predicate).takeIf { it >= 0 }

    private companion object {
        const val REVIEW_FIRST_LOOK_DELAY_MS = 12_000L
        const val REVIEW_NEXT_OPEN_DELAY_MS = 1_500L
        const val REVIEW_REPEAT_AFTER_MS = 14L * 24 * 60 * 60 * 1000
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AppViewModel(
                context.applicationContext,
                updateChecker = UpdateChecker(AndroidUpdateSkippedStore(context.applicationContext)),
            ) as T
    }
}
