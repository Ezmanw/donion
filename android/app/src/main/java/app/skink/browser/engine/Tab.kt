package app.skink.browser.engine

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import org.mozilla.geckoview.GeckoSession
import java.util.UUID

@Stable
class TabGroup(val id: String = UUID.randomUUID().toString(), name: String) {
    var name by mutableStateOf(name)
}

/** UI-observable state for one tab. The GeckoSession is created lazily (restored tabs cost nothing until opened). */
@Stable
class Tab(
    val id: String = UUID.randomUUID().toString(),
    val isPrivate: Boolean = false,
    groupId: String? = null,
    url: String = "",
    title: String = "",
    val openerId: String? = null,
) {
    var url by mutableStateOf(url)
    var title by mutableStateOf(title)
    var groupId by mutableStateOf(groupId)
    var progress by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var secure by mutableStateOf(false)
    var desktopSite by mutableStateOf(false)

    /** True = show the start page instead of the web content (new tab / Home). */
    var showStart by mutableStateOf(url.isEmpty())
    var thumbnail by mutableStateOf<ImageBitmap?>(null)
    var session by mutableStateOf<GeckoSession?>(null)
}
