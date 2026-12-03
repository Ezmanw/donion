package app.skink.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.skink.browser.BrowserViewModel
import app.skink.browser.Screen
import app.skink.browser.data.UrlUtils

@Composable
fun LibraryScreen(vm: BrowserViewModel) {
    val cs = MaterialTheme.colorScheme
    var showHistory by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SkinkIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { vm.screen = Screen.Browser })
            Spacer(Modifier.width(4.dp))
            ModeChip("Bookmarks", !showHistory) { showHistory = false }
            Spacer(Modifier.width(8.dp))
            ModeChip("History", showHistory) { showHistory = true }
            Spacer(Modifier.weight(1f))
            if (showHistory) SkinkIconButton(Icons.Rounded.DeleteSweep, "Clear history", { vm.library.clearHistory() })
        }
        val rows = if (showHistory) vm.library.history.map { Triple(it.title, it.url, { vm.library.removeHistory(it) }) }
        else vm.library.bookmarks.map { Triple(it.title, it.url, { vm.library.removeBookmark(it) }) }
        if (rows.isEmpty()) {
            Text(if (showHistory) "No history yet" else "No bookmarks yet — add one from the menu, or import them in Settings.",
                Modifier.padding(32.dp), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
        LazyColumn(
            Modifier.navigationBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(rows, key = { it.second + it.first }) { (title, url, remove) ->
                Row(
                    Modifier.fillMaxWidth().animateItem()
                        .springClickable(RoundedCornerShape(20.dp), cs.surfaceContainer, pressedScale = 0.98f, onClick = { vm.navigate(url) })
                        .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteAvatar(UrlUtils.host(url), 36.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title.ifBlank { url }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
                        Text(UrlUtils.host(url), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    SkinkIconButton(Icons.Rounded.Close, "Remove", remove, size = 40.dp, tint = cs.onSurfaceVariant)
                }
            }
        }
    }
}
