package sleepy.haven.browser.ai

/**
 * A rough token count. Accented text (Hungarian, German, Czech...) costs far more tokens per
 * character than English, which is why counting words let a long Hungarian page overflow.
 */
fun estimateTokens(text: String): Int {
    if (text.isEmpty()) return 0
    val accented = text.count { it.code > 127 }
    val charsPerToken = if (accented * 100 / text.length >= 3) 2.2 else 3.6
    return (text.length / charsPerToken).toInt() + 1
}

/** Tokens the page may use once the instructions, the question and room for the answer are taken out. */
fun pageBudget(window: Int, answerRoom: Int, vararg fixed: String): Int =
    (window - answerRoom - fixed.sumOf { estimateTokens(it) } - 24).coerceAtLeast(200)

private fun messages(e: Throwable) = generateSequence(e) { it.cause }.map { it.message.orEmpty().lowercase() }

/** The engine refused the prompt for being longer than its window. */
fun isTooLong(e: Throwable) = messages(e).any {
    "too long" in it || "exceeding the maximum number of tokens" in it || "input_too_long" in it
}

fun isTimeout(e: Throwable) = messages(e).any { it == "timeout" || "timed out" in it || "timeout" in it }

/**
 * Skims the page as sections, then keeps the ones that answer the question whole, so they are
 * read with their surroundings. The title lines always stay, and page order is kept. Words are
 * matched by their first five letters, so "Honvédnak" finds "Honvéd".
 */
fun relevant(page: String, question: String, maxTokens: Int): String {
    if (estimateTokens(page) <= maxTokens) return page
    fun words(text: String) = text.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.isNotEmpty() }
    fun stem(word: String) = word.take(5)
    val asked = words(question.lowercase()).filter { it.length > 3 }.map(::stem).toSet()
    val lines = page.split("\n")
    val sizes = lines.map { estimateTokens(it) + 1 }
    val matches = lines.map { line -> words(line.lowercase()).map(::stem).filter { it in asked } }

    // A section starts at a heading, or once the one before it has grown long enough.
    val sections = mutableListOf<MutableList<Int>>()
    var length = 0
    for (i in 2 until lines.size) {
        if (sections.isEmpty() || lines[i].startsWith("#") || length + sizes[i] > SECTION_TOKENS) {
            sections.add(mutableListOf())
            length = 0
        }
        sections.last().add(i)
        length += sizes[i]
    }

    var left = maxTokens
    val kept = sortedSetOf<Int>()
    fun keep(wanted: List<Int>): Boolean {
        val new = wanted.filter { it !in kept }
        val size = new.sumOf { sizes[it] }
        if (size > left) return false
        left -= size
        kept.addAll(new)
        return true
    }
    for (i in 0 until minOf(2, lines.size)) keep(listOf(i))
    // Different words found count for more than one word found often.
    fun score(section: List<Int>) = section.flatMap { matches[it] }.let { it.toSet().size * 100 + it.size }
    val ranked = sections.indices.sortedByDescending { score(sections[it]) }
    for (n in ranked) {
        if (!keep(sections[n])) {
            // Too big to take whole: its matching lines first, then what fits around them.
            sections[n].sortedByDescending { matches[it].size }.forEach { keep(listOf(it)) }
        }
        // An answer often runs on past the section that names it.
        if (n == ranked.first() && score(sections[n]) > 0) sections.getOrNull(n + 1)?.let { keep(it) }
    }
    // One enormous paragraph and nothing else: cut it rather than send nothing.
    if (kept.isEmpty()) return page.take((maxTokens * 2.4).toInt())
    return kept.joinToString("\n") { lines[it] }
}

private const val SECTION_TOKENS = 250

/** True when most of what is on screen is not paragraphs: scoreboards, lineups, dashboards. */
fun isAppLike(prose: String, screen: String) = prose.length < screen.length / 3

/** Screen text comes one cell per line. Neighbours are joined so a name stays with its number. */
fun screenText(screen: String): String =
    screen.lines().map { it.trim() }.filter { it.isNotEmpty() }.chunked(8).joinToString("\n") { it.joinToString(" | ") }

/** The answer without Qwen's thinking block, which is empty but still there with /no_think. */
fun visibleAnswer(raw: String): String {
    val start = raw.trimStart()
    return when {
        "<think>".startsWith(start) -> ""
        start.startsWith("<think>") -> start.substringAfter("</think>", "").trimStart()
        else -> raw
    }
}

/** Only a question that points back ("did he score") needs the one before it; otherwise it gets echoed. */
fun isFollowUp(question: String) =
    Regex("\\b(he|she|they|him|her|them|his|their|it|that|those)\\b", RegexOption.IGNORE_CASE).containsMatchIn(question)
