package sleepy.haven.browser.ai

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * The small part of Markdown a chat answer uses: headings, **bold**, *italic*, `code`, fenced
 * code, bullets, numbered lists, quotes and links. Safe on half-written text, because a marker
 * with no partner yet stays as typed until its partner arrives.
 */
fun markdown(text: String, codeBackground: Color): AnnotatedString = buildAnnotatedString {
    var fenced = false
    val lines = text.split("\n")
    lines.forEachIndexed { index, raw ->
        val line = raw.trimEnd()
        when {
            line.trimStart().startsWith("```") -> fenced = !fenced
            fenced -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) { append(line) }
            else -> renderLine(line, codeBackground)
        }
        val skipped = line.trimStart().startsWith("```")
        if (index < lines.lastIndex && !skipped) append("\n")
    }
}

private val BULLET = Regex("^(\\s*)[-*+•]\\s+(.*)$")
private val HEADING = Regex("^#{1,6}\\s+(.*)$")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

private fun AnnotatedString.Builder.renderLine(line: String, codeBackground: Color) {
    val heading = HEADING.matchEntire(line)
    val bullet = BULLET.matchEntire(line)
    when {
        RULE.matches(line) -> Unit
        heading != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { spans(heading.groupValues[1], codeBackground) }
        bullet != null -> {
            append(bullet.groupValues[1].replace("\t", "    "))
            append("•  ")
            spans(bullet.groupValues[2], codeBackground)
        }
        line.startsWith(">") -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
            spans(line.removePrefix(">").trimStart(), codeBackground)
        }
        else -> spans(line, codeBackground)
    }
}

private fun AnnotatedString.Builder.spans(text: String, codeBackground: Color) {
    var i = 0
    while (i < text.length) {
        val rest = text.substring(i)
        when {
            rest.startsWith("**") || rest.startsWith("__") -> {
                val marker = rest.substring(0, 2)
                val end = text.indexOf(marker, i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { spans(text.substring(i + 2, end), codeBackground) }
                    i = end + 2
                } else {
                    append(rest.take(2)); i += 2
                }
            }
            rest.startsWith("`") -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('`'); i++
                }
            }
            (rest.startsWith("*") || rest.startsWith("_")) && isOpening(text, i) -> {
                val marker = text[i]
                val end = closing(text, i + 1, marker)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { spans(text.substring(i + 1, end), codeBackground) }
                    i = end + 1
                } else {
                    append(marker); i++
                }
            }
            rest.startsWith("[") -> {
                val close = text.indexOf("](", i)
                val end = if (close > i) text.indexOf(')', close) else -1
                if (close > i + 1 && end > close) {
                    spans(text.substring(i + 1, close), codeBackground)
                    i = end + 1
                } else {
                    append('['); i++
                }
            }
            else -> {
                append(text[i]); i++
            }
        }
    }
}

/** A lone * or _ opens italics only when a word follows it, so "5 * 3" and snake_case survive. */
private fun isOpening(text: String, i: Int): Boolean {
    val next = text.getOrNull(i + 1) ?: return false
    if (next.isWhitespace() || next == text[i]) return false
    if (text[i] == '_' && i > 0 && text[i - 1].isLetterOrDigit()) return false
    return true
}

private fun closing(text: String, from: Int, marker: Char): Int {
    var j = from
    while (j < text.length) {
        if (text[j] == marker && j > from && !text[j - 1].isWhitespace() &&
            (marker != '_' || text.getOrNull(j + 1)?.isLetterOrDigit() != true)
        ) return j
        j++
    }
    return -1
}
