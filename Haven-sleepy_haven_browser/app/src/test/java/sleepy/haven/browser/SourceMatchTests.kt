package sleepy.haven.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sleepy.haven.browser.ai.findSource
import sleepy.haven.browser.ai.plainText

/** A tapped bullet must land on the passage it was written from, or on nothing. */
class SourceMatchTests {
    private val blocks = listOf(
        "A Honvéd az utolsó fordulóban 3-1-re kikapott a Fehérvártól. A találkozó után a szurkolók hosszan tapsoltak.",
        "A Honvédnak szóló nyilatkozatban az edző azt mondta, hogy elégedett a csapat hozzáállásával. " +
            "Hozzátette, hogy a következő meccsen javítani kell a védekezésen.",
        "A költségvetési vita a parlamentben csütörtökön folytatódik. A kormány szerint a hiány 4,5 százalék lesz.",
        "Az infláció decemberben 3,8 százalékra lassult, az elemzők szerint ez a bérnövekedés miatt tartós lehet.",
    )

    @Test
    fun paraphraseFindsItsSentenceDespiteHungarianEndings() {
        val span = findSource("**Az edző** elégedett a csapat hozzáállásával", blocks)
        assertNotNull(span)
        assertTrue(span!!.text.startsWith("A Honvédnak szóló nyilatkozatban"))
    }

    @Test
    fun numbersMustMatchWhole() {
        val span = findSource("Az infláció 3,8 százalékra lassult", blocks)
        assertNotNull(span)
        assertTrue(span!!.text.startsWith("Az infláció decemberben"))
    }

    @Test
    fun inflectedWordsStillMatch() {
        val span = findSource("A kormány szerint 4,5 százalékos lesz a hiány", blocks)
        assertEquals("A kormány szerint a hiány 4,5 százalék lesz.", span!!.text)
    }

    @Test
    fun bulletNotFromThePageFindsNothing() {
        assertNull(findSource("Ez teljesen más téma: időjárás és repülőgépek", blocks))
    }

    @Test
    fun aSingleWordIsNotEnoughToGuessFrom() {
        assertNull(findSource("[link](http://x.y) **Egyetlen** szó", blocks))
    }

    @Test
    fun markdownIsStrippedFromBullets() {
        assertEquals("Bold and code and a link it", plainText("**Bold** and `code` and [a link](http://z) _it_"))
    }
}
