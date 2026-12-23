package sleepy.haven.browser.ui.browser

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withTimeoutOrNull
import sleepy.haven.browser.data.PrivacySettings

/**
 * What keeps private pages to the reader: the lock that hides them after the
 * app has been away, and the flag that stops screenshots of them. The
 * activity carries both out; this holds the state they follow.
 */
object PrivateGuard {
    private val hasPrivatePages = MutableStateFlow(false)
    private val privateVisible = MutableStateFlow(false)
    /** The tabs view shows the incognito list: private cards are on screen. */
    private val tabsViewPrivate = MutableStateFlow(false)
    private val _locked = MutableStateFlow(false)
    private var lockOnReturn = false

    /** Whether private pages are hidden behind the phone's lock right now. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private val _unlockRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var pendingUnlock: CompletableDeferred<Boolean>? = null

    /** The activity shows the phone's lock prompt each time this fires. */
    val unlockRequests: SharedFlow<Unit> = _unlockRequests.asSharedFlow()

    /**
     * Whether the window must refuse screenshots, screen recording and a
     * picture in Recents: a private page can be seen, and the reader asked for
     * either protection (a lock without it would still show the page in Recents).
     */
    val secure: Flow<Boolean> = combine(privateVisible, tabsViewPrivate, PrivacySettings.state) { visible, tabs, settings ->
        (visible || tabs) && (settings.blockPrivateScreenshots || settings.lockPrivatePages)
    }

    /** The tabs view switched between the normal and the incognito list. */
    fun setTabsViewPrivate(value: Boolean) {
        tabsViewPrivate.value = value
    }

    /** The pages changed: whether any is private, and whether a private page (or the list of pages) is on screen. */
    fun update(hasPrivate: Boolean, visible: Boolean) {
        hasPrivatePages.value = hasPrivate
        privateVisible.value = visible
        if (!hasPrivate) {
            _locked.value = false
            lockOnReturn = false
        }
    }

    /** The app went out of sight. A phone without a screen lock has nothing to lock with. */
    fun appLeft(deviceHasLock: Boolean) {
        if (PrivacySettings.state.value.lockPrivatePages && hasPrivatePages.value && deviceHasLock) lockOnReturn = true
    }

    /** The app came back. */
    fun appBack() {
        if (lockOnReturn) {
            lockOnReturn = false
            _locked.value = true
        }
    }

    fun unlocked() {
        _locked.value = false
        pendingUnlock?.complete(true)
        pendingUnlock = null
    }

    /** The lock prompt was closed without unlocking. */
    fun unlockCancelled() {
        pendingUnlock?.complete(false)
        pendingUnlock = null
    }

    /**
     * Asks for the phone's fingerprint, face or screen lock and waits for the
     * answer. True only when the reader passed. Used before private tabs open
     * from the tabs view.
     */
    suspend fun requestUnlock(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        pendingUnlock?.complete(false)
        pendingUnlock = answer
        _unlockRequests.tryEmit(Unit)
        return withTimeoutOrNull(AUTH_TIMEOUT_MS) { answer.await() } ?: false
    }

    private const val AUTH_TIMEOUT_MS = 120_000L
}
