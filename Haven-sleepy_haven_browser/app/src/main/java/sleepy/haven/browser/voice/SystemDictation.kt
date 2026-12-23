package sleepy.haven.browser.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Dictation with the phone's own speech recognizer. It runs on the phone, so the voice stays there,
 * and it shows the words while they are being said. Needs Android 13 and a language pack for the
 * language; without them the caller falls back to Whisper.
 */
object SystemDictation {
    fun available(context: Context) = Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    sealed interface Outcome {
        /** What was heard; empty when nothing was. */
        data class Text(val text: String) : Outcome

        /** The phone has no language pack for this language. */
        data object Unavailable : Outcome

        data class Failed(val message: String) : Outcome
    }

    /** Lets the stop button finish the listening that is going on. */
    class Control {
        internal var stopper: (() -> Unit)? = null

        fun stop() {
            stopper?.invoke()
        }
    }

    /** Listens until the person stops, or goes quiet. [level] is 0 to 1; [partial] gets the words so far. */
    @RequiresApi(33)
    suspend fun listen(
        context: Context,
        language: String,
        control: Control,
        level: (Float) -> Unit,
        partial: (String) -> Unit,
    ): Outcome = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            var heard = ""
            fun finish(outcome: Outcome) {
                if (!cont.isActive) return
                control.stopper = null
                handler.post { runCatching { recognizer.destroy() } }
                cont.resume(outcome)
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            recognizer.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit

                    override fun onBeginningOfSpeech() = Unit

                    override fun onRmsChanged(rmsdB: Float) = level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() = Unit

                    override fun onError(error: Int) {
                        finish(
                            when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Outcome.Text(heard)
                                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Outcome.Unavailable
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Outcome.Failed("Allow the microphone to dictate.")
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> Outcome.Failed("The speech recognizer is busy. Try again.")
                                else -> Outcome.Failed("Dictation failed (error $error).")
                            },
                        )
                    }

                    override fun onResults(results: Bundle?) {
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        finish(Outcome.Text(text.ifEmpty { heard }))
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (text.isNotEmpty()) {
                            heard = text
                            partial(text)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                },
            )
            control.stopper = {
                runCatching { recognizer.stopListening() }
                // The recognizer normally answers at once; if it does not, what was heard so far counts.
                handler.postDelayed({ finish(Outcome.Text(heard)) }, 3_000)
            }
            cont.invokeOnCancellation {
                control.stopper = null
                handler.post {
                    runCatching {
                        recognizer.cancel()
                        recognizer.destroy()
                    }
                }
            }
            recognizer.startListening(intent)
        }
    }
}
