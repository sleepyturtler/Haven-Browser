package sleepy.haven.browser.ui.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import sleepy.haven.browser.data.BrowserHistory
import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.data.ArchivedPagesStore
import sleepy.haven.browser.data.KeptPageLifetime
import sleepy.haven.browser.data.KeptPagesPolicy
import sleepy.haven.browser.data.OpenPage
import sleepy.haven.browser.data.OpenPagesStore
import sleepy.haven.browser.data.SitePermissionStore
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.data.historyAddress
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.BrowserRepository
import sleepy.haven.browser.util.PageTitle
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The live side of one open page: its chrome state, its blocking and, while it
 * is awake, its Gecko page. Survives the Activity, so a theme change or a
 * rotation only rebuilds the view from the saved state.
 */
class PageSession(
    val id: String,
    val viewModel: MiniBrowserViewModel,
    /** The address a page without history loads when it first gets a WebView. */
    var startUrl: String,
) {
    private val main = Handler(Looper.getMainLooper())
    val blocker: PageBlocker = run {
        lateinit var created: PageBlocker
        created = PageBlocker { generation, count ->
            main.post { if (generation == created.generation) viewModel.onBlockedCountChange(count) }
        }
        created
    }

    /** The page on GeckoView while the page is awake. */
    var gecko by mutableStateOf<sleepy.haven.browser.engine.GeckoPage?>(null)

    /** Whether Gecko is running this page: false for a sleeping page. */
    val hasLiveEngine: Boolean get() = gecko != null

    fun engineCanGoBack(): Boolean = gecko?.canGoBack ?: false
    fun engineGoBack() { gecko?.goBack() }
    fun engineGoForward() { gecko?.goForward() }
    fun engineStop() { gecko?.stop() }
    fun engineReload() { gecko?.reload() }
    fun engineLoad(url: String) { gecko?.load(url) }
    fun engineUrl(): String? = gecko?.url?.takeIf { it.isNotEmpty() }
    /** The page as it last looked, for the overview. */
    var shot by mutableStateOf<ImageBitmap?>(null)
    /** Bumped when [shot] is let go, so a load still under way does not bring it back. */
    var shotGeneration = 0
    /**
     * A card out of range asked for its picture to go while the picture was
     * still in memory or on its way to disk. Main thread only.
     */
    var shotDropWanted = false
    /** True when [shot] is the picture on disk, so letting go of it loses nothing. */
    var shotStored = false
    /** Bumped each time the page first draws a new document. */
    var paintCount by mutableIntStateOf(0)
    /** Bumped to reload after a blocking change. */
    var blockingReload by mutableIntStateOf(0)
    /** A crashed renderer takes its page with it; a new key builds a fresh one. */
    var webViewGeneration by mutableIntStateOf(0)
    /** A Gecko page's back and forward list while the page is asleep, as text. */
    var geckoState: String? = null
    /** A kept Gecko page's state file has been read into [geckoState], or never needs to be. */
    var geckoStateLoaded = false
    /** A new page goes straight into the address field, once. */
    var opensWithSearch = false
    /** Private: see [OpenPage.privateProfile]. */
    var privateProfile by mutableStateOf<String?>(null)
        private set
    val isPrivate: Boolean get() = privateProfile != null
    /** A private page's answers: its own, in memory only. */
    private var privateAnswers: SitePermissionStore? = null

    fun makePrivate(profile: String?) {
        privateProfile = profile
        privateAnswers = null
    }

    /** The phone's answers, or this private page's own. */
    val permissions: SitePermissionStore
        get() = if (isPrivate) privateAnswers ?: SitePermissionStore().also { privateAnswers = it } else SitePermissions
    /** The address last put in the history, so a reload or a wake is no new visit. */
    var lastVisit: String? = null
    /** The page's open questions, oldest first. Shown while it is on screen. */
    val prompts = mutableStateListOf<BrowserPrompt>()

    /** The saved logins offered for the focused field, shown above the keyboard. */
    var loginChoices by mutableStateOf<sleepy.haven.browser.engine.LoginChoices?>(null)

    /** The page is gone: its questions end with it. */
    fun dismissPrompts() {
        loginChoices?.dismiss()
        loginChoices = null
        val open = prompts.toList()
        prompts.clear()
        open.forEach(BrowserPrompt::dismiss)
    }

    init {
        viewModel.documentTitle = documentTitle@{
            gecko?.title?.takeIf { it.isNotBlank() }
        }
        viewModel.readerPayload = reader@{
            gecko?.let { sleepy.haven.browser.engine.ext.HavenCore.readerPayload(it) }
        }
        viewModel.highlightText = highlight@{ text, anchor, delayMs ->
            gecko?.let {
                sleepy.haven.browser.engine.ext.HavenCore.highlight(it, text, anchor, delayMs)
            } ?: false
        }
    }
}

/**
 * The open pages' Gecko pages and chrome state, on top of [store].
 *
 * The pages live here and not in the browser screen, so they outlast it, the
 * way tabs outlast a browser window. Only the most recently used pages hold a
 * live engine, listed in [live]; the others sleep with their saved state and
 * wake when they are shown.
 */
class BrowserPages(
    private val context: Context,
    val store: OpenPagesStore,
    private val repository: BrowserRepository,
) {
    private val sessions = HashMap<String, PageSession>()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One write at a time, so two can't share a temp file or outrun a delete. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** The sessions that hold a Gecko page, the one on screen included. */
    val live = mutableStateListOf<PageSession>()

    /** Most recently used last; decides which live page goes next. */
    private val recent = ArrayList<PageSession>()

    /** The session on screen. Compose state, so a swipe can end in one frame. */
    var active by mutableStateOf<PageSession?>(null)
        private set

    private var spaces: List<ZenSpaces.ZenSpace> = emptyList()
    private var currentSpaceId: String = ""

    /** Whether the app has an account right now: no pin path runs without one. */
    private var signedIn: Boolean = true

    /** Told when a page's live view goes, so the files it was reading end too. */
    var onPageLeft: ((String) -> Unit)? = null

    init {
        // "Keep only chosen pages": the others do not come back after a restart.
        // Before the removal callback: what it touches is not set up yet.
        if (keepsOnlyChosenPages()) removeUnchosen()
        store.onPageRemoved = { id ->
            live.removeAll { it.id == id }
            recent.removeAll { it.id == id }
            sessions.remove(id)
            shotBitmaps.remove(id)
        }
    }

    /** The account came or went; every page's pin path follows it. */
    fun setSignedIn(signedIn: Boolean) {
        this.signedIn = signedIn
    }

    /** The spaces a pin can go to, as the browser opens. */
    fun updateSpaces(spaces: List<ZenSpaces.ZenSpace>, currentSpaceId: String) {
        this.spaces = spaces
        this.currentSpaceId = currentSpaceId
        sessions.values.forEach { it.viewModel.updateSpaces(spaces, currentSpaceId) }
    }

    fun session(id: String): PageSession? {
        sessions[id]?.let { return it }
        val page = store.page(id) ?: return null
        return makeSession(page).also { sessions[id] = it }
    }

    private fun makeSession(page: OpenPage): PageSession {
        val viewModel = MiniBrowserViewModel(
            repository = repository,
            initialUrl = page.url.ifEmpty { null },
            initialTitle = page.title,
            spaces = spaces,
            currentSpaceId = currentSpaceId,
            isSignedIn = { signedIn },
            suggestMostVisited = { BrowserSettings.getSuggestMostVisited(context) },
        )
        val id = page.id
        viewModel.onPageChange = { url, title -> store.update(id, url, title) }
        viewModel.onPinStarted = { url -> store.markPinned(id, url) }
        viewModel.onPinFailed = { store.unmarkPinned(id) }
        viewModel.onPinned = { url ->
            store.pinned(id, url, PageTitle::sameDocument)
            sessions[id]?.let(::holdReleasedShot)
        }
        val session = PageSession(id, viewModel, page.url)
        session.makePrivate(page.privateProfile)
        if (page.isKept) {
            // The state file is read once the page asks for it ([takeGeckoState]).
            // Coming back to a page is not visiting it again.
            session.lastVisit = historyAddress(page.url)
        }
        return session
    }

    /** Opens a page and puts it on screen. */
    fun open(url: String?, title: String? = null, openedFromSpace: Boolean = false, openerId: String? = null): PageSession {
        leaveScreen(store.activeId.value)
        // A page opened from a private one is private too, with data of its own.
        val privateProfile = openerId?.let(store::page)?.privateProfile?.let { PrivateBrowsing.newProfile() }
        val page = store.open(url.orEmpty(), title.orEmpty(), openedFromSpace, openerId, privateProfile)
        val session = makeSession(page)
        session.opensWithSearch = false
        sessions[page.id] = session
        bringLive(session)
        syncActive()
        return session
    }

    /**
     * A page Gecko opened for `window.open` or a link with a target. [child]
     * keeps its connection to the page that opened it, which is what lets
     * "sign in with Google" hand its answer back, so it is shown as it is.
     */
    fun openPopup(child: sleepy.haven.browser.engine.GeckoPage, url: String?, openerId: String?): PageSession {
        leaveScreen(store.activeId.value)
        // A popup shares its opener's profile: its sign-in is for that page.
        val privateProfile = openerId?.let(store::page)?.privateProfile
        val page = store.open(url.orEmpty(), "", false, openerId, privateProfile)
        val session = makeSession(page)
        session.gecko = child
        session.opensWithSearch = false
        sessions[page.id] = session
        bringLive(session)
        syncActive()
        return session
    }

    fun activate(id: String) {
        val current = store.activeId.value
        if (current != id) leaveScreen(current)
        store.activate(id)
        session(id)?.let(::bringLive)
        syncActive()
    }

    /** Tabs left behind, newest last, for Back to walk. */
    private val trail = ArrayDeque<String>()

    private fun syncActive() {
        val old = active?.id
        active = store.activeId.value?.let(::session)
        if (old != null && old != active?.id) {
            trail.remove(old)
            trail.addLast(old)
        }
    }

    /** Shows the tab used before this one. False when there is none left. */
    fun backToLast(): Boolean {
        val here = active?.id
        while (trail.isNotEmpty()) {
            val id = trail.removeLast()
            val last = if (id != here) session(id) else null
            if (last == null) continue
            leaveScreen(here)
            store.activate(id)
            bringLive(last)
            active = last
            return true
        }
        return false
    }

    /** The page leaves the screen: its sound stops and its pin goes through. */
    private fun leaveScreen(id: String?) {
        val session = id?.let { sessions[it] } ?: return
        session.viewModel.commitPendingPinSave()
        session.viewModel.collapseMenu()
        saveHistory(session)
    }

    private fun bringLive(session: PageSession) {
        if (session !in live) live.add(session)
        recent.remove(session)
        recent.add(session)
        // The pages beside the active one stay: they are the next swipe, and
        // waking one again is what makes a switch slow.
        val (before, after) = store.neighbours()
        val beside = setOfNotNull(before?.id, after?.id)
        while (live.size > LIVE_LIMIT) {
            val oldest = recent.firstOrNull {
                it in live && it.id != store.activeId.value && it.id !in beside
            } ?: break
            recent.remove(oldest)
            live.remove(oldest)
        }
    }

    private val settling = Handler(Looper.getMainLooper())

    /** A swipe started: the order holds until the user settles on a page. */
    fun beginSwitching() {
        settling.removeCallbacksAndMessages(null)
        store.beginSwitching()
    }

    /** A swipe ended. A page stayed on for a moment becomes the most recent one. */
    fun finishSwitching(afterMs: Long = SETTLE_MS) {
        settling.removeCallbacksAndMessages(null)
        settling.postDelayed({ store.releaseSwitchingOrder() }, afterMs)
    }

    /** A page was chosen in the deck: it is the current one at once. */
    fun releaseSwitchingOrder() {
        settling.removeCallbacksAndMessages(null)
        store.releaseSwitchingOrder()
    }

    /** Wakes the pages beside the active one, so they follow the finger as real pages. */
    fun prepareNeighbours() {
        val (previous, next) = store.neighbours()
        listOfNotNull(previous, next).forEach { page ->
            session(page.id)?.let { session ->
                // The swipe shows this picture until the woken page paints.
                loadShot(session)
                if (session !in live) live.add(session)
                recent.remove(session)
                recent.add(0, session)
            }
        }
        // No picture of the active page here: reading its pixels back stalls
        // the first frames of the swipe. The page that was left is captured
        // after the switch, by [captureAfterSwitch].
    }

    /** The page just left gets its picture once the switch is on screen, not while it is under the finger. */
    fun captureAfterSwitch(session: PageSession) {
        Handler(Looper.getMainLooper()).postDelayed({ capture(session) }, 300L)
    }

    fun openPlaceholder() {
        val page = store.openPlaceholder()
        session(page.id)?.let(::bringLive)
        syncActive()
    }

    fun close(id: String) {
        store.close(id)?.let { next -> session(next)?.let(::bringLive) }
        syncActive()
    }

    /**
     * Turns a new page private or back. Its Gecko page belongs to the other
     * profile, so a fresh one takes its place.
     */
    fun setPrivate(session: PageSession, isPrivate: Boolean) {
        if (session.isPrivate == isPrivate) return
        val profile = if (isPrivate) PrivateBrowsing.newProfile() else null
        session.makePrivate(profile)
        store.setPrivate(session.id, profile)
        session.webViewGeneration++
    }

    fun closeAll() {
        store.closeAll()
        live.clear()
        recent.clear()
        sessions.clear()
        // Nothing of the pages stays in memory either: this is the reader
        // closing every page, not a sign-out.
        shotBitmaps.clear()
        syncActive()
    }

    /** Closes every page in one list: the normal pages, or the private ones. */
    fun closeAll(private: Boolean) {
        val ids = store.pages.value.filter { it.isPrivate == private }.map { it.id }
        if (ids.isEmpty()) return
        ids.forEach { store.close(it) }
        syncActive()
    }

    fun toggleKeep(id: String) {
        val session = sessions[id] ?: return
        store.toggleChosen(id, failed = session.viewModel.state.value.pageError != null)
        if (store.page(id)?.chosen == true) {
            saveHistory(session)
            capture(session)
        }
    }

    /** Back on a page a link opened, with no history left in it. */
    fun canReturnToOpener(id: String): Boolean = store.page(id)?.openerId != null

    /**
     * The browser is closing. What happens to each page is the store's call.
     * [captured]: the page on screen was already shot while it still showed —
     * once the browser has slid away its WebView is off the window and would
     * draw blank.
     */
    fun leaveBrowser(captured: Boolean = false) {
        if (!captured) active?.let { capture(it) }
        sessions.values.forEach {
            it.viewModel.commitPendingPinSave()
            saveHistory(it)
        }
        store.endSession(keepEveryPage = true, ::exit)
        // Kept pages let go of their live views; the state is saved on release.
        live.clear()
        recent.clear()
        syncActive()
        keptShotsToDisk()
    }

    /** A page that stays is saved now: the app can end without saying so. */
    fun pageLoaded(session: PageSession) {
        store.promote(session.id, keepEveryPage = true, ::exit)
        saveHistory(session)
        recordVisit(session)
    }

    /** A page that changes its address without loading, as single-page sites do. */
    fun pageAddressChanged(session: PageSession) {
        if (!session.viewModel.state.value.isLoading) recordVisit(session)
    }

    private fun recordVisit(session: PageSession) {
        if (session.isPrivate) return
        val state = session.viewModel.state.value
        val address = historyAddress(session.engineUrl()) ?: return
        // A failed load also ends in `onPageFinished`.
        if (state.pageError != null || address == session.lastVisit) return
        session.lastVisit = address
        BrowserHistory.record(address, state.currentTitle)
    }

    /** Titles often arrive after the page has finished. */
    fun pageTitleChanged(session: PageSession) {
        if (session.isPrivate) return
        val address = session.lastVisit ?: return
        if (historyAddress(session.engineUrl()) != address) return
        BrowserHistory.updateTitle(address, session.viewModel.state.value.currentTitle)
    }

    /** The app went to the background and may not come back. */
    fun appWentToBackground() {
        store.promote(keepEveryPage = true, ::exit)
        store.markActiveUsed()
        BrowserHistory.saveNow()
        sessions.values.forEach(::saveHistory)
        keptShotsToDisk()
    }

    /**
     * Pages nobody touched for the chosen time are archived: their name,
     * address and picture move to the archive in Settings, and the open page
     * goes. A private page just goes, as the archive is a visible list and a
     * private page leaves nothing of itself behind.
     */
    fun archiveExpired() {
        val archive = ArchivedPagesStore.shared(context)
        store.closeExpired(BrowserSettings.getKeptPageLifetime(context)) { archivePage(archive, it) }
        // Whatever sat in the archive past its month goes for good.
        archive.purgeExpired()
    }

    private fun archivePage(archive: ArchivedPagesStore, page: OpenPage) {
        if (page.isPrivate || !KeptPagesPolicy.isWebAddress(page.url)) return
        archive.archive(
            url = page.url,
            title = page.title,
            lastUsedAt = page.lastUsedAt,
            preview = store.snapshotFile(page.id),
        )
    }

    /** Pages never kept are archived, or deleted if the user chose that. */
    private fun removeUnchosen() {
        val archive = ArchivedPagesStore.shared(context)
        val keepCopy = BrowserSettings.getArchiveUnkept(context)
        store.pages.value.filterNot { it.chosen }.forEach { page ->
            if (keepCopy) runCatching { archivePage(archive, page) }
            store.close(page.id)
        }
    }

    /** Keeping a page is a choice only in this mode; the Keep controls exist for it alone. */
    fun keepsOnlyChosenPages(): Boolean = BrowserSettings.getKeepOnlyChosenPages(context)

    fun lifetime(): KeptPageLifetime = BrowserSettings.getKeptPageLifetime(context)

    private fun exit(page: OpenPage): OpenPagesStore.PageExit {
        val session = sessions[page.id]
        val state = session?.viewModel?.state?.value
        return OpenPagesStore.PageExit(
            failed = state?.pageError != null,
            pinnedHere = PageTitle.sameDocument(page.pinnedUrl.orEmpty(), page.url),
            browsedAway = state?.canGoBack == true,
        )
    }

    // MARK: - History

    /** Takes the Gecko page's back and forward list while it still has one. */
    fun saveHistory(session: PageSession) {
        session.gecko?.saveState()?.let { saveGeckoState(session, it) }
    }

    /** A Gecko page's saved back/forward list, read once; the page holds it from then on. */
    fun takeGeckoState(session: PageSession): String? {
        if (!session.geckoStateLoaded) {
            session.geckoStateLoaded = true
            if (session.geckoState == null && store.page(session.id)?.isKept == true) {
                session.geckoState = runCatching { store.geckoStateFile(session.id).readText() }.getOrNull()
            }
        }
        return session.geckoState.also { session.geckoState = null }
    }

    /** Keeps a Gecko page's back/forward list: in memory, and on disk when the page is kept. */
    fun saveGeckoState(session: PageSession, text: String) {
        session.geckoState = text
        if (store.page(session.id)?.isKept == true) {
            val file = store.geckoStateFile(session.id)
            writeKept(session.id, file) {
                runCatching {
                    file.parentFile?.mkdirs()
                    val temp = File(file.path + ".tmp")
                    temp.writeText(text)
                    temp.renameTo(file)
                }
            }
        }
    }

    /** Nothing of a page outlasts its keeping, whichever comes first. */
    private fun writeKept(id: String, file: File, write: () -> Unit) =
        writes.launch {
            if (store.page(id)?.isKept != true) return@launch
            write()
            if (store.page(id)?.isKept != true) file.delete()
        }

    // MARK: - Pictures

    /**
     * Draws what the page shows right now. Gecko hands over the pixels of
     * the page itself, so the bar and menus never end up in it.
     */
    fun capture(session: PageSession) {
        val page = session.gecko ?: return
        page.capture { picture ->
            if (picture == null || picture.width <= 0) return@capture
            // Scaling a full-screen screenshot takes a few dozen milliseconds:
            // keep it off the main thread so the tabs view's opening move does
            // not drop frames while the card's picture is prepared.
            io.launch {
                val scale = minOf(1f, SHOT_WIDTH_PX.toFloat() / picture.width)
                val scaled = if (scale < 1f) {
                    runCatching {
                        Bitmap.createScaledBitmap(picture, (picture.width * scale).toInt(), (picture.height * scale).toInt(), true)
                    }.getOrNull() ?: picture
                } else {
                    picture
                }
                launchOnMain { storeShot(session, scaled) }
            }
        }
    }

    private fun storeShot(session: PageSession, bitmap: Bitmap) {
        session.shot = bitmap.asImageBitmap()
        session.shotStored = false
        if (store.page(session.id)?.isKept == true) {
            writeShot(session.id, bitmap)
            // On its way to disk: the map is for pages that are not kept.
            shotBitmaps.remove(session.id)
        } else {
            shotBitmaps[session.id] = bitmap
        }
    }

    /**
     * The pictures of pages that are not kept, so a page kept later can still
     * store its own. A kept page's picture leaves as it is queued for writing.
     */
    private val shotBitmaps = HashMap<String, Bitmap>()

    /** Picture writes queued or running, per page: until done the disk may be behind. */
    private val shotWrites = HashMap<String, Int>()

    private fun keptShotsToDisk() {
        val kept = store.pages.value.filter { it.isKept }.map { it.id }.toSet()
        shotBitmaps.filterKeys { it in kept }.forEach { (id, bitmap) -> writeShot(id, bitmap) }
        shotBitmaps.keys.removeAll(kept)
        shotBitmaps.keys.retainAll(sessions.keys)
    }

    /** A page let go of keeping has lost its file: its picture waits here in case it is kept again. */
    private fun holdReleasedShot(session: PageSession) {
        if (store.page(session.id)?.isKept == true || session.id in shotBitmaps) return
        val shot = session.shot ?: return
        shotBitmaps[session.id] = shot.asAndroidBitmap()
        // The file goes with the release, so the picture in memory is no disk copy.
        session.shotStored = false
    }

    private fun writeShot(id: String, bitmap: Bitmap) {
        val target = store.snapshotFile(id)
        shotWrites[id] = (shotWrites[id] ?: 0) + 1
        // Whether this write put this very picture on disk. One that fails
        // leaves the older file behind, so the card keeps the newer picture.
        var written = false
        writeKept(id, target) {
            written = runCatching {
                target.parentFile?.mkdirs()
                val temp = File(target.path + ".tmp")
                val compressed = temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 72, it) }
                compressed && temp.renameTo(target)
            }.getOrDefault(false)
        }.invokeOnCompletion {
            launchOnMain {
                val left = (shotWrites[id] ?: 1) - 1
                if (left > 0) {
                    shotWrites[id] = left
                } else {
                    shotWrites.remove(id)
                    sessions[id]?.shotStored = written
                    // The card asked to drop its picture during the write and
                    // nothing else calls it: it can go only if the disk now
                    // holds what the page shows.
                    if (written) sessions[id]?.takeIf { it.shotDropWanted }?.let(::dropShot)
                }
            }
        }
    }

    /**
     * Reads a kept page's picture back from its file. Letting go of the page
     * deletes that file, and a card far from the deck's focus has already
     * dropped the picture, so it must be here before that happens. One small
     * JPEG, read on the spot for a rare action the reader started.
     */
    private fun restoreShot(session: PageSession) {
        if (session.shot != null) return
        val file = store.snapshotFile(session.id)
        if (!file.exists()) return
        // Pictures are opaque: 565 needs half the memory at the same size.
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val image = runCatching { BitmapFactory.decodeFile(file.path, options) }.getOrNull() ?: return
        session.shot = image.asImageBitmap()
        session.shotStored = false
    }

    /** Loads the stored picture of a page that has none in memory. */
    fun loadShot(session: PageSession) {
        // Back in range: a drop wanted earlier is no longer wanted.
        session.shotDropWanted = false
        if (session.shot != null) return
        val file = store.snapshotFile(session.id)
        if (!file.exists()) return
        val generation = session.shotGeneration
        io.launch {
            // Pictures are opaque: 565 needs half the memory at the same size.
            val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
            val image = runCatching { BitmapFactory.decodeFile(file.path, options) }.getOrNull() ?: return@launch
            launchOnMain {
                // Let go again while it loaded: the card is no longer near.
                if (session.shot == null && session.shotGeneration == generation) {
                    session.shot = image.asImageBitmap()
                    session.shotStored = true
                }
            }
        }
    }

    /**
     * A card far from the deck's focus lets go of its picture, but only when
     * the disk can give it back: the page is kept, its picture is written and
     * no newer one is on its way. The page on screen and pages with a live
     * engine keep theirs.
     */
    fun dropShot(session: PageSession) {
        val id = session.id
        // Nothing to drop: the card keeps its picture on purpose, or has none
        // on disk to load again later.
        if (id == store.activeId.value || session.hasLiveEngine) {
            session.shotDropWanted = false
            return
        }
        if (store.page(id)?.isKept != true) {
            session.shotDropWanted = false
            return
        }
        // Still in memory or on its way to disk. Nothing calls this again when
        // the write ends, so remember the wish and finish it there.
        if (id in shotBitmaps || id in shotWrites) {
            session.shotDropWanted = true
            return
        }
        session.shotDropWanted = false
        if (session.shot != null && !(session.shotStored && store.snapshotFile(id).exists())) return
        session.shotGeneration++
        session.shot = null
        session.shotStored = false
    }

    private fun launchOnMain(block: () -> Unit) {
        Handler(Looper.getMainLooper()).post(block)
    }

    companion object {
        /** Pages with a live engine, the one on screen included. */
        const val LIVE_LIMIT = 4

        /** How long a page swiped to has to stay on to count as the current one. */
        private const val SETTLE_MS = 3_000L

        /** The same hold after a card is chosen, short enough not to feel stuck. */
        const val CHOSEN_SETTLE_MS = 1_500L

        /** Sharp enough to stand in for the whole page while it zooms. */
        private const val SHOT_WIDTH_PX = 720

        @Volatile private var shared: BrowserPages? = null

        fun shared(context: Context, repository: BrowserRepository): BrowserPages =
            shared ?: synchronized(this) {
                shared ?: BrowserPages(
                    context.applicationContext,
                    OpenPagesStore.shared(context),
                    repository,
                ).also { shared = it }
            }
    }
}
