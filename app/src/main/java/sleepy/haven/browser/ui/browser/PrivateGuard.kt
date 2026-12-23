package sleepy.haven.browser.ui.browser

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import sleepy.haven.browser.data.PrivacySettings

/**
 * What keeps private pages to the reader: the lock that hides them after the
 * app has been away, and the flag that stops screenshots of them. The
 * activity carries both out; this holds the state they follow.
 */
object PrivateGuard {
    private val hasPrivatePages = MutableStateFlow(false)
    private val privateVisible = MutableStateFlow(false)
    private val _locked = MutableStateFlow(false)
    private var lockOnReturn = false

    /** Whether private pages are hidden behind the phone's lock right now. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    /**
     * Whether the window must refuse screenshots, screen recording and a
     * picture in Recents: a private page can be seen, and the reader asked for
     * either protection (a lock without it would still show the page in Recents).
     */
    val secure: Flow<Boolean> = combine(privateVisible, PrivacySettings.state) { visible, settings ->
        visible && (settings.blockPrivateScreenshots || settings.lockPrivatePages)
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
    }
}
