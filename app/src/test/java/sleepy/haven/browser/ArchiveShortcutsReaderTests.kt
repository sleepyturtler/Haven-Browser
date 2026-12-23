package sleepy.haven.browser

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sleepy.haven.browser.data.ArchivedPagesStore
import sleepy.haven.browser.data.Boost
import sleepy.haven.browser.data.BoostMode
import sleepy.haven.browser.data.SiteBoosts
import sleepy.haven.browser.data.KeptPageLifetime
import sleepy.haven.browser.data.OpenPagesStore
import sleepy.haven.browser.data.ReaderStyle
import sleepy.haven.browser.data.SiteShortcut
import sleepy.haven.browser.data.SiteShortcutValidation
import sleepy.haven.browser.data.SiteShortcuts

class ArchiveShortcutsReaderTests {
    @get:Rule val folder = TemporaryFolder()

    private var clock = 1_000_000L
    private val day = 86_400_000L

    private fun archive(dir: File = File(folder.root, "archive")) = ArchivedPagesStore(dir, now = { clock })

    @Test
    fun archivedPagesKeepTheirDetailsAndPreview() {
        val shot = folder.newFile("shot.jpg").apply { writeText("picture") }
        val store = archive()
        val page = store.archive("https://a.example/", "A", lastUsedAt = 5, preview = shot)
        assertTrue(page.hasPreview)
        assertEquals("picture", store.previewFile(page.id).readText())
        // Survives a restart.
        val again = archive().pages.value.single()
        assertEquals("https://a.example/", again.url)
        assertEquals("A", again.title)
    }

    @Test
    fun archivedPagesGoAfterThirtyDays() {
        val store = archive()
        val page = store.archive("https://a.example/", "A", 0, null)
        clock += 30 * day - 1
        store.purgeExpired()
        assertEquals(1, store.pages.value.size)
        clock += 1
        store.purgeExpired()
        assertTrue(store.pages.value.isEmpty())
        assertFalse(store.previewFile(page.id).exists())
    }

    @Test
    fun unarchivingAndDeletingRemoveThePage() {
        val store = archive()
        val a = store.archive("https://a.example/", "A", 0, null)
        val b = store.archive("https://b.example/", "B", 0, null)
        assertEquals("https://a.example/", store.unarchive(a.id)?.url)
        store.remove(b.id)
        assertTrue(store.pages.value.isEmpty())
        assertNull(store.unarchive(a.id))
    }

    @Test
    fun expiredPagesAreOfferedToTheArchiveBeforeTheyClose() {
        val pages = OpenPagesStore(File(folder.root, "open"), now = { clock })
        val idle = pages.open("https://a.example/")
        pages.toggleKeep(idle.id, failed = false)
        pages.open("https://b.example/")
        clock += KeptPageLifetime.HALF_DAY.millis!!
        val seen = mutableListOf<String>()
        pages.closeExpired(KeptPageLifetime.HALF_DAY) { seen += it.url }
        assertEquals(listOf("https://a.example/"), seen)
        assertEquals(1, pages.pages.value.size)
    }

    @Test
    fun keywordAndTwoSpacesTurnTheShortcutOn() {
        val yt = SiteShortcut("1", "yt", "YouTube", "https://www.youtube.com/results?search_query={query}")
        val list = listOf(yt)
        assertEquals(yt, SiteShortcuts.activation("yt  ", list))
        assertEquals(yt, SiteShortcuts.activation("YT  ", list))
        assertEquals(yt, SiteShortcuts.activation("yt. ", list))
        assertEquals(yt, SiteShortcuts.activation("yt\u00A0\u00A0", list))
        assertNull(SiteShortcuts.activation("yt ", list))
        assertNull(SiteShortcuts.activation("yt.", list))
        assertNull(SiteShortcuts.activation("cats  ", list))
        assertNull(SiteShortcuts.activation("big yt  ", list))
        assertEquals(
            "https://www.youtube.com/results?search_query=lo+fi+beats",
            yt.searchUrl("lo fi beats"),
        )
        assertEquals("https://www.youtube.com/", yt.homeUrl)
    }

    @Test
    fun shortcutDraftsAreValidated() {
        val yt = SiteShortcut("1", "yt", "YouTube", "https://y.example/?q={query}")
        val t = "https://w.example/?q={query}"
        assertEquals(SiteShortcutValidation.EMPTY_KEYWORD, SiteShortcuts.validate(" ", "W", t, listOf(yt)))
        assertEquals(SiteShortcutValidation.KEYWORD_TAKEN, SiteShortcuts.validate("YT", "W", t, listOf(yt)))
        assertNull(SiteShortcuts.validate("yt", "YouTube", yt.template, listOf(yt), editingId = "1"))
        assertEquals(SiteShortcutValidation.MISSING_PLACEHOLDER, SiteShortcuts.validate("w", "W", "https://w.example/", emptyList()))
        assertEquals(SiteShortcutValidation.INVALID_URL, SiteShortcuts.validate("w", "W", "w.example", emptyList()))
    }

    @Test
    fun shortcutsSurviveEncoding() {
        val list = listOf(SiteShortcut("1", "w", "Wiki", "https://w.example/?q={query}"))
        assertEquals(list, SiteShortcuts.decode(SiteShortcuts.encode(list)))
        assertTrue(SiteShortcuts.decode("garbage").isEmpty())
    }

    @Test
    fun readerTextSizeStaysInsideItsLimits() {
        var style = ReaderStyle()
        repeat(40) { style = style.stepped(1) }
        assertEquals(ReaderStyle.MAX_SIZE_PERCENT, style.sizePercent)
        assertFalse(style.canGrow)
        repeat(40) { style = style.stepped(-1) }
        assertEquals(ReaderStyle.MIN_SIZE_PERCENT, style.sizePercent)
        assertFalse(style.canShrink)
        assertTrue(ReaderStyle().isDefault)
    }

    @Test
    fun boostsSurviveTheWireAndIgnoreBadColours() {
        val boost = Boost(
            textScale = 130,
            mode = BoostMode.DARK,
            background = "#101010",
            zapped = listOf("#banner", "div.ad"),
        )
        assertEquals(boost, Boost.fromWire(boost.toWire()))
        val bad = org.json.JSONObject().put("background", "red").put("textScale", 9000)
        val parsed = Boost.fromWire(bad)
        assertNull(parsed.background)
        assertEquals(Boost.MAX_TEXT_SCALE, parsed.textScale)
        val map = mapOf("example.com" to boost)
        assertEquals(map, SiteBoosts.decode(SiteBoosts.encode(map)))
        assertTrue(Boost().isEmpty)
        assertFalse(boost.isEmpty)
    }
}
