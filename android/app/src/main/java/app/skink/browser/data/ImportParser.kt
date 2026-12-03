package app.skink.browser.data

import org.json.JSONObject

// Android's optString() returns the text "null" for JSON null, so check isNull first.
private fun JSONObject.str(key: String, default: String = ""): String =
    if (isNull(key)) default else optString(key, default)

/** Parses the files produced by tools/browser_import (skink-import.json) and Netscape bookmark HTML. */
object ImportParser {

    fun parseJson(text: String): ImportBundle {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("That file is not a Skink import file (invalid JSON).")
        }
        val version = root.optInt("version", -1)
        require(version == 1) { "Unsupported import file version: $version" }

        val cookies = buildList {
            val arr = root.optJSONArray("cookies")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val host = o.str("host")
                val name = o.str("name")
                if (host.isEmpty() || name.isEmpty()) continue
                add(
                    ImportCookie(
                        host = host,
                        name = name,
                        value = o.str("value"),
                        path = o.str("path", "/").ifEmpty { "/" },
                        expiresUnix = if (o.isNull("expiresUnix")) null else o.optLong("expiresUnix").takeIf { it > 0 },
                        secure = o.optBoolean("secure"),
                        httpOnly = o.optBoolean("httpOnly"),
                        sameSite = o.str("sameSite", "unspecified"),
                    )
                )
            }
        }
        val bookmarks = buildList {
            val arr = root.optJSONArray("bookmarks")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.str("url")
                if (url.isEmpty()) continue
                add(
                    Bookmark(
                        title = o.str("title").ifEmpty { url },
                        url = url,
                        folder = o.str("folder"),
                        addedUnix = if (o.isNull("addedUnix")) null else o.optLong("addedUnix").takeIf { it > 0 },
                    )
                )
            }
        }
        return ImportBundle(root.str("source", "unknown"), cookies, bookmarks)
    }

    private val tokenRe = Regex(
        "<H3[^>]*>(.*?)</H3>|<A\\s[^>]*?HREF=\"([^\"]*)\"[^>]*>(.*?)</A>|<DL[^>]*>|</DL>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val addDateRe = Regex("ADD_DATE=\"(\\d+)\"", RegexOption.IGNORE_CASE)

    /** Minimal Netscape-bookmarks reader (what Firefox/Chrome/Opera export). Folder path from nested <DL>. */
    fun parseBookmarksHtml(text: String): List<Bookmark> {
        val out = mutableListOf<Bookmark>()
        val stack = ArrayDeque<String>()
        var pendingFolder: String? = null
        for (m in tokenRe.findAll(text)) {
            val tag = m.value
            when {
                tag.startsWith("<H3", true) -> pendingFolder = unescape(m.groupValues[1])
                tag.startsWith("<DL", true) -> { stack.addLast(pendingFolder ?: ""); pendingFolder = null }
                tag.startsWith("</DL", true) -> if (stack.isNotEmpty()) stack.removeLast()
                else -> {
                    val url = unescape(m.groupValues[2])
                    if (url.startsWith("http", true) || url.startsWith("ftp", true)) {
                        out += Bookmark(
                            title = unescape(m.groupValues[3]).ifEmpty { url },
                            url = url,
                            folder = stack.filter { it.isNotEmpty() }.joinToString("/"),
                            addedUnix = addDateRe.find(tag)?.groupValues?.get(1)?.toLongOrNull(),
                        )
                    }
                }
            }
        }
        return out
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace(Regex("<[^>]+>"), "").trim()
}
