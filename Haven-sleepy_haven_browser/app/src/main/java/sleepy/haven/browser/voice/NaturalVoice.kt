package sleepy.haven.browser.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Voices that sound like a person, not a phone: Piper voices run by sherpa-onnx, downloaded once
 * per language and then used offline. A language without one keeps the phone's own voice.
 */
object NaturalVoice {
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"

    /** The voice pack for each language, by the name of its download. */
    private val PACKS = mapOf(
        "en" to "vits-piper-en_US-lessac-medium",
        "hu" to "vits-piper-hu_HU-anna-medium",
        "de" to "vits-piper-de_DE-thorsten-medium",
        "fr" to "vits-piper-fr_FR-siwis-medium",
        "es" to "vits-piper-es_ES-davefx-medium",
        "it" to "vits-piper-it_IT-paola-medium",
    )

    // One loaded voice per language, only ever used by the speaker's own thread.
    private val engines = HashMap<String, OfflineTts>()

    private const val PREFS = "zen_natural_voice"

    /** Set while a voice loads or speaks. Still set at the next start: the app died in there. */
    private const val PENDING = "pending"
    private const val FAILED = "failed"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Called once as the app starts. A voice still marked busy means the app died while it was working. */
    fun checkLastRun(context: Context) {
        val saved = prefs(context)
        if (saved.getBoolean(PENDING, false)) {
            saved.edit().putBoolean(FAILED, true).putBoolean(PENDING, false).commit()
        }
    }

    /** True when the natural voice crashed the app; the phone's own voice is used until it is tried again. */
    fun failed(context: Context) = prefs(context).getBoolean(FAILED, false)

    fun retry(context: Context) {
        prefs(context).edit().putBoolean(FAILED, false).apply()
    }

    /** Saved at once when it goes on, because the next thing that happens may be the crash. */
    internal fun busy(context: Context, on: Boolean) {
        val edit = prefs(context).edit().putBoolean(PENDING, on)
        if (on) edit.commit() else edit.apply()
    }

    /** Downloaded, and has not crashed the app. This is what voice mode goes by. */
    fun usable(context: Context, code: String) = installed(context, code) && !failed(context)

    private fun folder(context: Context, code: String) = File(context.noBackupFilesDir, "speech_voices/$code")

    /** Whether there is a natural voice for [code] to download at all. */
    fun available(code: String) = code in PACKS

    fun installed(context: Context, code: String) = available(code) && File(folder(context, code), "tokens.txt").isFile

    suspend fun download(context: Context, code: String, report: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val pack = PACKS.getValue(code)
        val target = folder(context, code)
        val part = File(target.path + ".part")
        part.deleteRecursively()
        part.mkdirs()
        val connection = URL("$BASE$pack.tar.bz2").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            check(connection.responseCode == 200) { "Download failed (${connection.responseCode})." }
            val all = connection.contentLengthLong.takeIf { it > 0 } ?: 70_000_000L
            val counting = Counting(BufferedInputStream(connection.inputStream, 64 * 1024))
            val root = part.canonicalFile
            TarArchiveInputStream(BZip2CompressorInputStream(counting)).use { tar ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val entry = tar.nextEntry ?: break
                    // The pack's own top folder is dropped, so the files land straight in the voice's folder.
                    val relative = entry.name.substringAfter('/', "").trimStart('/')
                    if (relative.isEmpty()) continue
                    val out = File(part, relative).canonicalFile
                    check(out.path.startsWith(root.path + File.separator)) { "The voice pack has a bad file name." }
                    if (entry.isDirectory) {
                        out.mkdirs()
                        continue
                    }
                    out.parentFile?.mkdirs()
                    out.outputStream().use { output ->
                        while (true) {
                            ensureActive()
                            val n = tar.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            report((counting.count.toFloat() / all).coerceAtMost(0.99f))
                        }
                    }
                }
            }
            check(File(part, "tokens.txt").isFile && part.listFiles { f -> f.extension == "onnx" }?.isNotEmpty() == true) {
                "The voice pack is incomplete."
            }
            synchronized(engines) { engines.remove(code)?.let { runCatching { it.release() } } }
            target.deleteRecursively()
            check(part.renameTo(target)) { "Could not save the voice." }
            report(1f)
        } finally {
            connection.disconnect()
            part.deleteRecursively()
        }
    }

    /** Takes the voice off the phone again. */
    fun remove(context: Context, code: String) {
        synchronized(engines) { engines.remove(code)?.let { runCatching { it.release() } } }
        folder(context, code).deleteRecursively()
    }

    /** The loaded voice for [code]; loads it the first time, which takes a moment. */
    internal fun engine(context: Context, code: String): OfflineTts = synchronized(engines) {
        engines[code]?.let { return it }
        val dir = folder(context, code)
        val model = dir.listFiles { f -> f.extension == "onnx" }?.firstOrNull() ?: error("The voice files are missing.")
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = model.absolutePath,
                    tokens = File(dir, "tokens.txt").absolutePath,
                    dataDir = File(dir, "espeak-ng-data").absolutePath,
                ),
                numThreads = 2,
            ),
        )
        OfflineTts(config = config).also { engines[code] = it }
    }

    internal fun releaseAll() = synchronized(engines) {
        engines.values.forEach { runCatching { it.release() } }
        engines.clear()
    }

    private class Counting(input: InputStream) : FilterInputStream(input) {
        var count = 0L

        override fun read(): Int = super.read().also { if (it >= 0) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }
}

/**
 * Speaks with a [NaturalVoice], one text after the other, and says when each one starts and is
 * done. Stopping silences it at once and drops what was waiting. The audio track is only ever
 * written to and let go of on the speaker's own thread, and never waited on, so stopping from
 * another thread cannot catch it in the middle of a write.
 */
class NaturalSpeaker(private val context: Context) {
    private class Job(val code: String, val text: String, val id: String, val epoch: Int)

    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val queue = Channel<Job>(Channel.UNLIMITED)

    // Raised by stop(): a text from an earlier number is never spoken.
    @Volatile private var epoch = 0
    @Volatile private var track: AudioTrack? = null

    // Set by stop(): the next text starts on a fresh track.
    @Volatile private var recycle = false
    private var trackRate = 0
    private var written = 0L

    @Volatile private var onStart: (String) -> Unit = {}
    @Volatile private var onDone: (String) -> Unit = {}
    @Volatile private var onError: (String) -> Unit = {}

    init {
        scope.launch { for (job in queue) play(job) }
    }

    fun setListener(onStart: (String) -> Unit, onDone: (String) -> Unit, onError: (String) -> Unit) {
        this.onStart = onStart
        this.onDone = onDone
        this.onError = onError
    }

    fun speak(code: String, text: String, id: String): Boolean = queue.trySend(Job(code, text, id, epoch)).isSuccess

    /** Silent at once. Only pauses and flushes here; the track is let go of on the speaker's thread. */
    fun stop() {
        epoch++
        recycle = true
        runCatching {
            track?.pause()
            track?.flush()
        }
    }

    fun shutdown() {
        stop()
        queue.close()
        // On the speaker's own thread, once the last text is out of the way: the track, the voices, the thread.
        scope.launch {
            runCatching { track?.release() }
            track = null
            NaturalVoice.releaseAll()
            dispatcher.close()
        }
    }

    private fun newTrack(rate: Int): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            // The call's own sound path, so the microphone can cancel the echo of it.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minimum, rate * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    /** Hands the sound to the track without ever blocking, so a stop is noticed within a few milliseconds. */
    private fun write(t: AudioTrack, samples: FloatArray, job: Job): Boolean {
        var offset = 0
        while (offset < samples.size) {
            if (job.epoch != epoch) return false
            val n = t.write(samples, offset, samples.size - offset, AudioTrack.WRITE_NON_BLOCKING)
            if (n < 0) return false
            if (n == 0) {
                Thread.sleep(5)
            } else {
                offset += n
                written += n
            }
        }
        return true
    }

    private fun play(job: Job) {
        var marked = false
        try {
            if (job.epoch != epoch) return
            // If the app dies in here, the next start knows and leaves this voice alone.
            NaturalVoice.busy(context, true)
            marked = true
            onStart(job.id)
            val engine = NaturalVoice.engine(context, job.code)
            val rate = engine.sampleRate()
            if (recycle) {
                recycle = false
                runCatching { track?.release() }
                track = null
            }
            val existing = track
            val t = if (existing != null && trackRate == rate) {
                existing
            } else {
                runCatching { existing?.release() }
                newTrack(rate).also {
                    track = it
                    trackRate = rate
                    written = 0
                }
            }
            t.play()
            // The first sentence's sound starts while the rest is still being made. Nothing may
            // be thrown back into the voice's native code, so any failure just ends it.
            engine.generateWithCallback(job.text) { samples ->
                try {
                    if (write(t, samples, job)) 1 else 0
                } catch (e: Throwable) {
                    0
                }
            }
            // Done means heard, not just handed over: wait for the sound to come out.
            val head0 = runCatching { t.playbackHeadPosition.toLong() }.getOrDefault(written)
            val limit = SystemClock.elapsedRealtime() + (written - head0) * 1000 / rate + 2_000
            while (job.epoch == epoch) {
                val head = runCatching { t.playbackHeadPosition.toLong() }.getOrDefault(written)
                if (written - head <= rate / 50 || SystemClock.elapsedRealtime() > limit) break
                Thread.sleep(15)
            }
        } catch (e: Throwable) {
            if (job.epoch == epoch) onError(e.message ?: "The voice failed.")
        } finally {
            if (marked) NaturalVoice.busy(context, false)
            onDone(job.id)
        }
    }
}
