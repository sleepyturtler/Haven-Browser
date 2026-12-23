package sleepy.haven.browser.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The typeface the reader sets an article in. */
enum class ReaderFont(val storageValue: String) {
    /** The app's own sans-serif face, as the reader always looked. */
    APP("app"),
    SERIF("serif"),
    MONO("mono"),
    ;

    companion object {
        fun fromStorage(value: String?): ReaderFont = entries.firstOrNull { it.storageValue == value } ?: APP
    }
}

/** What sits behind the article. [AUTO] follows the app's light or dark theme. */
enum class ReaderBackground(val storageValue: String) {
    AUTO("auto"),
    LIGHT("light"),
    SEPIA("sepia"),
    DARK("dark"),
    BLACK("black"),
    ;

    companion object {
        fun fromStorage(value: String?): ReaderBackground = entries.firstOrNull { it.storageValue == value } ?: AUTO
    }
}

/** Space between lines of text, as a multiple of the font size. */
enum class ReaderSpacing(val storageValue: String, val lineHeightFactor: Float) {
    COMPACT("compact", 1.3f),
    NORMAL("normal", 1.5f),
    RELAXED("relaxed", 1.8f),
    ;

    companion object {
        fun fromStorage(value: String?): ReaderSpacing = entries.firstOrNull { it.storageValue == value } ?: NORMAL
    }
}

/** Space either side of the article, in dp. */
enum class ReaderMargins(val storageValue: String, val sideDp: Int) {
    NARROW("narrow", 12),
    NORMAL("normal", 22),
    WIDE("wide", 38),
    ;

    companion object {
        fun fromStorage(value: String?): ReaderMargins = entries.firstOrNull { it.storageValue == value } ?: NORMAL
    }
}

/** How the reader looks. One choice for every article. */
data class ReaderStyle(
    val font: ReaderFont = ReaderFont.APP,
    /** Text size as a percentage of the reader's base size. */
    val sizePercent: Int = DEFAULT_SIZE_PERCENT,
    val spacing: ReaderSpacing = ReaderSpacing.NORMAL,
    val margins: ReaderMargins = ReaderMargins.NORMAL,
    val background: ReaderBackground = ReaderBackground.AUTO,
) {
    val sizeScale: Float get() = sizePercent / 100f
    val canGrow: Boolean get() = sizePercent < MAX_SIZE_PERCENT
    val canShrink: Boolean get() = sizePercent > MIN_SIZE_PERCENT
    val isDefault: Boolean get() = this == ReaderStyle()

    /** One step larger or smaller; stays inside the limits. */
    fun stepped(direction: Int): ReaderStyle =
        copy(sizePercent = (sizePercent + direction * SIZE_STEP).coerceIn(MIN_SIZE_PERCENT, MAX_SIZE_PERCENT))

    companion object {
        const val DEFAULT_SIZE_PERCENT = 100
        const val MIN_SIZE_PERCENT = 70
        const val MAX_SIZE_PERCENT = 220
        const val SIZE_STEP = 10
    }
}

/** The reader's look, kept on this phone and shared by every article. */
object ReaderSettings {
    private const val PREFS_NAME = "zen_prefs"
    private const val KEY_FONT = "reader_font"
    private const val KEY_SIZE = "reader_size_percent"
    private const val KEY_SPACING = "reader_spacing"
    private const val KEY_MARGINS = "reader_margins"
    private const val KEY_BACKGROUND = "reader_background"

    private val _style = MutableStateFlow(ReaderStyle())

    @Volatile
    private var loaded = false

    val style: StateFlow<ReaderStyle> get() = _style

    /** Reads the stored look once; later calls do nothing. */
    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _style.value = ReaderStyle(
                font = ReaderFont.fromStorage(prefs.getString(KEY_FONT, null)),
                sizePercent = prefs.getInt(KEY_SIZE, ReaderStyle.DEFAULT_SIZE_PERCENT)
                    .coerceIn(ReaderStyle.MIN_SIZE_PERCENT, ReaderStyle.MAX_SIZE_PERCENT),
                spacing = ReaderSpacing.fromStorage(prefs.getString(KEY_SPACING, null)),
                margins = ReaderMargins.fromStorage(prefs.getString(KEY_MARGINS, null)),
                background = ReaderBackground.fromStorage(prefs.getString(KEY_BACKGROUND, null)),
            )
            loaded = true
        }
    }

    fun update(context: Context, change: (ReaderStyle) -> ReaderStyle) {
        ensureLoaded(context)
        val next = change(_style.value)
        _style.value = next
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FONT, next.font.storageValue)
            .putInt(KEY_SIZE, next.sizePercent)
            .putString(KEY_SPACING, next.spacing.storageValue)
            .putString(KEY_MARGINS, next.margins.storageValue)
            .putString(KEY_BACKGROUND, next.background.storageValue)
            .apply()
    }

    fun reset(context: Context) = update(context) { ReaderStyle() }
}
