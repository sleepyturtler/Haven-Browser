package sleepy.haven.browser.ai

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import java.io.FilterInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val HUB = "https://huggingface.co"

/** Repositories that are open to download without an account. */
private val RECOMMENDED = listOf(
    "litert-community/Qwen3-0.6B" to "Small and quick, about 600 MB",
    "litert-community/gemma-4-E2B-it-litert-lm" to "Better answers, about 2.6 GB",
    "litert-community/gemma-4-E4B-it-litert-lm" to "Best answers, needs a high-end phone",
)

/** Lives outside the settings screen, so leaving it does not stop a long download. */
object ModelDownload {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    var running by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var message by mutableStateOf("")
        private set

    fun start(context: Context, url: String, size: Long) {
        if (running) return
        running = true
        progress = 0f
        message = "Starting..."
        val app = context.applicationContext
        job = scope.launch {
            try {
                check(app.noBackupFilesDir.usableSpace > size + 200_000_000) { "Not enough free space." }
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                try {
                    val code = connection.responseCode
                    check(code != 401 && code != 403) { "This model needs a Hugging Face sign-in." }
                    check(code == 200) { "Download failed ($code)." }
                    LocalModelProvider.install(app, android.net.Uri.parse(url).lastPathSegment.orEmpty()) {
                        object : FilterInputStream(connection.inputStream) {
                            var total = 0L
                            override fun read(b: ByteArray): Int {
                                val n = super.read(b)
                                if (n > 0) {
                                    total += n
                                    progress = (total.toFloat() / size).coerceAtMost(1f)
                                    message = "${total / 1_000_000} of ${size / 1_000_000} MB"
                                } else if (n < 0) {
                                    check(total == size) { "The download was cut short." }
                                }
                                return n
                            }
                        }
                    }
                    message = "Model installed."
                } finally {
                    connection.disconnect()
                }
            } catch (cancelled: CancellationException) {
                message = "Cancelled."
                throw cancelled
            } catch (e: Exception) {
                message = e.message ?: "Download failed."
            } finally {
                running = false
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }
}

private suspend fun getJson(url: String) = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        check(connection.responseCode == 200) { "Hugging Face answered ${connection.responseCode}." }
        JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
    } finally {
        connection.disconnect()
    }
}

/** Recommended models, a search of every .litertlm repository, then the files in the one picked. */
@Composable
fun HuggingFaceModels() {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(listOf<String>()) }
    var repo by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(listOf<Pair<String, Long>>()) }
    var status by remember { mutableStateOf("") }

    suspend fun load(block: suspend () -> Unit) {
        status = "Loading..."
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            status = e.message ?: "Could not reach Hugging Face."
        }
    }

    LaunchedEffect(query) {
        results = emptyList()
        status = ""
        if (query.isBlank()) return@LaunchedEffect
        delay(500)
        load {
            val found = getJson(
                "$HUB/api/models?filter=litert-lm&sort=downloads&limit=20&search=" +
                    URLEncoder.encode(query.trim(), "UTF-8"),
            )
            results = (0 until found.length()).map { found.getJSONObject(it).getString("id") }
            status = if (results.isEmpty()) "Nothing found." else ""
        }
    }

    LaunchedEffect(repo) {
        files = emptyList()
        val id = repo ?: return@LaunchedEffect
        load {
            val tree = getJson("$HUB/api/models/$id/tree/main")
            files = (0 until tree.length()).map { tree.getJSONObject(it) }
                .filter { it.getString("path").endsWith(".litertlm") }
                .map { it.getString("path") to it.getLong("size") }
            status = if (files.isEmpty()) "No .litertlm files here." else ""
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ModelDownload.message.isNotEmpty()) {
            ZenListGroup {
                ZenListItem(headline = ModelDownload.message)
                if (ModelDownload.running) {
                    LinearProgressIndicator(
                        progress = { ModelDownload.progress },
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        color = LocalZenColors.current.ink,
                        trackColor = LocalZenColors.current.lift,
                    )
                    ZenListItem(headline = "Cancel download", onClick = { ModelDownload.cancel() })
                }
            }
        }

        val picked = repo
        if (picked != null) {
            Label(picked)
            ZenListGroup {
                ZenListItem(headline = "Back to models", onClick = { repo = null; status = "" })
                files.forEach { (path, size) ->
                    ZenListItem(
                        headline = path,
                        supportingText = "${size / 1_000_000} MB, tap to install",
                        enabled = !ModelDownload.running,
                        onClick = { ModelDownload.start(context, "$HUB/$picked/resolve/main/$path", size) },
                    )
                }
            }
        } else {
            Label("Hugging Face")
            ZenListGroup {
                Field("Search models", query) { query = it }
                if (query.isBlank()) {
                    RECOMMENDED.forEach { (id, about) ->
                        ZenListItem(headline = id.substringAfter('/'), supportingText = about, onClick = { repo = id })
                    }
                } else {
                    results.forEach { id -> ZenListItem(headline = id, onClick = { repo = id }) }
                }
            }
        }
        if (status.isNotEmpty()) Label(status)
    }
}
