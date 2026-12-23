package sleepy.haven.browser.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.theme.LocalZenColors

private val ITEM = Regex("^\\s*([-*+\u2022]|\\d+[.)])\\s+(.*)$")

/** A run of ordinary text, or one list item with the marker it was written with. */
private class Part(val text: String, val marker: String? = null)

private fun parts(text: String): List<Part> {
    val result = mutableListOf<Part>()
    val plain = StringBuilder()
    var fenced = false
    fun flush() {
        if (plain.isNotBlank()) result += Part(plain.toString().trimEnd('\n'))
        plain.clear()
    }
    for (line in text.split("\n")) {
        if (line.trimStart().startsWith("```")) fenced = !fenced
        val item = if (fenced) null else ITEM.matchEntire(line.trimEnd())
        if (item == null) {
            plain.append(line).append('\n')
        } else {
            flush()
            val marker = item.groupValues[1].let { if (it[0].isDigit()) it else "\u2022" }
            result += Part(item.groupValues[2], marker)
        }
    }
    flush()
    return result
}

private const val FADE_NANOS = 300_000_000L
private const val STEP_NANOS = 40_000_000L
private const val MAX_LAG_NANOS = 500_000_000L

/**
 * When each word of an answer appeared. A word fades in from that moment. Words that arrive
 * together are spaced a few milliseconds apart, so the fade sweeps from left to right.
 */
private class Reveal {
    private val born = ArrayList<Long>()

    /** Words up to [total] exist; the new ones start fading now, or show at once when not [animate]. */
    fun grow(total: Int, animate: Boolean) {
        if (born.size >= total) return
        val now = System.nanoTime()
        var at = if (animate) minOf(maxOf(now, (born.lastOrNull() ?: 0L) + STEP_NANOS), now + MAX_LAG_NANOS) else 0L
        while (born.size < total) {
            born.add(at)
            if (animate) at += STEP_NANOS
        }
    }

    fun alpha(index: Int, now: Long): Float {
        val at = born.getOrNull(index) ?: return 1f
        if (at == 0L) return 1f
        val t = ((now - at).toFloat() / FADE_NANOS).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun fading(now: Long) = born.isNotEmpty() && born.last() + FADE_NANOS > now
}

private fun wordRanges(text: CharSequence): List<IntRange> {
    val out = ArrayList<IntRange>()
    var i = 0
    while (i < text.length) {
        while (i < text.length && text[i].isWhitespace()) i++
        val start = i
        while (i < text.length && !text[i].isWhitespace()) i++
        if (i > start) out += start until i
    }
    return out
}

/** [base] with the words that are still fading made see-through. [first] is the index of its first word. */
private fun faded(base: AnnotatedString, words: List<IntRange>, first: Int, reveal: Reveal, now: Long, ink: Color) =
    buildAnnotatedString {
        append(base)
        words.forEachIndexed { k, range ->
            val alpha = reveal.alpha(first + k, now)
            if (alpha < 1f) addStyle(SpanStyle(color = ink.copy(alpha = alpha)), range.first, range.last + 1)
        }
    }

/**
 * An answer with its formatting. Each list item can be tapped: [onItem] gets its words, so the
 * page can be scrolled to the text the item was written from. A small arrow says so.
 * While [streaming], each new word fades in. Words shown any other time appear at once.
 */
@Composable
fun AnswerText(text: String, enabled: Boolean, streaming: Boolean = false, onItem: (String) -> Unit) {
    val zen = LocalZenColors.current
    val parts = remember(text) { parts(text) }
    val rendered = remember(parts, zen.lift) { parts.map { markdown(it.text, zen.lift) } }
    val words = remember(rendered) { rendered.map { wordRanges(it.text) } }
    val reveal = remember { Reveal() }
    reveal.grow(words.sumOf { it.size }, streaming)
    // Ticks once per frame while a word is still fading, and stops when they all are done.
    var now by remember { mutableLongStateOf(0L) }
    val total = words.sumOf { it.size }
    LaunchedEffect(total) {
        while (reveal.fading(System.nanoTime())) {
            withFrameNanos { }
            now = System.nanoTime()
        }
        now = System.nanoTime()
    }
    val frame = now
    var first = 0
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        parts.forEachIndexed { index, part ->
            val styled = if (reveal.fading(frame)) faded(rendered[index], words[index], first, reveal, frame, zen.ink) else rendered[index]
            first += words[index].size
            if (part.marker == null) {
                Text(styled, color = zen.ink, lineHeight = 23.sp)
            } else {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = enabled) { onItem(plainText(part.text)) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(part.marker + "  ", color = zen.ink, lineHeight = 23.sp)
                    Text(styled, Modifier.weight(1f), color = zen.ink, lineHeight = 23.sp)
                    Icon(
                        Icons.Rounded.ArrowOutward,
                        contentDescription = stringResource(R.string.ai_show_on_page),
                        modifier = Modifier.padding(start = 8.dp).size(24.dp)
                            .clip(CircleShape).background(zen.lift).padding(4.dp),
                        tint = zen.ink60,
                    )
                }
            }
        }
    }
}
