package sleepy.haven.browser.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import sleepy.haven.browser.R
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import sleepy.haven.browser.ui.theme.LocalZenColors
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Offline speech to text: Silero finds where you stop, Whisper writes it down. */
object Speech {
    private const val BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/main/"
    private val FILES = listOf("base-encoder.int8.onnx", "base-decoder.int8.onnx", "base-tokens.txt")
    private val lock = Mutex()
    // One recognizer per language, at most two: a language is fixed when the model is made.
    private val recognizers = LinkedHashMap<String, OfflineRecognizer>()

    private fun folder(context: Context) = File(context.noBackupFilesDir, "speech_dictation")

    fun installed(context: Context) = FILES.all { File(folder(context), it).isFile }

    suspend fun download(context: Context, report: (String, Float) -> Unit) = withContext(Dispatchers.IO) {
        val folder = folder(context).apply { mkdirs() }
        // Close enough to the three files' combined size to drive a bar.
        val all = 161_000_000f
        var done = 0L
        FILES.forEachIndexed { index, name ->
            val target = File(folder, name)
            if (target.isFile) {
                done += target.length()
                return@forEachIndexed
            }
            val part = File(folder, "$name.part")
            val connection = URL(BASE + name).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                check(connection.responseCode == 200) { "Download failed (${connection.responseCode})." }
                var total = 0L
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            total += n
                            report(
                                "${(done + total) / 1_000_000} of about ${(all / 1_000_000).toInt()} MB",
                                ((done + total) / all).coerceAtMost(1f),
                            )
                        }
                    }
                }
                val expected = connection.contentLengthLong
                check(expected < 0 || total == expected) { "The download was cut short." }
                check(part.renameTo(target)) { "Could not save the speech model." }
                done += total
            } finally {
                connection.disconnect()
            }
        }
    }

    private var lastLanguage: String? = null
    private var identifier: SpokenLanguageIdentification? = null
    // Whether guessing may run in this process; decided once, from what the last run left behind.
    private var guessing: Boolean? = null

    private fun path(context: Context, name: String) = File(folder(context), name).absolutePath

    private fun configFor(context: Context, language: String) = OfflineRecognizerConfig(
        modelConfig = OfflineModelConfig(
            whisper = OfflineWhisperModelConfig(
                encoder = path(context, FILES[0]),
                decoder = path(context, FILES[1]),
                language = language,
                task = "transcribe",
            ),
            tokens = path(context, FILES[2]),
            numThreads = 4,
        ),
    )

    /** The model for [language]. Switching language makes a second model rather than editing the first. */
    private fun recognizer(context: Context, language: String): OfflineRecognizer {
        recognizers[language]?.let { return it }
        if (recognizers.size >= 2) {
            val oldest = recognizers.keys.first()
            recognizers.remove(oldest)?.let { runCatching { it.release() } }
        }
        return OfflineRecognizer(config = configFor(context, language)).also { recognizers[language] = it }
    }

    /**
     * Only languages the person ticked in settings. With one, there is nothing to decide.
     * With several, the model listens first; if it names a language outside the list, the
     * last language used (or the first ticked) is used instead. If the app ever died while
     * guessing, guessing stays off until the choice of languages is changed.
     */
    private fun chooseLanguage(context: Context, samples: FloatArray): String {
        val mine = SpeechLanguages.selected(context)
        if (mine.size == 1) return mine[0].also { lastLanguage = it }
        val allowed = guessing ?: SpeechLanguages.guessingAllowed(context).also { guessing = it }
        var detected: String? = null
        if (allowed) {
            val first = identifier == null
            if (first) SpeechLanguages.guessingStarting(context)
            detected = runCatching {
                val id = identifier ?: SpokenLanguageIdentification(
                    config = SpokenLanguageIdentificationConfig(
                        whisper = SpokenLanguageIdentificationWhisperConfig(
                            encoder = path(context, FILES[0]),
                            decoder = path(context, FILES[1]),
                        ),
                        numThreads = 2,
                    ),
                ).also { identifier = it }
                val stream = id.createStream()
                try {
                    stream.acceptWaveform(samples, 16_000)
                    id.compute(stream)
                } finally {
                    stream.release()
                }
            }.getOrNull()
            if (first) {
                SpeechLanguages.guessingWorked(context)
                // It threw instead of working: do not try again in this run.
                if (identifier == null) guessing = false
            }
        }
        return (detected?.takeIf { it in mine } ?: lastLanguage?.takeIf { it in mine } ?: mine[0])
            .also { lastLanguage = it }
    }

    /**
     * One spoken turn; empty text if nothing was said. The caller holds the mic permission.
     *
     * For a call that talks back: [busy] says the phone is thinking or speaking, [waiting] says
     * whether the ten quiet seconds are counting, and [onSpeechStart] fires once when the person
     * starts talking over the phone. Its own voice is not mistaken for theirs: while [busy], only
     * sustained, loud speech counts, and a sentence that ends without that is dropped as an echo.
     */
    @SuppressLint("MissingPermission")
    suspend fun listen(
        context: Context,
        stopped: () -> Boolean = { false },
        level: (Float) -> Unit = {},
        waiting: () -> Boolean = { true },
        busy: () -> Boolean = { false },
        onSpeechStart: () -> Unit = {},
        call: Boolean = false,
        silence: Float = 0.9f,
        language: String? = null,
    ): Heard = withContext(Dispatchers.Default) {
        lock.withLock {
            val vad = Vad(
                assetManager = context.assets,
                config = VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = "silero_vad.onnx",
                        threshold = 0.5f,
                        // Long enough to think mid-sentence, short enough not to feel slow.
                        minSilenceDuration = silence,
                        minSpeechDuration = 0.25f,
                        windowSize = 512,
                        maxSpeechDuration = 28f,
                    ),
                    sampleRate = 16_000,
                ),
            )
            var mic: AudioRecord? = null
            val effects = mutableListOf<AudioEffect>()
            try {
                val minimum = AudioRecord.getMinBufferSize(
                    16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                )
                val record = AudioRecord(
                    // The call source comes with echo cancelling, so the phone can be heard over its own voice.
                    if (call) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 8192),
                )
                mic = record
                check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone is busy." }
                if (call) {
                    if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId)?.let {
                        it.setEnabled(true)
                        effects += it
                    }
                    if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId)?.let {
                        it.setEnabled(true)
                        effects += it
                    }
                }
                record.startRecording()
                val buffer = ShortArray(512)
                var quiet = 0
                var heard = false
                var streak = 0
                var interrupted = false
                var wasStopped = false
                while (true) {
                    ensureActive()
                    if (!vad.empty()) {
                        // A sentence that ended while the phone was talking, and was never an
                        // interruption, is the phone hearing itself.
                        if (interrupted || !busy()) {
                            val text = transcribe(context, vad.front().samples, language)
                            if (text.isNotBlank() || wasStopped) {
                                record.stop()
                                return@withLock Heard(text, lastLanguage.orEmpty())
                            }
                        }
                        vad.pop()
                        heard = false
                        interrupted = false
                        streak = 0
                        continue
                    }
                    // Stop keeps what was said so far.
                    if (stopped()) {
                        wasStopped = true
                        vad.flush()
                        if (vad.empty()) {
                            record.stop()
                            return@withLock Heard("", "")
                        }
                        continue
                    }
                    val n = record.read(buffer, 0, buffer.size)
                    check(n > 0) { "The microphone stopped." }
                    val samples = FloatArray(n) { buffer[it] / 32768f }
                    val peak = samples.maxOf { kotlin.math.abs(it) }
                    level((peak * 3).coerceAtMost(1f))
                    vad.acceptWaveform(samples)
                    val speaking = vad.isSpeechDetected()
                    if (busy()) {
                        streak = if (speaking && peak > 0.04f) streak + 1 else 0
                        if (!interrupted && streak >= 10) {
                            interrupted = true
                            heard = true
                            onSpeechStart()
                        }
                    } else {
                        streak = 0
                        heard = heard || speaking
                    }
                    if (!heard && waiting()) quiet += n
                    if (!heard && quiet > 16_000 * 10) {
                        record.stop()
                        return@withLock Heard("", "")
                    }
                }
                Heard("", "")
            } finally {
                effects.forEach { runCatching { it.release() } }
                mic?.release()
                vad.release()
            }
        }
    }

    /** [forced] is the language to write in; without it the language is chosen from the ticked ones. */
    private fun transcribe(context: Context, samples: FloatArray, forced: String? = null): String {
        val language = forced?.also { lastLanguage = it } ?: chooseLanguage(context, samples)
        val engine = recognizer(context, language)
        val stream = engine.createStream()
        return try {
            stream.acceptWaveform(samples, 16_000)
            engine.decode(stream)
            engine.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }
}

/** What was said, and the language it was written in. */
data class Heard(val text: String, val language: String)

/** Shows [content] once the mic is allowed and, when [needsModel], the Whisper model is on the phone. */
@Composable
fun SpeechReady(onCancel: () -> Unit, needsModel: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var allowed by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var installed by remember { mutableStateOf(Speech.installed(context)) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (!it) onCancel()
    }
    LaunchedEffect(Unit) { if (!allowed) request.launch(Manifest.permission.RECORD_AUDIO) }
    val sizeNote = stringResource(R.string.speech_download_size)
    if (allowed && (installed || !needsModel)) {
        content()
    } else if (allowed) {
        AlertDialog(
            // A stray tap outside must not abandon a long download; Cancel still does.
            onDismissRequest = { if (!busy) onCancel() },
            title = {
                Text(
                    stringResource(
                        if (busy) R.string.speech_downloading_title else R.string.speech_download_title,
                    ),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(status.ifEmpty { sizeNote })
                    if (busy) LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            Speech.download(context) { text, fraction ->
                                status = text
                                progress = fraction
                            }
                            installed = true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            status = e.message ?: context.getString(R.string.speech_download_failed)
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.speech_download)) }
            },
            dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/**
 * Dictation in place of the search field: the words as they are said, a stop button, and, with two
 * languages, a chip to switch between them. The phone's own recognizer does it where it can; Whisper
 * is the fallback, for an old phone or a language the phone has no pack for.
 */
@Composable
fun InlineDictation(onText: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var system by remember { mutableStateOf(SystemDictation.available(context)) }
    SpeechReady(onDone, needsModel = !system) {
        Dictation(system, onNoPack = { system = false }, onText, onDone)
    }
}

@Composable
private fun Dictation(system: Boolean, onNoPack: () -> Unit, onText: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val zen = LocalZenColors.current
    val languages = remember { SpeechLanguages.selected(context) }
    var language by remember { mutableStateOf(languages[0]) }
    var level by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf("") }
    var writing by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    val stop = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val control = remember { SystemDictation.Control() }
    // Switching the language starts the listening again in the other one.
    LaunchedEffect(system, language) {
        partial = ""
        error = ""
        try {
            if (system && Build.VERSION.SDK_INT >= 33) {
                when (val outcome = SystemDictation.listen(context, language, control, { level = it }, { partial = it })) {
                    is SystemDictation.Outcome.Text -> {
                        if (outcome.text.isNotEmpty()) onText(outcome.text)
                        onDone()
                    }
                    SystemDictation.Outcome.Unavailable -> onNoPack()
                    is SystemDictation.Outcome.Failed -> error = outcome.message
                }
            } else {
                val heard = Speech.listen(context, stopped = stop::get, level = { level = it }, silence = 1.2f, language = language)
                if (heard.text.isNotEmpty()) onText(heard.text)
                onDone()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            error = e.message ?: context.getString(R.string.speech_dictation_failed)
        }
    }
    val height by animateFloatAsState(if (writing) 0f else level, tween(140), label = "level")
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(
        0f,
        (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "phase",
    )
    Row(Modifier.fillMaxSize().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (error.isNotEmpty()) {
                Text(error, color = zen.coral, maxLines = 1)
            } else if (partial.isNotEmpty()) {
                Text(partial, color = zen.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Canvas(Modifier.fillMaxWidth().height(34.dp)) {
                    // Three waves of different pitch and speed, pinched at both ends.
                    listOf(Triple(1.6f, 1, 1f), Triple(2.3f, -1, 0.5f), Triple(3.1f, 2, 0.25f))
                        .forEach { (cycles, speed, alpha) ->
                            val path = Path()
                            for (i in 0..64) {
                                val t = i / 64f
                                val pinch = kotlin.math.sin(Math.PI * t).toFloat()
                                val wave = kotlin.math.sin(t * cycles * 2 * Math.PI.toFloat() + phase * speed)
                                val y = center.y + wave * pinch * size.height / 2 * (0.08f + 0.9f * height) * alpha
                                if (i == 0) path.moveTo(0f, y) else path.lineTo(t * size.width, y)
                            }
                            drawPath(path, zen.ink.copy(alpha = alpha), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                        }
                }
            }
        }
        if (languages.size > 1 && error.isEmpty() && !writing) {
            Text(
                language.uppercase(),
                Modifier.clip(CircleShape).background(zen.lift)
                    .clickable { language = languages.first { it != language } }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = zen.ink,
            )
        }
        IconButton(onClick = {
            if (error.isNotEmpty()) {
                onDone()
            } else {
                writing = true
                stop.set(true)
                control.stop()
            }
        }) { Icon(Icons.Outlined.Stop, contentDescription = stringResource(R.string.speech_stop_dictation), tint = zen.ink) }
    }
}
