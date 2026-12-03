package app.skink.browser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skink.browser.BrowserViewModel
import app.skink.browser.Screen
import app.skink.browser.data.UrlUtils
import app.skink.browser.engine.Tab
import app.skink.browser.engine.TabGroup

private sealed interface GridEntry {
    val key: String
    data class Single(val tab: Tab) : GridEntry { override val key get() = tab.id }
    data class Group(val group: TabGroup, val tabs: List<Tab>) : GridEntry { override val key get() = "g-${group.id}" }
}

@Composable
fun TabSwitcher(vm: BrowserViewModel) {
    val cs = MaterialTheme.colorScheme
    var openGroup by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    val ofKind = vm.tabs.filter { it.isPrivate == vm.privateMode }
    val filtered = if (query.isBlank()) ofKind else ofKind.filter {
        it.title.contains(query, true) || it.url.contains(query, true)
    }
    val entries: List<GridEntry> = when {
        openGroup != null -> filtered.filter { it.groupId == openGroup }.map { GridEntry.Single(it) }
        query.isNotBlank() -> filtered.map { GridEntry.Single(it) }
        else -> buildList {
            val seen = HashSet<String>()
            for (t in filtered) {
                val g = t.groupId
                val grp = g?.let { id -> vm.groups.firstOrNull { it.id == id } }
                if (grp == null) add(GridEntry.Single(t))
                else if (seen.add(grp.id)) add(GridEntry.Group(grp, filtered.filter { it.groupId == grp.id }))
            }
        }
    }
    LaunchedEffect(entries.isEmpty(), openGroup) { if (openGroup != null && entries.isEmpty()) openGroup = null }

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(cs.primaryContainer, cs.background, cs.background)))
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Header(
                vm = vm, openGroup = vm.groups.firstOrNull { it.id == openGroup },
                searching = searching, query = query,
                onQuery = { query = it },
                onToggleSearch = { searching = !searching; if (!searching) query = "" },
                onCloseGroup = { openGroup = null },
            )
            if (entries.isEmpty()) {
                EmptyState(vm.privateMode, query.isNotBlank())
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 132.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(entries, key = { it.key }) { entry ->
                        Box(Modifier.animateItem()) {
                            when (entry) {
                                is GridEntry.Single -> TabCard(vm, entry.tab, selected = entry.tab.id == vm.selectedId)
                                is GridEntry.Group -> GroupCard(entry) { openGroup = entry.group.id }
                            }
                        }
                    }
                }
            }
        }
        BottomPill(vm, Modifier.align(Alignment.BottomCenter), onNewTab = {
            vm.newTab(private = vm.privateMode, groupId = openGroup)
            vm.screen = Screen.Browser
        })
    }
}

// ------------------------------------------------------------------ header

@Composable
private fun Header(
    vm: BrowserViewModel, openGroup: TabGroup?, searching: Boolean, query: String,
    onQuery: (String) -> Unit, onToggleSearch: () -> Unit, onCloseGroup: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            searching -> {
                Row(
                    Modifier.weight(1f).fillMaxSize().background(cs.surfaceContainerHigh, CircleShape).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Search tabs", color = cs.onSurfaceVariant)
                        BasicTextField(
                            query, onQuery, singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                        )
                    }
                }
            }
            openGroup != null -> {
                SkinkIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onCloseGroup)
                Text(openGroup.name, style = MaterialTheme.typography.titleLarge, color = cs.onSurface, modifier = Modifier.weight(1f).padding(start = 8.dp))
            }
            else -> {
                ModeChip("Tabs", !vm.privateMode) { vm.privateMode = false }
                Spacer(Modifier.width(8.dp))
                ModeChip("Private", vm.privateMode) { vm.privateMode = true }
                Spacer(Modifier.weight(1f))
            }
        }
        if (openGroup == null) {
            Spacer(Modifier.width(8.dp))
            SkinkIconButton(
                if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                if (searching) "Close search" else "Search tabs", onToggleSearch,
                container = cs.primary, tint = cs.onPrimary, size = 56.dp,
            )
        }
    }
}

@Composable
internal fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.height(44.dp).springClickable(
            CircleShape, animatedContainer(selected, cs.primary, Color.Transparent), onClick = onClick,
        ).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.typography.titleMedium,
            color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyState(private: Boolean, searching: Boolean) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (private) Icons.Rounded.VisibilityOff else Icons.Rounded.Search, null, Modifier.size(56.dp), tint = cs.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Text(
            when {
                searching -> "No tabs match"
                private -> "Private tabs don’t save history, and their cookies are cleared when the tab closes."
                else -> "No tabs open"
            },
            style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

// ------------------------------------------------------------------- cards

@Composable
private fun TabCard(vm: BrowserViewModel, tab: Tab, selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val container = animatedContainer(selected, cs.primary, cs.surfaceContainerHigh)
    val content = if (selected) cs.onPrimary else cs.onSurface
    val host = UrlUtils.host(tab.url)

    Box {
        Column(
            Modifier.fillMaxWidth()
                .swipeToClose { vm.closeTab(tab) }
                .springClickable(RoundedCornerShape(28.dp), container, pressedScale = 0.95f, onLongClick = { menu = true }, onClick = { vm.selectTab(tab) })
                .padding(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SiteAvatar(host, 26.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    tab.title.ifBlank { host.ifBlank { "New tab" } },
                    Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge, color = content,
                )
                SkinkIconButton(Icons.Rounded.Close, "Close tab", { vm.closeTab(tab) }, size = 32.dp, tint = content)
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(20.dp)).background(cs.surface),
                contentAlignment = Alignment.Center,
            ) {
                val thumb = tab.thumbnail
                when {
                    tab.isPrivate -> Icon(Icons.Rounded.Lock, null, Modifier.size(36.dp), tint = cs.onSurfaceVariant)
                    thumb != null -> Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                    else -> SiteAvatar(host.ifBlank { "Skink" }, 52.dp)
                }
            }
        }
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(20.dp)) {
            if (tab.groupId == null) DropdownMenuItem(text = { Text("Add to new group") }, onClick = { menu = false; vm.groupTab(tab) })
            else DropdownMenuItem(text = { Text("Remove from group") }, onClick = { menu = false; vm.moveToGroup(tab, null) })
            vm.groups.filter { it.id != tab.groupId }.forEach { g ->
                DropdownMenuItem(text = { Text("Move to ${g.name}") }, onClick = { menu = false; vm.moveToGroup(tab, g.id) })
            }
            DropdownMenuItem(text = { Text("Close") }, onClick = { menu = false; vm.closeTab(tab) })
        }
    }
}

/** Opera-style group: a header with a count badge over a 2x2 mosaic of the member tabs. */
@Composable
private fun GroupCard(entry: GridEntry.Group, onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth()
            .springClickable(RoundedCornerShape(28.dp), cs.surfaceContainerHigh, pressedScale = 0.95f, onClick = onOpen)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).background(cs.tertiary, CircleShape), contentAlignment = Alignment.Center) {
                Text(entry.tabs.size.toString(), color = cs.onTertiary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Text(entry.group.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Icon(Icons.Rounded.Layers, null, tint = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val cells = entry.tabs.take(4)
            for (r in 0..1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in 0..1) {
                    val t = cells.getOrNull(r * 2 + c)
                    Box(
                        Modifier.weight(1f).aspectRatio(0.85f).clip(RoundedCornerShape(16.dp))
                            .background(if (t != null) cs.surface else cs.surfaceContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        val thumb = t?.thumbnail
                        if (t != null && thumb != null && !t.isPrivate)
                            Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                        else if (t != null) SiteAvatar(UrlUtils.host(t.url).ifBlank { "Skink" }, 28.dp)
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------- bottom bar

@Composable
private fun BottomPill(vm: BrowserViewModel, modifier: Modifier, onNewTab: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 16.dp)) {
        Surface(
            Modifier.fillMaxWidth().height(68.dp), shape = RoundedCornerShape(36.dp),
            color = cs.surfaceContainerHighest, shadowElevation = 8.dp,
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                SkinkIconButton(Icons.Rounded.DeleteSweep, "Close all tabs", { vm.closeAll(vm.privateMode) })
                SkinkIconButton(Icons.Rounded.History, "History", { vm.screen = Screen.Library })
                Spacer(Modifier.width(84.dp))
                SkinkIconButton(Icons.Rounded.Check, "Done", { vm.screen = Screen.Browser })
                Box {
                    SkinkIconButton(Icons.Rounded.MoreVert, "More", { menu = true })
                    DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(20.dp)) {
                        DropdownMenuItem(
                            text = { Text(if (vm.privateMode) "New tab" else "New private tab") },
                            onClick = { menu = false; vm.newTab(private = !vm.privateMode); vm.screen = Screen.Browser },
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Settings, null) }, text = { Text("Settings") },
                            onClick = { menu = false; vm.screen = Screen.Settings },
                        )
                    }
                }
            }
        }
        // The FAB straddles the top edge of the pill.
        Box(
            Modifier.align(Alignment.Center).offset(y = (-6).dp).size(76.dp)
                .springClickable(CircleShape, cs.primary, pressedScale = 0.86f, onClick = onNewTab),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, "New tab", Modifier.size(36.dp), tint = cs.onPrimary) }
    }
}
