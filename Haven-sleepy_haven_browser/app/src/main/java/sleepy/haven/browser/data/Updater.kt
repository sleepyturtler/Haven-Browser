package sleepy.haven.browser.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/**
 * One published GitHub release of the app. Only GitHub releases are compared:
 * tags and commits never start an update popup.
 */
data class AppRelease(
    /** The release tag without its leading "v", e.g. "1.8.0" or "1.8.0-rc1". */
    val version: String,
    val tagName: String,
    val name: String,
    val notes: String,
    val pageUrl: String,
    /** Direct download for the release's APK, when it has one. */
    val apkUrl: String?,
)

/** Compares dotted version numbers such as "v1.7.10" and "1.7.2". */
object ReleaseVersion {
    /** The numeric parts of a version tag. Null when the tag has none. */
    fun parse(text: String): List<Int>? {
        val core = text.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .substringBefore(' ')
        if (core.isEmpty()) return null
        val parts = core.split('.')
        if (parts.any { part -> part.isEmpty() || part.any { !it.isDigit() } }) return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    /** Negative, zero or positive as [a] is older than, equal to or newer than [b]. */
    fun compare(a: String, b: String): Int {
        val left = parse(a) ?: return 0
        val right = parse(b) ?: return 0
        for (i in 0 until maxOf(left.size, right.size)) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** True only when [candidate] is a valid version newer than [current]. */
    fun isNewer(candidate: String, current: String): Boolean =
        parse(candidate) != null && parse(current) != null && compare(candidate, current) > 0
}

/** Reads the GitHub Releases feed of the repository. */
object GitHubReleases {
    const val REPO = "sleepyturtler/Haven-Browser"
    const val API_URL = "https://api.github.com/repos/$REPO/releases?per_page=30"

    fun parse(json: String): List<AppRelease> {
        val array = try {
            JSONArray(json)
        } catch (_: Exception) {
            return emptyList()
        }
        val releases = mutableListOf<AppRelease>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            // Only published releases: drafts never prompt. Prereleases count too.
            if (item.optBoolean("draft", false)) continue
            val tagName = item.optString("tag_name").trim()
            ReleaseVersion.parse(tagName) ?: continue
            // Keeps a prerelease suffix like "-rc1", so the reader sees which one it is.
            val version = tagName.removePrefix("v").removePrefix("V")
            val pageUrl = item.optString("html_url").takeIf { it.startsWith("https://") }
                ?: "https://github.com/$REPO/releases/tag/$tagName"
            var apkUrl: String? = null
            val assets = item.optJSONArray("assets")
            if (assets != null) {
                for (j in 0 until assets.length()) {
                    val asset = assets.optJSONObject(j) ?: continue
                    val url = asset.optString("browser_download_url")
                    val name = asset.optString("name")
                    if (url.startsWith("https://") && name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = url
                        break
                    }
                }
            }
            releases += AppRelease(
                version = version,
                tagName = tagName,
                name = item.optString("name").ifBlank { tagName },
                notes = item.optString("body"),
                pageUrl = pageUrl,
                apkUrl = apkUrl,
            )
        }
        return releases
    }

    /** The newest published release that is newer than [currentVersion], or null. */
    fun latest(json: String, currentVersion: String): AppRelease? =
        parse(json)
            .filter { ReleaseVersion.isNewer(it.tagName, currentVersion) }
            .maxWithOrNull(Comparator { a, b -> ReleaseVersion.compare(a.tagName, b.tagName) })
}

/** Downloads the release feed from GitHub. */
object ReleaseFeed {
    suspend fun fetch(): String = withContext(Dispatchers.IO) {
        val connection = URL(GitHubReleases.API_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Haven-Browser-Android")
            check(connection.responseCode == 200) { "GitHub returned ${connection.responseCode}." }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}

/** Remembers the release the reader chose to skip, so its popup stays away. */
interface UpdateSkippedStore {
    fun skippedVersion(): String?
    fun setSkippedVersion(version: String)
}

class AndroidUpdateSkippedStore(context: Context) : UpdateSkippedStore {
    private val preferences = context.getSharedPreferences("updater", Context.MODE_PRIVATE)

    override fun skippedVersion(): String? = preferences.getString(KEY_SKIPPED_VERSION, null)

    override fun setSkippedVersion(version: String) {
        preferences.edit().putString(KEY_SKIPPED_VERSION, version).apply()
    }

    private companion object {
        const val KEY_SKIPPED_VERSION = "skippedVersion"
    }
}

/** What one update check found. */
sealed interface UpdateCheckResult {
    /** GitHub has a newer published release. */
    data class Available(val release: AppRelease) : UpdateCheckResult
    /** The running version is current (or its release was skipped). */
    data object UpToDate : UpdateCheckResult
    /** GitHub could not be reached or gave no answer. */
    data object Failed : UpdateCheckResult
}

/**
 * Decides which release to tell the reader about. Kept free of Android types
 * where it can be, so the comparison is testable on the JVM.
 */
class UpdateChecker(
    private val store: UpdateSkippedStore,
    private val fetchReleases: suspend () -> String = ReleaseFeed::fetch,
) {
    /** The full result of one check. */
    suspend fun checkResult(currentVersion: String, ignoreSkipped: Boolean = false): UpdateCheckResult {
        val json = try {
            fetchReleases()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return UpdateCheckResult.Failed
        }
        val release = GitHubReleases.latest(json, currentVersion) ?: return UpdateCheckResult.UpToDate
        if (!ignoreSkipped && store.skippedVersion() == release.version) return UpdateCheckResult.UpToDate
        return UpdateCheckResult.Available(release)
    }

    /**
     * The newer release to show in the popup, or null when the app is current,
     * GitHub has no newer release, the check failed, or the reader skipped it.
     */
    suspend fun check(currentVersion: String): AppRelease? =
        (checkResult(currentVersion) as? UpdateCheckResult.Available)?.release

    /** Stops this release's popup from showing again on this phone. */
    fun skip(release: AppRelease) {
        store.setSkippedVersion(release.version)
    }
}
