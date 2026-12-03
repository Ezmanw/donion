package app.skink.browser.data

data class Bookmark(
    val title: String,
    val url: String,
    val folder: String = "",
    val addedUnix: Long? = null,
)

data class HistoryItem(val title: String, val url: String, val time: Long)

data class ImportCookie(
    val host: String,
    val name: String,
    val value: String,
    val path: String,
    val expiresUnix: Long?,
    val secure: Boolean,
    val httpOnly: Boolean,
    val sameSite: String,
)

data class ImportBundle(
    val source: String,
    val cookies: List<ImportCookie>,
    val bookmarks: List<Bookmark>,
)

sealed interface ImportUiState {
    data object Idle : ImportUiState
    data object Reading : ImportUiState
    data class Importing(val done: Int, val total: Int) : ImportUiState
    data class Done(val cookiesOk: Int, val cookiesFailed: Int, val bookmarks: Int) : ImportUiState
    data class Error(val message: String) : ImportUiState
}
