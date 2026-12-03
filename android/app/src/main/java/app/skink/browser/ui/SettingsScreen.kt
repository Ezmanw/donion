package app.skink.browser.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.skink.browser.BrowserViewModel
import app.skink.browser.Screen
import app.skink.browser.data.ImportUiState
import app.skink.browser.data.SearchEngine

@Composable
fun SettingsScreen(vm: BrowserViewModel, pickImportFile: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SkinkIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { vm.screen = Screen.Browser })
            Text("Settings", style = MaterialTheme.typography.headlineMedium, color = cs.onSurface, modifier = Modifier.padding(start = 8.dp))
        }
        LazyColumn(
            Modifier.navigationBarsPadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { StaggerIn(0, Modifier.fillMaxWidth()) { ImportCard(vm, pickImportFile) } }

            item {
                StaggerIn(1, Modifier.fillMaxWidth()) {
                    Section("Appearance") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Dynamic colour", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                                Text(
                                    if (Build.VERSION.SDK_INT >= 31) "Use your wallpaper’s colours" else "Needs Android 12 or newer",
                                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                                )
                            }
                            Switch(vm.dynamicColor, vm::chooseDynamicColor, enabled = Build.VERSION.SDK_INT >= 31)
                        }
                    }
                }
            }

            item {
                StaggerIn(2, Modifier.fillMaxWidth()) {
                    Section("Search engine") {
                        SearchEngine.entries.forEach { e ->
                            Row(
                                Modifier.fillMaxWidth().springClickable(RoundedCornerShape(16.dp), pressedScale = 0.98f, onClick = { vm.chooseSearchEngine(e) }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(vm.searchEngine == e, { vm.chooseSearchEngine(e) })
                                Text(e.label, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
                            }
                        }
                    }
                }
            }

            item {
                StaggerIn(3, Modifier.fillMaxWidth()) {
                    Section("Privacy & defaults") {
                        FilledTonalButton({ confirmClear = true }, Modifier.fillMaxWidth()) { Text("Clear cookies, cache and history") }
                        FilledTonalButton(
                            { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } },
                            Modifier.fillMaxWidth(),
                        ) { Text("Set Skink as default browser") }
                    }
                }
            }

            item {
                Text("Skink 0.1.0 · powered by Gecko (GeckoView)", Modifier.fillMaxWidth().padding(8.dp),
                    style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear browsing data?") },
        text = { Text("This signs you out of websites and removes cached files and history. Bookmarks are kept.") },
        confirmButton = { TextButton({ confirmClear = false; vm.clearBrowsingData() }) { Text("Clear") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(32.dp), color = cs.surfaceContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportCard(vm: BrowserViewModel, pickImportFile: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(32.dp), color = cs.primaryContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Import from another browser", style = MaterialTheme.typography.titleLarge, color = cs.onPrimaryContainer)
            Text(
                "Bring your logins (cookies) and bookmarks from Chrome, Edge, Brave, Opera, Vivaldi, Firefox and more. " +
                    "On your computer, run the Skink importer to create a skink-import.json file, copy it to this phone, then choose it here.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer,
            )
            Surface(shape = RoundedCornerShape(16.dp), color = cs.surface.copy(alpha = 0.55f)) {
                Text(
                    "python browser_import.py --from chrome --export skink-import.json",
                    Modifier.padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurface,
                )
            }
            Text(
                "The file contains live login sessions. Treat it like a password and delete it after importing. " +
                    "A bookmarks .html export works too.",
                style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer.copy(alpha = 0.85f),
            )
            Button(pickImportFile, Modifier.fillMaxWidth().height(52.dp)) { Text("Choose import file") }

            when (val s = vm.importState) {
                ImportUiState.Idle -> {}
                ImportUiState.Reading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(40.dp)); Spacer(Modifier.width(12.dp))
                    Text("Reading file…", color = cs.onPrimaryContainer)
                }
                is ImportUiState.Importing -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Importing cookies… ${s.done} / ${s.total}", color = cs.onPrimaryContainer)
                    LinearWavyProgressIndicator(progress = { if (s.total == 0) 0f else s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
                }
                is ImportUiState.Done -> Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = cs.onPrimaryContainer); Spacer(Modifier.width(12.dp))
                    Text(
                        buildString {
                            append("Imported ${s.cookiesOk} cookies")
                            if (s.cookiesFailed > 0) append(" (${s.cookiesFailed} skipped)")
                            append(" and ${s.bookmarks} bookmarks. Delete the import file now.")
                        },
                        color = cs.onPrimaryContainer,
                    )
                }
                is ImportUiState.Error -> Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = cs.error); Spacer(Modifier.width(12.dp))
                    Text(s.message, color = cs.onPrimaryContainer)
                }
            }
        }
    }
}
