package sleepy.haven.browser.ai

import kotlin.math.ln

/** The part of the page a bullet point was most likely written from. */
data class SourceSpan(val text: String, val score: Double)

private val WORD = Regex("[\\p{L}\\p{N}]+")
private val SENTENCE_BREAK = Regex("(?<=[.!?\u2026])\\s+(?=[\\p{Lu}\\p{N}\u201e\"\u201c(])")

/** A bullet as plain words: no **bold**, `code`, link syntax or stray markers. */
fun plainText(markdown: String): String = markdown
    .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    .replace(Regex("[*_`]+"), "")
    .trim()

/**
 * Words are compared by their first five letters, so Hungarian endings do not matter
 * ("Honvédnak" is "Honvéd"). Numbers must match whole.
 */
private fun stems(text: String): List<String> = WORD.findAll(text.lowercase())
    .map { it.value }
    .filter { it.length >= 3 || it.all(Char::isDigit) }
    .map { if (it.all(Char::isDigit)) it else it.take(5) }
    .distinct()
    .toList()

private fun sentencesOf(block: String): List<String> =
    block.split(SENTENCE_BREAK).map { it.trim() }.filter { it.isNotEmpty() }

private class Piece(val block: Int, val text: String, val stems: Set<String>)

/**
 * The sentence (or two neighbouring sentences) of [blocks] that shares the most of the bullet's
 * words, weighing rare words, such as names and numbers, above common ones. Null when the
 * bullet does not look like it came from this page, so nothing is scrolled to by guesswork.
 */
fun findSource(bullet: String, blocks: List<String>, minCoverage: Double = 0.34): SourceSpan? {
    val pieces = blocks.flatMapIndexed { index, block ->
        sentencesOf(block).map { Piece(index, it, stems(it).toSet()) }
    }
    if (pieces.isEmpty()) return null

    val frequency = HashMap<String, Int>()
    for (piece in pieces) for (word in piece.stems) frequency.merge(word, 1, Int::plus)

    val asked = stems(bullet)
    // Words that appear nowhere on the page are the model's own wording and say nothing about where.
    val present = asked.filter { (frequency[it] ?: 0) > 0 }
    if (present.size < 2 || present.size < asked.size * 0.4) return null

    fun weight(word: String) = ln(1.0 + pieces.size.toDouble() / (1 + (frequency[word] ?: 0)))
    val total = present.sumOf(::weight)
    fun coverage(found: Set<String>) = present.filter { it in found }.sumOf(::weight) / total

    var best: SourceSpan? = null
    for ((i, piece) in pieces.withIndex()) {
        var score = coverage(piece.stems)
        var text = piece.text
        val next = pieces.getOrNull(i + 1)
        if (next != null && next.block == piece.block) {
            // A bullet that sums up two sentences, but only when the second clearly adds to it.
            val both = coverage(piece.stems + next.stems)
            if (both >= score * 1.25) {
                score = both * 0.95
                text = piece.text + " " + next.text
            }
        }
        val current = best
        // On a tie the tighter passage wins.
        if (current == null || score > current.score + 1e-9 ||
            (kotlin.math.abs(score - current.score) <= 1e-9 && text.length < current.text.length)
        ) {
            best = SourceSpan(text, score)
        }
    }
    return best?.takeIf { it.score >= minCoverage }
}
