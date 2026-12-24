package sleepy.haven.browser

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sleepy.haven.browser.data.GitHubReleases
import sleepy.haven.browser.data.ReleaseVersion
import sleepy.haven.browser.data.UpdateChecker
import sleepy.haven.browser.data.UpdateCheckResult
import sleepy.haven.browser.data.UpdateSkippedStore

class UpdaterTests {

    private val feed = """
        [
          {"tag_name":"v1.7.3","name":"Haven 1.7.3","body":"Faster tabs","html_url":"https://github.com/sleepyturtler/Haven-Browser/releases/tag/v1.7.3","draft":false,"prerelease":false,"assets":[{"name":"Haven-1.7.3.apk","browser_download_url":"https://github.com/sleepyturtler/Haven-Browser/releases/download/v1.7.3/Haven-1.7.3.apk"}]},
          {"tag_name":"v1.8.0-rc1","name":"Release candidate","body":"","html_url":"https://github.com/sleepyturtler/Haven-Browser/releases/tag/v1.8.0-rc1","draft":false,"prerelease":true,"assets":[]},
          {"tag_name":"v1.9.0","name":"Draft","body":"","html_url":"https://github.com/sleepyturtler/Haven-Browser/releases/tag/v1.9.0","draft":true,"prerelease":false,"assets":[]},
          {"tag_name":"v1.7.9","name":"Haven 1.7.9","body":"","html_url":"https://github.com/sleepyturtler/Haven-Browser/releases/tag/v1.7.9","draft":false,"prerelease":false,"assets":[]}
        ]
    """.trimIndent()

    private class FakeStore(var skipped: String? = null) : UpdateSkippedStore {
        override fun skippedVersion(): String? = skipped
        override fun setSkippedVersion(version: String) {
            skipped = version
        }
    }

    @Test
    fun comparesVersionTags() {
        assertTrue(ReleaseVersion.isNewer("v1.7.3", "1.7.2"))
        assertTrue(ReleaseVersion.isNewer("1.7.10", "1.7.9"))
        assertTrue(ReleaseVersion.isNewer("1.8", "1.7.2"))
        assertFalse(ReleaseVersion.isNewer("1.7.2", "1.7.2"))
        assertFalse(ReleaseVersion.isNewer("v1.6.0", "1.7.2"))
        assertFalse(ReleaseVersion.isNewer("nightly", "1.7.2"))
    }

    @Test
    fun picksNewestPublishedReleaseAndIgnoresDrafts() {
        val release = GitHubReleases.latest(feed, "1.7.2")
        assertNotNull(release)
        assertEquals("1.8.0-rc1", release!!.version)
    }

    @Test
    fun readsApkAssetOfRelease() {
        val json = """
            [{"tag_name":"v1.7.3","name":"Haven 1.7.3","body":"","html_url":"https://github.com/sleepyturtler/Haven-Browser/releases/tag/v1.7.3","draft":false,"prerelease":false,"assets":[{"name":"notes.txt","browser_download_url":"https://github.com/x/notes.txt"},{"name":"Haven-1.7.3.apk","browser_download_url":"https://github.com/x/Haven-1.7.3.apk"}]}]
        """.trimIndent()
        val release = GitHubReleases.latest(json, "1.7.2")
        assertEquals("https://github.com/x/Haven-1.7.3.apk", release?.apkUrl)
    }

    @Test
    fun noUpdateWhenCurrentVersionIsLatestOrFeedIsEmpty() = runTest {
        val current = UpdateChecker(FakeStore(), fetchReleases = {
            """[{"tag_name":"v1.7.2","name":"Haven 1.7.2","body":"","html_url":"","draft":false,"prerelease":false,"assets":[]}]"""
        })
        assertNull(current.check("1.7.2"))

        val empty = UpdateChecker(FakeStore(), fetchReleases = { "[]" })
        assertNull(empty.check("1.7.2"))

        val failing = UpdateChecker(FakeStore(), fetchReleases = { error("offline") })
        assertNull(failing.check("1.7.2"))
    }

    @Test
    fun skippedReleaseStaysHiddenUntilANewerOneAppears() = runTest {
        val store = FakeStore()
        val checker = UpdateChecker(store, fetchReleases = { feed })
        val first = checker.check("1.7.2")
        assertEquals("1.8.0-rc1", first?.version)

        checker.skip(first!!)
        assertEquals("1.8.0-rc1", store.skippedVersion())
        assertNull(checker.check("1.7.2"))

        val newerFeed = feed.replace("v1.7.9", "v1.8.1")
        assertEquals("1.8.1", checker.check("1.7.2")?.version)
    }

    @Test
    fun manualCheckShowsSkippedReleaseAndReportsOutcome() = runTest {
        val store = FakeStore(skipped = "1.8.0-rc1")
        val checker = UpdateChecker(store, fetchReleases = { feed })

        // The startup check keeps a skipped release hidden; a manual check shows it.
        assertNull(checker.check("1.7.2"))
        val result = checker.checkResult("1.7.2", ignoreSkipped = true)
        assertTrue(result is UpdateCheckResult.Available)
        assertEquals("1.8.0-rc1", (result as UpdateCheckResult.Available).release.version)

        assertEquals(UpdateCheckResult.UpToDate, checker.checkResult("1.8.0-rc1", ignoreSkipped = true))
        val failing = UpdateChecker(FakeStore(), fetchReleases = { error("offline") })
        assertEquals(UpdateCheckResult.Failed, failing.checkResult("1.7.2", ignoreSkipped = true))
    }
}
