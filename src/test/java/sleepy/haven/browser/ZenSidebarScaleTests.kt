package sleepy.haven.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sleepy.haven.browser.ui.theme.ZenSidebar

/** The tabs list grows with the screen, but a phone's list stays readable and compact. */
class ZenSidebarScaleTests {
    @Test
    fun aPhoneIsNotDoubled() {
        val phone = ZenSidebar.scaleForWidth(411)
        assertTrue("scale $phone", phone in 1.3f..1.5f)
        // 12.5 Zen px of title text lands near the design's 17.
        assertTrue(12.5f * phone in 16f..18.5f)
    }

    @Test
    fun neverShrinksOrBalloons() {
        assertEquals(1f, ZenSidebar.scaleForWidth(150), 0f)
        assertEquals(ZenSidebar.MaxScale, ZenSidebar.scaleForWidth(2000), 0f)
    }
}
