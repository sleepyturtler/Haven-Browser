package sleepy.haven.browser.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** A .litertlm file the user picked or downloaded, run on one background thread. */
class LocalModelProvider(private val context: Context) : PageAiProvider {
    // The engine refuses anything over 4,096 tokens, input and answer together.
    override val contextTokens = 3_800

    override fun streamResponse(
        systemPrompt: String,
        pageContext: String,
        userPrompt: String,
        status: (String) -> Unit,
    ) = flow {
        check(file(context).isFile) { "Add a model file in AI controls." }
        // The lock is also held while the model loads ahead of the first question.
        if (engine == null) status("Loading model")
        lock.withLock {
            var attempt = 0
            while (true) {
                var emitted = false
                try {
                    if (engine == null) status("Loading model")
                    val loaded = load(context)
                    status("Thinking")
                    // Each retry halves the page, so a too-long prompt cannot fail the same way twice.
                    val room = pageBudget(contextTokens, ANSWER_ROOM, systemPrompt, userPrompt)
                    val budget = minOf(room, PAGE_TOKENS) shr attempt
                    val page = relevant(pageContext, userPrompt, budget.coerceAtLeast(200))
                    val raw = StringBuilder()
                    var sent = 0
                    val asked = System.currentTimeMillis()
                    // Marked while the graphics chip works: an app that dies in here is noticed next time.
                    val onGpu = backend == "GPU"
                    if (onGpu) gpuBusy(true)
                    try {
                        loaded.createConversation().use { conversation ->
                            answerFlow(conversation, "$systemPrompt\n\nPAGE:\n$page\n\nREQUEST: $userPrompt /no_think")
                                .collect {
                                    if (raw.isEmpty()) {
                                        Log.d("HavenAI", "$backend: first token after ${System.currentTimeMillis() - asked} ms")
                                    }
                                    raw.append(it.toString())
                                    val visible = visibleAnswer(raw.toString())
                                    if (visible.length > sent) {
                                        emitted = true
                                        emit(visible.substring(sent))
                                        sent = visible.length
                                    }
                                }
                        }
                    } finally {
                        if (onGpu) gpuBusy(false)
                    }
                    Log.d("HavenAI", "done in ${System.currentTimeMillis() - asked} ms, thought: ${"</think>" in raw && raw.toString().substringAfter("<think>").substringBefore("</think>").isNotBlank()}")
                    return@withLock
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    if (emitted || attempt >= 2) throw friendly(e)
                    when {
                        isTooLong(e) -> Unit
                        isTimeout(e) -> {
                            status("Reloading model")
                            closeEngine()
                        }
                        else -> throw e
                    }
                    attempt++
                }
            }
        }
    }.flowOn(thread)

    private fun friendly(e: Exception): Exception = when {
        isTimeout(e) -> IllegalStateException("The model took too long to answer. Try a shorter question, or another model.")
        isTooLong(e) -> IllegalStateException("This page is too long for the local model, even trimmed. Try another model.")
        else -> e
    }

    companion object {
        const val GPU_ON = "local_gpu"

        /** The graphics chip is tried first, unless it was switched off or it crashed. */
        const val GPU_DEFAULT = true

        /** Set while the graphics chip is loading or writing. Still set at the next start: the app died in there. */
        private const val GPU_PENDING = "local_gpu_pending"

        /** The graphics chip crashed the app; the processor is used until the switch is turned off and on. */
        const val GPU_FAILED = "local_gpu_failed"
        private const val ANSWER_ROOM = 512
        // ponytail: less page means a faster first word; raise it if answers miss things.
        private const val PAGE_TOKENS = 1_800

        private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        private val lock = Mutex()
        private var engine: Engine? = null
        private var prefs: SharedPreferences? = null

        /** Saved at once when it goes on, because the next thing that happens may be the crash. */
        private fun gpuBusy(on: Boolean) {
            val edit = prefs?.edit()?.putBoolean(GPU_PENDING, on) ?: return
            if (on) edit.commit() else edit.apply()
        }

        /**
         * The answer as a flow. Cancelling the library's own flow does not stop the model, and
         * closing a conversation that is still writing can crash the app, most of all on the graphics
         * chip. So cancelling here stops the model and waits for it to finish before the flow ends.
         */
        private fun answerFlow(conversation: Conversation, text: String): Flow<Message> = callbackFlow {
            val finished = CountDownLatch(1)
            conversation.sendMessageAsync(
                text,
                object : MessageCallback {
                    override fun onMessage(message: Message) {
                        trySend(message)
                    }

                    override fun onDone() {
                        finished.countDown()
                        this@callbackFlow.close()
                    }

                    override fun onError(throwable: Throwable) {
                        finished.countDown()
                        this@callbackFlow.close(throwable)
                    }
                },
            )
            awaitClose {
                if (finished.count > 0L) {
                    runCatching { conversation.cancelProcess() }
                    // Runs on the model's own thread; the model reports back from another one.
                    finished.await(5, TimeUnit.SECONDS)
                }
            }
        }

        /** "GPU" or "CPU" once the model is loaded, for AI controls. */
        @Volatile
        var backend: String = ""
            private set

        private const val CHOSEN = "local_model"

        /** Goes up when the models change, so screens that list them redraw. */
        var revision by mutableIntStateOf(0)
            private set

        private fun folder(context: Context) = File(context.noBackupFilesDir, "genai_models")

        /** Every model on the phone, by name. */
        fun models(context: Context): List<File> =
            folder(context).listFiles { found -> found.isFile && found.name.endsWith(".litertlm") }
                .orEmpty().sortedBy { it.name.lowercase() }

        /** The model in use: the chosen one, or else any that is there. A missing file when none is. */
        fun file(context: Context): File {
            val chosen = context.getSharedPreferences("ai", Context.MODE_PRIVATE).getString(CHOSEN, null)
            val all = models(context)
            return all.firstOrNull { it.name == chosen } ?: all.firstOrNull() ?: File(folder(context), "local.litertlm")
        }

        /** What a model file is called on screen. */
        fun label(file: File): String =
            if (file.name == "local.litertlm") "Imported model" else file.name.removeSuffix(".litertlm")

        private fun choose(context: Context, name: String) {
            context.getSharedPreferences("ai", Context.MODE_PRIVATE).edit().putString(CHOSEN, name).apply()
            revision++
        }

        /** Switches to another model; the next question loads it. */
        suspend fun select(context: Context, model: File) = lock.withLock {
            kotlinx.coroutines.withContext(thread) { closeEngine() }
            choose(context, model.name)
        }

        suspend fun delete(context: Context, model: File) = lock.withLock {
            kotlinx.coroutines.withContext(thread) { closeEngine() }
            model.delete()
            sleepy.haven.browser.data.AppCache.modelDir(context).deleteRecursively()
            revision++
        }

        /** Loads the model ahead of the first question. Does nothing without a model file. */
        suspend fun preload(context: Context) = lock.withLock {
            kotlinx.coroutines.withContext(thread) {
                if (file(context).isFile) load(context)
            }
        }

        /**
         * Tries the graphics chip first, unless it was switched off in AI controls or it crashed the
         * app (a start that finds it still marked busy means the app died while it was working).
         * The processor is the fallback for both. The switch itself is only ever changed by hand.
         */
        private fun load(context: Context): Engine {
            engine?.let { return it }
            val saved = context.getSharedPreferences("ai", Context.MODE_PRIVATE)
            prefs = saved
            if (saved.getBoolean(GPU_PENDING, false)) {
                saved.edit().putBoolean(GPU_FAILED, true).putBoolean(GPU_PENDING, false).commit()
            }
            val path = file(context).absolutePath
            val cache = sleepy.haven.browser.data.AppCache.modelDir(context).path
            if (saved.getBoolean(GPU_ON, GPU_DEFAULT) && !saved.getBoolean(GPU_FAILED, false)) {
                val gpu = Engine(EngineConfig(modelPath = path, backend = Backend.GPU(), cacheDir = cache))
                gpuBusy(true)
                try {
                    gpu.initialize()
                    engine = gpu
                    backend = "GPU"
                    // Loaded. The next answer marks it busy again while it writes.
                    gpuBusy(false)
                    return gpu
                } catch (e: Throwable) {
                    gpuBusy(false)
                    // A missing graphics library is an Error, not an Exception: fall back for both.
                    if (e is CancellationException || e is OutOfMemoryError) throw e
                    runCatching { gpu.close() }
                }
            }
            val cpu = Engine(EngineConfig(modelPath = path, cacheDir = cache))
            cpu.initialize()
            engine = cpu
            backend = "CPU"
            return cpu
        }

        private fun closeEngine() {
            runCatching { engine?.close() }
            engine = null
            backend = ""
            gpuBusy(false)
        }

        /** Frees the model's memory; the next question loads it again. */
        suspend fun unload() = lock.withLock {
            kotlinx.coroutines.withContext(thread) { closeEngine() }
        }

        /** Copies [open]'s bytes in as a model called [name] and picks it. Call off the main thread. */
        suspend fun install(context: Context, name: String, open: () -> InputStream) {
            val base = name.substringAfterLast('/').removeSuffix(".litertlm")
                .replace(Regex("[^A-Za-z0-9._ -]"), "_").take(80).trim().ifEmpty { "local" }
            val target = File(folder(context).apply { mkdirs() }, "$base.litertlm")
            val part = File(target.path + ".part")
            try {
                open().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(1 shl 20)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                        }
                    }
                }
                unload()
                check(part.renameTo(target)) { "Could not save the model." }
                choose(context, target.name)
            } finally {
                part.delete()
            }
        }
    }
}
