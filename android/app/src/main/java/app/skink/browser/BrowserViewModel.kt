package app.skink.browser

import android.app.Application
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.util.Log
import android.webkit.URLUtil
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.skink.browser.data.ImportParser
import app.skink.browser.data.ImportUiState
import app.skink.browser.data.LibraryStore
import app.skink.browser.data.SearchEngine
import app.skink.browser.data.UrlUtils
import app.skink.browser.engine.Tab
import app.skink.browser.engine.TabGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse
import java.lang.ref.WeakReference

enum class Screen { Browser, Tabs, Address, Settings, Library }

/** A JS alert/confirm/prompt/<select> raised by a page, rendered as a Compose dialog. */
sealed interface PagePrompt {
    val title: String

    data class Message(
        override val title: String, val message: String, val showCancel: Boolean,
        val onOk: () -> Unit, val onCancel: () -> Unit,
    ) : PagePrompt

    data class Text(
        override val title: String, val message: String, val initial: String,
        val onOk: (String) -> Unit, val onCancel: () -> Unit,
    ) : PagePrompt

    data class Choice(
        override val title: String, val multiple: Boolean, val labels: List<String>, val ids: List<String>,
        val enabled: List<Boolean>, val selected: List<Boolean>,
        val onConfirm: (List<String>) -> Unit, val onCancel: () -> Unit,
    ) : PagePrompt
}

data class ContextMenuState(val linkUri: String?, val srcUri: String?, val opener: Tab)

class BrowserViewModel(app: Application) : AndroidViewModel(app) {
    private val skink = app as SkinkApp
    val engine get() = skink.engine
    val library = LibraryStore(app).also { it.load() }
    private val prefs = app.getSharedPreferences("skink", Context.MODE_PRIVATE)

    val tabs = mutableStateListOf<Tab>()
    val groups = mutableStateListOf<TabGroup>()
    var selectedId by mutableStateOf<String?>(null)

    /** Which side of the tab switcher is showing (normal / private). */
    var privateMode by mutableStateOf(false)
    var screen by mutableStateOf(Screen.Browser)
    var menuOpen by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var pagePrompt by mutableStateOf<PagePrompt?>(null)
    var contextMenu by mutableStateOf<ContextMenuState?>(null)
    var importState by mutableStateOf<ImportUiState>(ImportUiState.Idle)

    var searchEngine by mutableStateOf(
        runCatching { SearchEngine.valueOf(prefs.getString("engine", "GOOGLE")!!) }.getOrDefault(SearchEngine.GOOGLE)
    )
        private set
    var dynamicColor by mutableStateOf(prefs.getBoolean("dynamic", false))
        private set

    /** The GeckoView currently on screen (used for tab thumbnails). */
    var geckoView: WeakReference<GeckoView>? = null

    val current: Tab? get() = tabs.firstOrNull { it.id == selectedId }

    init {
        engine.installMessaging()
        restore()
        if (tabs.none { !it.isPrivate }) newTab(select = true)
        else if (selectedId == null || current == null) selectedId = tabs.first { !it.isPrivate }.id
    }

    // ------------------------------------------------------------------ tabs

    fun newTab(url: String? = null, private: Boolean = false, select: Boolean = true, groupId: String? = null, openerId: String? = null): Tab {
        val tab = Tab(isPrivate = private, groupId = groupId, openerId = openerId)
        tabs += tab
        if (select) selectedId = tab.id
        if (!url.isNullOrEmpty()) load(tab, url)
        persist()
        return tab
    }

    fun selectTab(tab: Tab) {
        selectedId = tab.id
        privateMode = tab.isPrivate
        screen = Screen.Browser
        activate(tab)
    }

    private fun dispose(tab: Tab) {
        tab.session?.let { runCatching { it.close() } }
        tab.session = null
    }

    fun closeTab(tab: Tab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        dispose(tab)
        tabs.removeAt(idx)
        pruneGroups()
        if (selectedId == tab.id) {
            val sameKind = tabs.filter { it.isPrivate == tab.isPrivate }
            val next = tabs.firstOrNull { it.id == tab.openerId }
                ?: sameKind.getOrNull(idx.coerceAtMost(sameKind.lastIndex))
                ?: tabs.firstOrNull { !it.isPrivate }
            selectedId = next?.id
            next?.let { activate(it) }
        }
        ensureNormalTab()
        persist()
    }

    fun closeAll(private: Boolean) {
        tabs.filter { it.isPrivate == private }.toList().forEach { dispose(it); tabs.remove(it) }
        pruneGroups()
        if (current == null) selectedId = tabs.firstOrNull { !it.isPrivate }?.id
        ensureNormalTab()
        persist()
    }

    /** There is always at least one normal tab so the browser never shows an empty state. */
    private fun ensureNormalTab() {
        if (tabs.none { !it.isPrivate }) {
            val t = newTab(select = false)
            if (current == null) selectedId = t.id
        }
    }

    // ---------------------------------------------------------------- groups

    fun groupTab(tab: Tab) {
        val g = TabGroup(name = "Group ${groups.size + 1}")
        groups += g
        tab.groupId = g.id
        pruneGroups(); persist()
    }

    fun moveToGroup(tab: Tab, groupId: String?) { tab.groupId = groupId; pruneGroups(); persist() }

    private fun pruneGroups() {
        val used = tabs.mapNotNull { it.groupId }.toSet()
        groups.removeAll { it.id !in used }
    }

    // ------------------------------------------------------------ navigation

    fun openAddress() { screen = Screen.Address }

    /** Called from the address bar, start page tiles, bookmarks... Resolves text -> URL or search. */
    fun navigate(input: String, tab: Tab? = current) {
        val t = tab ?: newTab()
        val url = UrlUtils.resolve(input, searchEngine)
        if (url.isEmpty()) return
        load(t, url)
        screen = Screen.Browser
    }

    private fun load(tab: Tab, url: String) {
        tab.showStart = false
        tab.url = url
        val s = ensureSession(tab)
        s.loadUri(url)
    }

    fun activate(tab: Tab) {
        if (!tab.showStart && tab.session == null && tab.url.isNotEmpty()) load(tab, tab.url)
    }

    fun goBack() {
        val t = current ?: return
        when {
            t.showStart && t.session != null && t.url.isNotEmpty() -> t.showStart = false
            t.canGoBack -> t.session?.goBack()
        }
    }

    fun goForward() { current?.takeIf { it.canGoForward }?.session?.goForward() }
    fun reload() { current?.session?.reload() }
    fun stop() { current?.session?.stop() }
    fun goHome() { current?.showStart = true }

    fun toggleDesktopSite() {
        val t = current ?: return
        t.desktopSite = !t.desktopSite
        t.session?.let { applyDesktop(it, t.desktopSite); it.reload() }
    }

    private fun applyDesktop(s: GeckoSession, desktop: Boolean) {
        s.settings.userAgentMode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        s.settings.viewportMode = if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    }

    val backEnabled: Boolean
        get() = menuOpen || contextMenu != null || screen != Screen.Browser || fullscreen ||
            (current?.let {
                (it.showStart && it.session != null && it.url.isNotEmpty()) ||
                    (!it.showStart && it.canGoBack) || it.openerId != null
            } ?: false)

    fun handleBack() {
        when {
            contextMenu != null -> contextMenu = null
            menuOpen -> menuOpen = false
            screen != Screen.Browser -> screen = Screen.Browser
            fullscreen -> current?.session?.exitFullScreen()
            else -> {
                val t = current ?: return
                when {
                    t.showStart && t.session != null && t.url.isNotEmpty() -> t.showStart = false
                    !t.showStart && t.canGoBack -> t.session?.goBack()
                    t.openerId != null -> closeTab(t)
                }
            }
        }
    }

    /** VIEW intents from other apps. */
    fun openExternal(url: String) {
        val cur = current
        val reuse = cur?.takeIf { it.showStart && it.session == null && !it.isPrivate }
        if (reuse != null) load(reuse, url) else newTab(url, select = true)
        screen = Screen.Browser
    }

    // ------------------------------------------------------------- sessions

    private fun ensureSession(tab: Tab): GeckoSession {
        tab.session?.let { return it }
        val s = newSession(tab)
        s.open(engine.runtime)
        tab.session = s
        return s
    }

    private fun newSession(tab: Tab): GeckoSession {
        val s = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(tab.isPrivate).build())
        if (tab.desktopSite) applyDesktop(s, true)
        s.contentDelegate = contentDelegate(tab)
        s.navigationDelegate = navigationDelegate(tab)
        s.progressDelegate = progressDelegate(tab)
        s.promptDelegate = promptDelegate()
        return s
    }

    private fun contentDelegate(tab: Tab) = object : GeckoSession.ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            tab.title = title.orEmpty()
            if (!tab.isPrivate) library.updateLastTitle(tab.url, tab.title)
            persistSoon()
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            if (tab.id == selectedId) fullscreen = fullScreen
        }

        override fun onCloseRequest(session: GeckoSession) { closeTab(tab) }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) { download(response) }

        override fun onContextMenu(
            session: GeckoSession, screenX: Int, screenY: Int,
            element: GeckoSession.ContentDelegate.ContextElement,
        ) {
            if (element.linkUri != null || element.srcUri != null) {
                contextMenu = ContextMenuState(element.linkUri, element.srcUri, tab)
            }
        }
    }

    private fun navigationDelegate(tab: Tab) = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession, url: String?,
            perms: List<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean,
        ) {
            if (url == null) return
            tab.url = url
            if (!tab.isPrivate) library.recordVisit(url, tab.title)
            persistSoon()
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.canGoBack = canGoBack }
        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.canGoForward = canGoForward }

        // target=_blank / window.open: hand Gecko a fresh, *unopened* session; Gecko opens it itself.
        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            val child = Tab(isPrivate = tab.isPrivate, groupId = tab.groupId, url = uri, openerId = tab.id)
            val s = newSession(child)
            child.session = s
            tabs += child
            selectedId = child.id
            return GeckoResult.fromValue(s)
        }
    }

    private fun progressDelegate(tab: Tab) = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) { tab.loading = true; tab.progress = 5 }
        override fun onPageStop(session: GeckoSession, success: Boolean) { tab.loading = false; tab.progress = 100 }
        override fun onProgressChange(session: GeckoSession, progress: Int) { tab.progress = progress }
        override fun onSecurityChange(session: GeckoSession, securityInfo: GeckoSession.ProgressDelegate.SecurityInformation) {
            tab.secure = securityInfo.isSecure
        }
    }

    private fun promptDelegate() = object : GeckoSession.PromptDelegate {
        private fun show(p: PagePrompt) { pagePrompt = p }

        override fun onAlertPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.AlertPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val done = { pagePrompt = null; r.complete(prompt.dismiss()); Unit }
            show(PagePrompt.Message(prompt.title.orEmpty(), prompt.message.orEmpty(), false, done, done))
            return r
        }

        override fun onButtonPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ButtonPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            show(PagePrompt.Message(
                prompt.title.orEmpty(), prompt.message.orEmpty(), true,
                { pagePrompt = null; r.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE)); Unit },
                { pagePrompt = null; r.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE)); Unit },
            ))
            return r
        }

        override fun onTextPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.TextPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            show(PagePrompt.Text(
                prompt.title.orEmpty(), prompt.message.orEmpty(), prompt.defaultValue.orEmpty(),
                { text -> pagePrompt = null; r.complete(prompt.confirm(text)); Unit },
                { pagePrompt = null; r.complete(prompt.dismiss()); Unit },
            ))
            return r
        }

        override fun onChoicePrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ChoicePrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val choices = prompt.choices.filter { !it.separator }
            val multiple = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE
            show(PagePrompt.Choice(
                prompt.title.orEmpty(), multiple,
                choices.map { it.label.orEmpty() }, choices.map { it.id }, choices.map { !it.disabled }, choices.map { it.selected },
                { ids ->
                    pagePrompt = null
                    r.complete(if (multiple) prompt.confirm(ids.toTypedArray()) else prompt.confirm(ids.firstOrNull().orEmpty()))
                    Unit
                },
                { pagePrompt = null; r.complete(prompt.dismiss()); Unit },
            ))
            return r
        }
    }

    // -------------------------------------------------------------- actions

    fun download(response: WebResponse) {
        val ctx = getApplication<Application>()
        try {
            val name = URLUtil.guessFileName(response.uri, null, response.headers["content-type"])
            val req = DownloadManager.Request(Uri.parse(response.uri))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("Downloading $name")
        } catch (e: Exception) {
            Log.w("Skink", "download failed", e)
            toast("Download failed")
        }
    }

    fun copy(text: String) {
        val ctx = getApplication<Application>()
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Skink", text))
        toast("Copied")
    }

    fun share(text: String) {
        val ctx = getApplication<Application>()
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toast(msg: String) = Toast.makeText(getApplication(), msg, Toast.LENGTH_SHORT).show()

    fun toggleBookmark() {
        val t = current ?: return
        if (t.showStart || t.url.isEmpty()) return
        toast(if (library.toggleBookmark(t.title, t.url)) "Bookmark added" else "Bookmark removed")
    }

    fun chooseSearchEngine(e: SearchEngine) { searchEngine = e; prefs.edit().putString("engine", e.name).apply() }
    fun chooseDynamicColor(on: Boolean) { dynamicColor = on; prefs.edit().putBoolean("dynamic", on).apply() }

    fun clearBrowsingData() {
        engine.clearBrowsingData()
        library.clearHistory()
        toast("Browsing data cleared")
    }

    /** Opens the tab switcher after grabbing a thumbnail of the page that is showing. */
    fun openSwitcher() {
        val tab = current
        val view = geckoView?.get()
        privateMode = tab?.isPrivate == true
        if (tab != null && !tab.showStart && view != null) {
            try {
                view.capturePixels().accept({ bmp ->
                    if (bmp != null) {
                        val w = 480
                        val h = (bmp.height * (w.toFloat() / bmp.width)).toInt().coerceAtLeast(1)
                        tab.thumbnail = Bitmap.createScaledBitmap(bmp, w, h, true).asImageBitmap()
                    }
                }, { /* compositor not ready: keep the old thumbnail */ })
            } catch (_: Exception) { }
        }
        screen = Screen.Tabs
    }

    // ---------------------------------------------------------------- import

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            importState = ImportUiState.Reading
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: error("Could not open the file")
                }
                if (text.trimStart().startsWith("<")) {
                    val n = library.importBookmarks(ImportParser.parseBookmarksHtml(text))
                    importState = ImportUiState.Done(0, 0, n)
                } else {
                    val bundle = ImportParser.parseJson(text)
                    val n = library.importBookmarks(bundle.bookmarks)
                    val r = if (bundle.cookies.isEmpty()) null
                    else engine.setCookies(bundle.cookies) { d, t -> importState = ImportUiState.Importing(d, t) }
                    importState = ImportUiState.Done(r?.ok ?: 0, r?.failed ?: 0, n)
                }
            } catch (e: Exception) {
                importState = ImportUiState.Error(e.message ?: "Import failed")
            }
        }
    }

    // ----------------------------------------------------------- persistence

    private var persistQueued = false
    private fun persistSoon() {
        if (persistQueued) return
        persistQueued = true
        viewModelScope.launch {
            kotlinx.coroutines.delay(1500)
            persistQueued = false
            persist()
        }
    }

    /** Normal (non-private) tabs and groups survive process death; private tabs never touch disk. */
    fun persist() {
        val arr = JSONArray()
        tabs.filter { !it.isPrivate }.forEach {
            arr.put(JSONObject().put("id", it.id).put("url", it.url).put("title", it.title)
                .put("group", it.groupId ?: JSONObject.NULL).put("start", it.showStart))
        }
        val g = JSONArray()
        groups.forEach { g.put(JSONObject().put("id", it.id).put("name", it.name)) }
        prefs.edit()
            .putString("tabs", arr.toString()).putString("groups", g.toString())
            .putString("selected", selectedId?.takeIf { id -> tabs.any { it.id == id && !it.isPrivate } })
            .apply()
    }

    private fun restore() {
        try {
            JSONArray(prefs.getString("groups", "[]")).let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let { groups += TabGroup(it.getString("id"), it.getString("name")) }
            }
            JSONArray(prefs.getString("tabs", "[]")).let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                    val url = o.optString("url")
                    tabs += Tab(
                        id = o.getString("id"), groupId = o.optString("group").takeIf { it.isNotEmpty() && it != "null" },
                        url = url, title = o.optString("title"),
                    ).also { if (url.isNotEmpty()) it.showStart = o.optBoolean("start", false) }
                }
            }
            selectedId = prefs.getString("selected", null)
            current?.let { activate(it) }
        } catch (_: Exception) { tabs.clear(); groups.clear() }
    }

    override fun onCleared() {
        persist()
        super.onCleared()
    }
}
