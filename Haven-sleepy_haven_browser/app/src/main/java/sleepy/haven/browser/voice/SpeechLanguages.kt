package sleepy.haven.browser.voice

import android.content.Context
import java.util.Locale

/** The languages the person speaks. Voice mode and dictation choose only among these. */
object SpeechLanguages {
    /** Languages Whisper writes, by its own codes. */
    val ALL = listOf(
        "en", "hu", "de", "es", "fr", "it", "pt", "nl", "pl", "ro", "cs", "sk", "hr", "sr", "sl",
        "bg", "uk", "ru", "tr", "el", "sv", "da", "no", "fi", "ar", "he", "hi", "zh", "ja", "ko",
    )

    private fun prefs(context: Context) = context.getSharedPreferences("speech", Context.MODE_PRIVATE)

    /** Never empty and at most two: until the person chooses, the phone's language. */
    fun selected(context: Context): List<String> {
        val saved = prefs(context).getString("languages", null)?.split(",").orEmpty().filter { it in ALL }
        return saved.ifEmpty { default() }.take(2)
    }

    /** Changing the choice also lets language guessing try again, if it had been switched off. */
    fun set(context: Context, languages: List<String>) {
        prefs(context).edit()
            .putString("languages", languages.filter { it in ALL }.joinToString(","))
            .putBoolean(GUESS_OFF, false)
            .putBoolean(GUESS_PENDING, false)
            .apply()
    }

    /** One language until the person ticks more: with one, no guessing is needed at all. */
    private fun default(): List<String> {
        val device = Locale.getDefault().language.let { if (it == "nb" || it == "nn") "no" else it }
        return listOf(device.takeIf { it in ALL } ?: "en")
    }

    private const val GUESS_OFF = "guess_off"
    private const val GUESS_PENDING = "guess_pending"

    /**
     * Guessing runs a second speech model. A run that started it and never finished (the app
     * died inside) turns it off. Read once, when the app first needs it.
     */
    fun guessingAllowed(context: Context): Boolean {
        val saved = prefs(context)
        if (saved.getBoolean(GUESS_PENDING, false)) {
            saved.edit().putBoolean(GUESS_OFF, true).putBoolean(GUESS_PENDING, false).commit()
        }
        return !saved.getBoolean(GUESS_OFF, false)
    }

    fun guessingStarting(context: Context) {
        prefs(context).edit().putBoolean(GUESS_PENDING, true).commit()
    }

    fun guessingWorked(context: Context) {
        prefs(context).edit().putBoolean(GUESS_PENDING, false).apply()
    }

    /** True when guessing was switched off after a crash. */
    fun guessingOff(context: Context): Boolean = prefs(context).getBoolean(GUESS_OFF, false)

    fun name(code: String): String = Locale.forLanguageTag(code).getDisplayName(Locale.getDefault())
        .replaceFirstChar { it.uppercase() }
}
