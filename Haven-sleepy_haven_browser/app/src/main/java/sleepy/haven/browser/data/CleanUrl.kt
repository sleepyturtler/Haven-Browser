package sleepy.haven.browser.data

/**
 * Super copy: a web address without tracking parameters. Only known trackers are
 * removed, so search terms, timestamps and page numbers stay. Works on the text,
 * leaving everything else exactly as it was.
 */
fun cleanUrl(url: String): String {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return url
    val hash = url.indexOf('#').let { if (it < 0) url.length else it }
    val fragment = url.substring(hash).takeUnless { it.startsWith("#:~:") }.orEmpty()
    val beforeHash = url.substring(0, hash)
    var path = beforeHash.substringBefore('?')
    val query = beforeHash.substringAfter('?', "")
    val host = path.substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':')
        .lowercase().removePrefix("www.")
    fun on(vararg sites: String) = sites.any { host == it || host.endsWith(".$it") }
    val amazon = host.startsWith("amazon.") || ".amazon." in host
    if (amazon) path = path.replace(Regex("/ref=[^/]*"), "")

    val siteOnly: Set<String> = when {
        on("youtube.com", "youtu.be") -> setOf("si", "feature", "pp")
        on("spotify.com") -> setOf("si")
        on("instagram.com") -> setOf("igsh", "img_index")
        on("twitter.com", "x.com") -> setOf("s", "t", "ref_src", "ref_url")
        on("tiktok.com") -> setOf("_t", "_r", "is_from_webapp", "sender_device")
        on("reddit.com") -> setOf("share_id", "rdt")
        amazon -> setOf(
            "ref", "ref_", "pf_rd_p", "pf_rd_r", "pd_rd_r", "pd_rd_w", "pd_rd_wg", "pd_rd_i",
            "content-id", "crid", "sprefix", "dib", "dib_tag", "qid", "sr",
        )
        else -> emptySet()
    }
    val kept = query.split('&').filter { part ->
        val name = part.substringBefore('=').lowercase()
        part.isNotEmpty() && !name.startsWith("utm_") && name !in TRACKERS && name !in siteOnly &&
            !(name == "source" && isAdSource(part.substringAfter('=', "")))
    }
    return path + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&")) + fragment
}

/** `source` is also a real parameter, so it goes only when every word of its value is advertising. */
private fun isAdSource(value: String): Boolean {
    val lower = value.lowercase()
    return lower in AD_SOURCES || lower.split('-', '_', '.', '+').all { it in AD_SOURCES }
}

private val AD_SOURCES = setOf(
    "facebook", "fb", "instagram", "ig", "twitter", "tiktok", "reddit", "linkedin", "youtube", "google", "bing",
    "ad", "ads", "cpc", "ppc", "paid", "banner", "social", "affiliate", "campaign", "newsletter", "email",
    "share", "copy_link",
)

private val TRACKERS = setOf(
    "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid",
    "igshid", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "mkt_tok", "oly_anon_id", "oly_enc_id",
    "vero_id", "wickedid", "rb_clickid", "s_cid", "_openstat", "srsltid",
)
