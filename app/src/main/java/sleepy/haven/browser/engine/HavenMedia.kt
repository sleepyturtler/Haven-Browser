package sleepy.haven.browser.engine

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.mozilla.geckoview.MediaSession
import sleepy.haven.browser.data.AppContextHolder

/**
 * The page that is playing something, for the controls in the tabs list and
 * on the lock screen. Gecko reports a page's media through its media session;
 * this keeps the latest one, and passes the buttons back to it.
 */
object HavenMedia {
    /** What the controls show. */
    data class State(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val muted: Boolean,
        val canNext: Boolean,
        val canPrevious: Boolean,
        val artwork: Bitmap?,
    )

    private val _state = MutableStateFlow<State?>(null)

    /** Null while no page has media to control. */
    val state: StateFlow<State?> = _state

    /**
     * Whether a page is full screen (a video). Leaving the app then puts the
     * video in a small window instead of stopping it.
     */
    @Volatile
    var pageFullscreen = false

    private var page: GeckoPage? = null
    private var session: MediaSession? = null
    private var title = ""
    private var artist = ""
    private var playing = false
    private var muted = false
    private var features = 0L
    private var artwork: Bitmap? = null

    /** Whether [page] is the one with sound or video going, playing or paused. */
    fun belongsTo(page: GeckoPage) = this.page === page

    fun activated(page: GeckoPage, session: MediaSession) {
        this.page = page
        this.session = session
        title = ""
        artist = ""
        playing = false
        muted = false
        features = 0L
        artwork = null
        publish()
    }

    fun deactivated(page: GeckoPage) {
        if (this.page !== page) return
        this.page = null
        session = null
        publish()
    }

    fun metadata(page: GeckoPage, meta: MediaSession.Metadata) {
        if (this.page !== page) return
        title = meta.title.orEmpty()
        artist = meta.artist.orEmpty()
        artwork = null
        publish()
        meta.artwork?.getBitmap(256)?.accept(
            { bitmap ->
                if (this.page === page && bitmap != null) {
                    artwork = bitmap
                    publish()
                }
            },
            { },
        )
    }

    fun features(page: GeckoPage, features: Long) {
        if (this.page !== page) return
        this.features = features
        publish()
    }

    fun playing(page: GeckoPage, playing: Boolean) {
        if (this.page !== page) return
        this.playing = playing
        publish()
    }

    fun play() {
        session?.play()
    }

    fun pause() {
        session?.pause()
    }

    fun togglePlay() {
        if (playing) pause() else play()
    }

    fun next() {
        session?.nextTrack()
    }

    fun previous() {
        session?.previousTrack()
    }

    fun toggleMute() {
        muted = !muted
        session?.muteAudio(muted)
        publish()
    }

    fun stop() {
        session?.stop()
    }

    private fun publish() {
        val active = page
        val wasActive = _state.value != null
        if (active == null) {
            _state.value = null
            return
        }
        _state.value = State(
            title = title.ifBlank { active.title },
            artist = artist,
            playing = playing,
            muted = muted,
            canNext = features and MediaSession.Feature.NEXT_TRACK != 0L,
            canPrevious = features and MediaSession.Feature.PREVIOUS_TRACK != 0L,
            artwork = artwork,
        )
        // The system's media notification keeps the page playing in the background.
        if (!wasActive && AppContextHolder.isInitialized) MediaService.start(AppContextHolder.appContext)
    }
}
