package sleepy.haven.browser

import org.junit.Assert.assertEquals
import org.junit.Test
import sleepy.haven.browser.data.cleanUrl

class CleanUrlTests {
    @Test
    fun sourceGoesOnlyWhenItIsAdvertising() {
        val base = "https://example.com/a"
        assertEquals(base, cleanUrl("$base?source=fb_ads"))
        assertEquals(base, cleanUrl("$base?source=Email-Campaign"))
        for (kept in listOf("en", "github", "12345", "ad_hoc", "")) {
            assertEquals("$base?source=$kept", cleanUrl("$base?source=$kept"))
        }
    }
}
