package app.skink.browser.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.skink.browser.BrowserViewModel
import app.skink.browser.PagePrompt
import app.skink.browser.Screen
import kotlinx.coroutines.launch

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun FullscreenEffect(on: Boolean) {
    val view = LocalView.current
    LaunchedEffect(on) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        val c = WindowCompat.getInsetsController(window, view)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) c.hide(WindowInsetsCompat.Type.systemBars()) else c.show(WindowInsetsCompat.Type.systemBars())
    }
}

/** Overlay screens sit above the always-composed browser so the GeckoView survives switching. */
@Composable
private fun Overlay(visible: Boolean, enter: androidx.compose.animation.EnterTransition, exit: androidx.compose.animation.ExitTransition, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = enter, exit = exit) { Box(Modifier.fillMaxSize()) { content() } }
}

@Composable
fun SkinkRoot(vm: BrowserViewModel, pickImportFile: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    BackHandler(enabled = vm.backEnabled) { vm.handleBack() }
    FullscreenEffect(vm.fullscreen)

    Box(Modifier.fillMaxSize().background(cs.background)) {
        BrowserScreen(vm)

        Overlay(
            vm.screen == Screen.Tabs,
            enter = scaleIn(spring(0.72f, 380f), initialScale = 0.86f) + fadeIn(),
            exit = scaleOut(spring(0.9f, 500f), targetScale = 0.92f) + fadeOut(),
        ) { TabSwitcher(vm) }

        Overlay(
            vm.screen == Screen.Address,
            enter = slideInVertically(spring(0.8f, 420f)) { -it / 6 } + fadeIn(),
            exit = slideOutVertically(spring(0.9f, 500f)) { -it / 8 } + fadeOut(),
        ) { AddressScreen(vm) }

        Overlay(
            vm.screen == Screen.Library,
            enter = slideInHorizontally(spring(0.85f, 400f)) { it } + fadeIn(),
            exit = slideOutHorizontally(spring(0.9f, 500f)) { it } + fadeOut(),
        ) { LibraryScreen(vm) }

        Overlay(
            vm.screen == Screen.Settings,
            enter = slideInHorizontally(spring(0.85f, 400f)) { it } + fadeIn(),
            exit = slideOutHorizontally(spring(0.9f, 500f)) { it } + fadeOut(),
        ) { SettingsScreen(vm, pickImportFile) }
    }

    if (vm.menuOpen) MenuSheet(vm)
    vm.contextMenu?.let { ContextSheet(vm, it.linkUri, it.srcUri, it.opener.isPrivate) }
    vm.pagePrompt?.let { PromptDialog(it) }
}

// --------------------------------------------------------------------- menu

private data class MenuAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MenuSheet(vm: BrowserViewModel) {
    val cs = MaterialTheme.colorScheme
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun act(block: () -> Unit) { scope.launch { state.hide() }.invokeOnCompletion { vm.menuOpen = false; block() } }

    val tab = vm.current
    val onPage = tab != null && !tab.showStart && tab.url.isNotEmpty()
    val bookmarked = onPage && vm.library.isBookmarked(tab!!.url)

    val actions = buildList {
        add(MenuAction(Icons.Rounded.Add, "New tab") { act { vm.newTab(); } })
        add(MenuAction(Icons.Rounded.VisibilityOff, "Private tab") { act { vm.newTab(private = true) } })
        add(MenuAction(Icons.Rounded.Star, "Bookmarks") { act { vm.screen = Screen.Library } })
        add(MenuAction(Icons.Rounded.History, "History") { act { vm.screen = Screen.Library } })
        if (onPage) {
            add(MenuAction(if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (bookmarked) "Remove bookmark" else "Add bookmark") { act { vm.toggleBookmark() } })
            add(MenuAction(Icons.Rounded.Refresh, "Reload") { act { vm.reload() } })
            add(MenuAction(Icons.Rounded.DesktopWindows, if (tab!!.desktopSite) "Mobile site" else "Desktop site") { act { vm.toggleDesktopSite() } })
            add(MenuAction(Icons.Rounded.Share, "Share") { act { vm.share(tab!!.url) } })
            add(MenuAction(Icons.Rounded.ContentCopy, "Copy link") { act { vm.copy(tab!!.url) } })
        }
        add(MenuAction(Icons.Rounded.Download, "Downloads") {
            act { runCatching { ctx.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        })
        add(MenuAction(Icons.Rounded.FileUpload, "Import data") { act { vm.screen = Screen.Settings } })
        add(MenuAction(Icons.Rounded.Settings, "Settings") { act { vm.screen = Screen.Settings } })
    }

    ModalBottomSheet(onDismissRequest = { vm.menuOpen = false }, sheetState = state, containerColor = cs.surfaceContainer) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            actions.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { a ->
                        Column(
                            Modifier.weight(1f).height(92.dp).springClickable(RoundedCornerShape(26.dp), cs.surfaceContainerHigh, onClick = a.onClick).padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(a.icon, null, tint = cs.primary)
                            Spacer(Modifier.height(6.dp))
                            Text(a.label, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContextSheet(vm: BrowserViewModel, link: String?, image: String?, private: Boolean) {
    val cs = MaterialTheme.colorScheme
    val state = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    fun act(block: () -> Unit) { scope.launch { state.hide() }.invokeOnCompletion { vm.contextMenu = null; block() } }

    @Composable
    fun SheetRow(icon: ImageVector, label: String, onClick: () -> Unit) {
        Row(
        Modifier.fillMaxWidth().springClickable(RoundedCornerShape(20.dp), pressedScale = 0.98f, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        ) { Icon(icon, null, tint = cs.primary); Spacer(Modifier.size(16.dp)); Text(label, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge) }
    }

    ModalBottomSheet(onDismissRequest = { vm.contextMenu = null }, sheetState = state, containerColor = cs.surfaceContainer) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text((link ?: image).orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (link != null) {
                SheetRow(Icons.AutoMirrored.Rounded.OpenInNew, "Open in new tab") { act { vm.newTab(link, private = private) } }
                if (!private) SheetRow(Icons.Rounded.VisibilityOff, "Open in private tab") { act { vm.newTab(link, private = true) } }
                SheetRow(Icons.Rounded.ContentCopy, "Copy link") { act { vm.copy(link) } }
                SheetRow(Icons.Rounded.Share, "Share link") { act { vm.share(link) } }
            }
            if (image != null) {
                SheetRow(Icons.AutoMirrored.Rounded.OpenInNew, "Open image in new tab") { act { vm.newTab(image, private = private) } }
                SheetRow(Icons.Rounded.ContentCopy, "Copy image address") { act { vm.copy(image) } }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// ------------------------------------------------------------------ prompts

@Composable
private fun PromptDialog(p: PagePrompt) {
    when (p) {
        is PagePrompt.Message -> AlertDialog(
            onDismissRequest = p.onCancel,
            title = if (p.title.isNotBlank()) ({ Text(p.title) }) else null,
            text = { Text(p.message) },
            confirmButton = { TextButton(p.onOk) { Text("OK") } },
            dismissButton = if (p.showCancel) ({ TextButton(p.onCancel) { Text("Cancel") } }) else null,
        )
        is PagePrompt.Text -> {
            var value by remember { mutableStateOf(p.initial) }
            AlertDialog(
                onDismissRequest = p.onCancel,
                title = if (p.title.isNotBlank()) ({ Text(p.title) }) else null,
                text = {
                    Column {
                        if (p.message.isNotBlank()) Text(p.message)
                        OutlinedTextField(value, { value = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                },
                confirmButton = { TextButton({ p.onOk(value) }) { Text("OK") } },
                dismissButton = { TextButton(p.onCancel) { Text("Cancel") } },
            )
        }
        is PagePrompt.Choice -> {
            val picked = remember { mutableStateListOf(*p.selected.toTypedArray()) }
            AlertDialog(
                onDismissRequest = p.onCancel,
                title = if (p.title.isNotBlank()) ({ Text(p.title) }) else null,
                text = {
                    Column {
                        p.labels.forEachIndexed { i, label ->
                            Row(
                                Modifier.fillMaxWidth().springClickable(RoundedCornerShape(16.dp), pressedScale = 0.98f, enabled = p.enabled[i], onClick = {
                                    if (p.multiple) picked[i] = !picked[i]
                                    else p.onConfirm(listOf(p.ids[i]))
                                }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (p.multiple) Checkbox(picked[i], { picked[i] = it }, enabled = p.enabled[i])
                                else RadioButton(picked[i], { p.onConfirm(listOf(p.ids[i])) }, enabled = p.enabled[i])
                                Text(label.ifBlank { "—" }, modifier = Modifier.padding(vertical = 12.dp))
                            }
                        }
                    }
                },
                confirmButton = {
                    if (p.multiple) TextButton({ p.onConfirm(p.ids.filterIndexed { i, _ -> picked[i] }) }) { Text("OK") }
                },
                dismissButton = { TextButton(p.onCancel) { Text("Cancel") } },
            )
        }
    }
}
