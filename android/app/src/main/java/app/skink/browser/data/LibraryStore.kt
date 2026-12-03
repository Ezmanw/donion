package app.skink.browser.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Bookmarks + history, persisted as one small JSON file in app-private storage. */
class LibraryStore(context: Context) {
    private val file = File(context.filesDir, "library.json")
    private val io = Executors.newSingleThreadExecutor()

    val bookmarks = mutableStateListOf<Bookmark>()
    val history = mutableStateListOf<HistoryItem>()

    fun load() {
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText())
            root.optJSONArray("bookmarks")?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let {
                    bookmarks += Bookmark(it.getString("title"), it.getString("url"), it.optString("folder"),
                        if (it.has("added")) it.getLong("added") else null)
                }
            }
            root.optJSONArray("history")?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let {
                    history += HistoryItem(it.optString("title"), it.getString("url"), it.getLong("time"))
                }
            }
        } catch (_: Exception) { /* corrupt file: start clean */ }
    }

    private fun save() {
        val snapshot = JSONObject()
            .put("bookmarks", JSONArray().also { arr ->
                bookmarks.forEach { b ->
                    arr.put(JSONObject().put("title", b.title).put("url", b.url).put("folder", b.folder)
                        .also { o -> b.addedUnix?.let { o.put("added", it) } })
                }
            })
            .put("history", JSONArray().also { arr ->
                history.forEach { h -> arr.put(JSONObject().put("title", h.title).put("url", h.url).put("time", h.time)) }
            })
            .toString()
        io.execute { runCatching { file.writeText(snapshot) } }
    }

    fun isBookmarked(url: String) = bookmarks.any { it.url == url }

    fun toggleBookmark(title: String, url: String): Boolean {
        val i = bookmarks.indexOfFirst { it.url == url }
        val added = i < 0
        if (added) bookmarks.add(0, Bookmark(title.ifEmpty { url }, url, "", System.currentTimeMillis() / 1000))
        else bookmarks.removeAt(i)
        save()
        return added
    }

    fun removeBookmark(b: Bookmark) { bookmarks.remove(b); save() }

    fun importBookmarks(list: List<Bookmark>): Int {
        val known = bookmarks.mapTo(HashSet()) { it.url }
        var n = 0
        for (b in list) if (known.add(b.url)) { bookmarks += b; n++ }
        if (n > 0) save()
        return n
    }

    fun recordVisit(url: String, title: String) {
        if (url.startsWith("about:") || url.isEmpty()) return
        val now = System.currentTimeMillis()
        if (history.isNotEmpty() && history[0].url == url) history[0] = HistoryItem(title.ifEmpty { history[0].title }, url, now)
        else history.add(0, HistoryItem(title, url, now))
        while (history.size > 500) history.removeAt(history.lastIndex)
        save()
    }

    fun updateLastTitle(url: String, title: String) {
        val i = history.indexOfFirst { it.url == url }
        if (i in 0..2 && title.isNotEmpty()) { history[i] = history[i].copy(title = title); save() }
    }

    fun removeHistory(h: HistoryItem) { history.remove(h); save() }
    fun clearHistory() { history.clear(); save() }

    /** Address-bar suggestions: bookmarks first, then history, de-duplicated by URL. */
    fun suggest(query: String, limit: Int = 8): List<Pair<String, String>> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, String>>()
        fun consider(title: String, url: String) {
            if (out.size < limit && (title.lowercase().contains(q) || url.lowercase().contains(q)) && seen.add(url)) {
                out += title.ifEmpty { url } to url
            }
        }
        bookmarks.forEach { consider(it.title, it.url) }
        history.forEach { consider(it.title, it.url) }
        return out
    }
}
