package sleepy.haven.browser.ai

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.ModelReleaseStage
import com.google.mlkit.genai.prompt.generationConfig
import com.google.mlkit.genai.prompt.modelConfig
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Gemini Nano through AICore. Nothing leaves the phone. */
class GeminiNanoProvider(private val onMissing: (() -> Unit)? = null) : PageAiProvider {
    // About 4,000 tokens of input, with a margin for the instructions.
    override val contextTokens = 3_500

    override fun streamResponse(
        systemPrompt: String,
        pageContext: String,
        userPrompt: String,
        status: (String) -> Unit,
    ) = flow {
        status("Loading model")
        val (client, state) = client()
        try {
            if (state != FeatureStatus.AVAILABLE) {
                status("Downloading model")
                client.download().collect {
                    if (it is DownloadStatus.DownloadFailed) throw it.e
                }
            }
            var attempt = 0
            while (true) {
                var emitted = false
                val budget = pageBudget(contextTokens, 0, systemPrompt, userPrompt) shr attempt
                val page = relevant(pageContext, userPrompt, budget.coerceAtLeast(200))
                status("Thinking")
                try {
                    // The article goes first so follow-up questions share the same prefix.
                    client.generateContentStream("$systemPrompt\n\nPAGE:\n$page\n\nREQUEST: $userPrompt").collect {
                        val piece = it.candidates.firstOrNull()?.text
                        if (!piece.isNullOrEmpty()) {
                            emitted = true
                            emit(piece)
                        }
                    }
                    break
                } catch (e: GenAiException) {
                    // A page that came out too long is sent again at half the size, once.
                    if (emitted || attempt >= 1 || !isTooLong(e)) throw e
                    attempt++
                }
            }
        } catch (e: GenAiException) {
            release()
            throw e
        }
    }.flowOn(Dispatchers.Default)

    /** Downloads the model if this phone can run it, reporting each step in words. */
    suspend fun prepare(report: (String) -> Unit) {
        val (client, state) = client()
        try {
            when (state) {
                FeatureStatus.AVAILABLE -> report("Gemini Nano is ready.")
                else -> client.download().collect {
                    when (it) {
                        is DownloadStatus.DownloadStarted -> report("Downloading...")
                        is DownloadStatus.DownloadProgress ->
                            report("Downloaded ${it.totalBytesDownloaded / 1_000_000} MB")
                        is DownloadStatus.DownloadCompleted -> report("Gemini Nano is ready.")
                        is DownloadStatus.DownloadFailed -> report(it.e.message ?: "Download failed.")
                    }
                }
            }
        } catch (e: GenAiException) {
            release()
            throw e
        }
    }

    companion object {
        private val lock = Mutex()
        private var cached: Pair<GenerativeModel, Int>? = null

        /** Closed when the chat closes. */
        suspend fun release() = lock.withLock {
            cached?.first?.close()
            cached = null
        }
    }

    /** Kept while the chat is open, so only the first question pays for loading. */
    suspend fun client(): Pair<GenerativeModel, Int> = lock.withLock {
        cached?.takeIf { it.second == FeatureStatus.AVAILABLE }
            ?: open().also { cached?.first?.close(); cached = it }
    }

    /**
     * Which model AICore serves differs by phone and library version, and asking for a missing
     * one throws. So try each, and prefer one that is already on the phone.
     */
    private suspend fun open(): Pair<GenerativeModel, Int> {
        val wanted = listOf<Pair<Int, Int>?>(
            null,
            ModelReleaseStage.STABLE to ModelPreference.FULL,
            ModelReleaseStage.STABLE to ModelPreference.FAST,
            ModelReleaseStage.PREVIEW to ModelPreference.FULL,
            ModelReleaseStage.PREVIEW to ModelPreference.FAST,
        )
        var usable: Pair<GenerativeModel, Int>? = null
        val errors = mutableListOf<String>()
        for (choice in wanted) {
            val client = if (choice == null) {
                Generation.getClient()
            } else {
                Generation.getClient(
                    generationConfig {
                        modelConfig = modelConfig {
                            releaseStage = choice.first
                            preference = choice.second
                        }
                    },
                )
            }
            val status = try {
                client.checkStatus()
            } catch (e: GenAiException) {
                errors += e.message.orEmpty()
                FeatureStatus.UNAVAILABLE
            }
            if (status == FeatureStatus.AVAILABLE) {
                usable?.first?.close()
                return client to status
            }
            if (status != FeatureStatus.UNAVAILABLE && usable == null) usable = client to status else client.close()
        }
        if (usable == null) onMissing?.invoke()
        return usable ?: error(
            if (android.os.Build.MODEL.startsWith("Pixel 8")) {
                "Google does not offer Gemini Nano to apps on the ${android.os.Build.MODEL}. " +
                    "The developer toggle does not add it for apps like Haven. Use Local model instead. " +
                    errors.distinct().firstOrNull().orEmpty()
            } else {
                "Gemini Nano is not offered to apps on this phone. " + errors.distinct().firstOrNull().orEmpty()
            },
        )
    }
}
