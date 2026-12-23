package sleepy.haven.browser.ui.browser

import sleepy.haven.browser.data.BrowserVisit
import sleepy.haven.browser.data.SearchSuggestions
import sleepy.haven.browser.ui.screens.typedUrl

/**
 * The rows for typed text, the same in the address bar and on the new-tab page:
 * a full address first, then visited pages mixed with the engine's phrases.
 */
internal fun typedSuggestionRows(
    raw: String,
    history: List<BrowserVisit>,
    phrases: List<String>,
): List<AddressSuggestion> {
    // An address typed out in full can be opened at once, and shows its own icon.
    val address = typedUrl(raw)
    val first = if (address != null) {
        listOf(AddressSuggestion(text = raw.removePrefix("https://").removePrefix("http://"), address = address))
    } else {
        emptyList()
    }
    val matches = history.take(3)
    // A phrase that repeats a page's name or address would be the same row twice.
    val named = HashSet<String>()
    matches.forEach {
        named += it.title.lowercase()
        named += it.displayAddress.lowercase()
    }
    val pages = matches.filter { it.url.trimEnd('/') != address?.trimEnd('/') }.map { AddressSuggestion.page(it) }
    val unseen = phrases.filter { named.add(it.lowercase()) }
    val room = SearchSuggestions.LIMIT - first.size
    val mixed = ArrayList<AddressSuggestion>()
    val nextPage = pages.iterator()
    val nextPhrase = unseen.iterator()
    while ((nextPage.hasNext() || nextPhrase.hasNext()) && mixed.size < room) {
        if (nextPage.hasNext()) mixed += nextPage.next()
        if (nextPhrase.hasNext() && mixed.size < room) mixed += AddressSuggestion(nextPhrase.next())
    }
    return first + mixed
}
