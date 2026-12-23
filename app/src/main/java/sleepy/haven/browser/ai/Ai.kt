package sleepy.haven.browser.ai

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class AiMode { SUMMARIZE, ASK }

/** Set by the page menu, shown by the browser screen. */
val aiRequest = mutableStateOf<AiMode?>(null)

/** The picture of the page that was pinched, while its summary is showing. */
val aiPinch = mutableStateOf<android.graphics.Bitmap?>(null)

/** Where that picture was taken on the screen, so the card can grow back to exactly there. */
val aiPinchBounds = mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)

interface PageAiProvider {
    /** The most tokens one request may use, counting the page, the instructions and the question. */
    val contextTokens: Int

    /** [status] is told, in words, what is happening before the first piece of the answer arrives. */
    fun streamResponse(
        systemPrompt: String,
        pageContext: String,
        userPrompt: String,
        status: (String) -> Unit = {},
    ): Flow<String>
}

/** Everything is off until the user turns it on. */
class AiSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences("ai", Context.MODE_PRIVATE)
    private val secrets by lazy {
        EncryptedSharedPreferences.create(
            context,
            "ai_secrets",
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun enabled(mode: AiMode) = prefs.getBoolean(mode.name, false)
    fun setEnabled(mode: AiMode, on: Boolean) = prefs.edit().putBoolean(mode.name, on).apply()
    /** On-device unless the user picks otherwise, per feature; a choice already made is never changed. */
    fun providerId(feature: String) = prefs.getString("provider_$feature", null) ?: defaultProvider()

    /**
     * Gemini Nano, until it has been found missing on this phone. Then a model on the phone,
     * then the user's server, so a feature never starts on something that cannot answer.
     */
    private fun defaultProvider(): String {
        if (!prefs.getBoolean("nano", true)) return "server"
        if (prefs.getBoolean("nano_missing", false)) {
            if (LocalModelProvider.file(context).isFile) return "local"
            if (model.isNotBlank()) return "server"
        }
        return "nano"
    }

    fun setProvider(feature: String, id: String) = prefs.edit().putString("provider_$feature", id).apply()
    fun provider(id: String): PageAiProvider = when (id) {
        "server" -> OpenAiCompatibleProvider(this)
        "local" -> LocalModelProvider(context)
        else -> GeminiNanoProvider(onMissing = { prefs.edit().putBoolean("nano_missing", true).apply() })
    }

    /** The graphics chip for the local model. On until switched off; only the person changes it. */
    var localGpu: Boolean
        get() = prefs.getBoolean(LocalModelProvider.GPU_ON, LocalModelProvider.GPU_DEFAULT)
        // Turning it off and on again is how to try it again after a crash.
        set(value) = prefs.edit().putBoolean(LocalModelProvider.GPU_ON, value).putBoolean(LocalModelProvider.GPU_FAILED, false).apply()

    /** True when the graphics chip crashed the app, so the processor is used instead. */
    val localGpuFailed: Boolean get() = prefs.getBoolean(LocalModelProvider.GPU_FAILED, false)

    var voice: Boolean
        get() = prefs.getBoolean("voice", false)
        set(value) = prefs.edit().putBoolean("voice", value).apply()

    var baseUrl: String
        get() = prefs.getString("base", "https://api.openai.com/v1")!!
        set(value) = prefs.edit().putString("base", value).apply()
    var model: String
        get() = prefs.getString("model", "")!!
        set(value) = prefs.edit().putString("model", value).apply()
    var apiKey: String
        get() = runCatching { secrets.getString("key", "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { secrets.edit().putString("key", value).apply() }
        }

    private val storage get() = File(context.noBackupFilesDir, "genai_models")

    private fun summaryFile(url: String) = File(
        storage,
        "summaries/" + MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) },
    )

    fun cachedSummary(url: String): String? = summaryFile(url).takeIf { it.isFile }?.readText()
    fun cacheSummary(url: String, text: String) {
        summaryFile(url).apply { parentFile?.mkdirs() }.writeText(text)
    }

    /** The kill switch. Speech files live elsewhere and are not touched. */
    fun disableAll(wipeKey: Boolean) {
        AiMode.entries.forEach { setEnabled(it, false) }
        voice = false
        storage.deleteRecursively()
        if (wipeKey) apiKey = ""
    }
}

/** Any server that speaks POST {base}/chat/completions with server-sent events. */
class OpenAiCompatibleProvider(private val settings: AiSettings) : PageAiProvider {
    override val contextTokens = 24_000

    override fun streamResponse(
        systemPrompt: String,
        pageContext: String,
        userPrompt: String,
        status: (String) -> Unit,
    ) = flow {
        val base = settings.baseUrl.trim().trimEnd('/')
        val local = URL(base).host in setOf("localhost", "127.0.0.1")
        require(base.startsWith("https://") || local) { "Use https, or a server on this phone." }
        require(settings.model.isNotBlank()) { "Set a model name in AI controls." }
        fun message(role: String, content: String) = JSONObject().put("role", role).put("content", content)
        val context = relevant(pageContext, userPrompt, pageBudget(contextTokens, 1_024, systemPrompt, userPrompt))
        status("Waiting for the server")
        val body = JSONObject().put("model", settings.model).put("stream", true).put(
            "messages",
            JSONArray()
                .put(message("system", "$systemPrompt\n\nPAGE:\n$context"))
                .put(message("user", userPrompt)),
        )
        val connection = URL("$base/chat/completions").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            // A redirect would carry the key somewhere else.
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Content-Type", "application/json")
            settings.apiKey.takeIf { it.isNotBlank() }
                ?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            check(connection.responseCode == 200) { "Server answered ${connection.responseCode}." }
            connection.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    currentCoroutineContext().ensureActive()
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val delta = JSONObject(data).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                    val piece = delta?.opt("content") as? String
                    if (!piece.isNullOrEmpty()) emit(piece)
                }
            }
        } finally {
            connection.disconnect()
        }
    }.flowOn(Dispatchers.IO)
}
