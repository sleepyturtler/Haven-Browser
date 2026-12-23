package sleepy.haven.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sleepy.haven.browser.ai.estimateTokens
import sleepy.haven.browser.ai.isTimeout
import sleepy.haven.browser.ai.isTooLong
import sleepy.haven.browser.ai.pageBudget
import sleepy.haven.browser.ai.relevant

/** The page must fit the model's window in tokens, and Hungarian costs more tokens per word than English. */
class PromptTests {
    private val hungarian = "Az Honvéd edzője elmondta, hogy a csapat nagyon jól játszott a mérkőzésen. ".repeat(60)
    private val english = "The coach said the team played very well in the match and is happy today. ".repeat(60)

    @Test
    fun accentedTextCountsMoreTokensPerCharacter() {
        val perChar = { text: String -> estimateTokens(text).toDouble() / text.length }
        assertTrue(perChar(hungarian) > perChar(english))
    }

    @Test
    fun trimmedPageFitsItsBudgetAndKeepsTheParagraphAboutTheQuestion() {
        val page = (1..120).joinToString("\n") { i ->
            if (i == 77) "A Honvédnak szóló nyilatkozatban az edző azt mondta, hogy elégedett."
            else "Paragrafus $i: " + hungarian.take(300)
        }
        val budget = pageBudget(3_800, 512, "Answer from the page below.", "what did honvéd say")
        val cut = relevant(page, "what did honvéd say", budget)
        assertTrue(estimateTokens(cut) <= budget)
        assertTrue(cut.contains("nyilatkozatban"))
    }

    @Test
    fun punctuationDoesNotHideAMatch() {
        val filler = (1..40).joinToString("\n") { "Paragraph $it: " + english.take(200) }
        val page = "Title\nIntro\n$filler\n(Cancelo) was sent off."
        assertTrue(relevant(page, "where is cancelo?", 200).contains("sent off"))
    }

    @Test
    fun shortPageIsLeftAlone() {
        assertEquals("hello\nworld", relevant("hello\nworld", "anything", 1_000))
    }

    @Test
    fun recognizesTheEngineErrors() {
        assertTrue(isTooLong(RuntimeException("Input token ids are too long. Exceeding the maximum number of tokens allowed: 4379 >= 4096")))
        assertTrue(isTimeout(RuntimeException("timeout")))
        assertFalse(isTimeout(RuntimeException("boom")))
        assertFalse(isTooLong(RuntimeException("boom")))
    }
}
