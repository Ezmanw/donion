package app.skink.browser.data

import java.net.URLEncoder

enum class SearchEngine(val label: String, private val template: String) {
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s"),
    BING("Bing", "https://www.bing.com/search?q=%s"),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?q=%s");

    fun searchUrl(query: String): String =
        template.replace("%s", URLEncoder.encode(query, "UTF-8"))
}

object UrlUtils {
    private val schemeRe = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val allowedSchemes = setOf("http", "https", "about", "file", "view-source", "ftp")
    private val hostLikeRe = Regex(
        "^(localhost|(\\d{1,3}\\.){3}\\d{1,3}|\\[[0-9a-fA-F:]+]|([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,})(:\\d{1,5})?([/?#].*)?$"
    )
    private val hostRe = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://(?:[^/?#@]*@)?([^/?#:]+)")

    /** The URL for [input] if it is one (or a bare host name), otherwise null (meaning: search for it). */
    fun directUrl(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        if (schemeRe.containsMatchIn(text) && !text.contains(' ')) {
            val scheme = text.substringBefore(':').lowercase()
            if (scheme in allowedSchemes) return text
            // "localhost:3000" parses as scheme "localhost": fall through and treat it as a host.
            if (!hostLikeRe.matches(text)) return null
        }
        if (!text.contains(' ') && hostLikeRe.matches(text)) {
            val local = text.startsWith("localhost") || Regex("^(\\d{1,3}\\.){3}\\d{1,3}").containsMatchIn(text)
            return (if (local) "http://" else "https://") + text
        }
        return null
    }

    fun isUrl(input: String) = directUrl(input) != null

    /** Turn whatever was typed into a loadable URL: a real URL, a host name, or a search. */
    fun resolve(input: String, engine: SearchEngine): String {
        val text = input.trim()
        if (text.isEmpty()) return ""
        return directUrl(text) ?: engine.searchUrl(text)
    }

    /** "https://www.example.com/a?b" -> "example.com" */
    fun host(url: String): String {
        val h = hostRe.find(url)?.groupValues?.get(1) ?: return url.removePrefix("about:")
        return h.removePrefix("www.")
    }

    fun isSecure(url: String) = url.startsWith("https://", ignoreCase = true)
}
