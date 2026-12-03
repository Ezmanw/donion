package app.skink.browser.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.skink.browser.BrowserViewModel
import app.skink.browser.Screen
import app.skink.browser.data.UrlUtils
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

private fun scanQr(ctx: Context, onResult: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
    GmsBarcodeScanning.getClient(ctx, options).startScan()
        .addOnSuccessListener { code -> code.rawValue?.let(onResult) }
        .addOnFailureListener { Toast.makeText(ctx, "QR scanner unavailable", Toast.LENGTH_SHORT).show() }
}

@Composable
fun AddressScreen(vm: BrowserViewModel) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val tab = vm.current
    val initial = if (tab != null && !tab.showStart) tab.url else ""
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.navigate(it) }
    }
    fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        try { voice.launch(intent) } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "Voice search unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    val suggestions = vm.library.suggest(field.text)

    Column(
        Modifier.fillMaxSize().background(cs.background).statusBarsPadding().imePadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).background(cs.surfaceContainerHigh, CircleShape).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = cs.primary)
            Spacer(Modifier.width(12.dp))
            BasicTextField(
                value = field, onValueChange = { field = it },
                modifier = Modifier.weight(1f).focusRequester(focus),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                keyboardActions = KeyboardActions(onGo = { vm.navigate(field.text) }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (field.text.isEmpty()) Text("Search or ask anything", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        inner()
                    }
                },
            )
            if (field.text.isNotEmpty()) {
                SkinkIconButton(Icons.Rounded.Close, "Clear", { field = TextFieldValue("") }, size = 40.dp, tint = cs.onSurfaceVariant)
            } else {
                SkinkIconButton(Icons.Rounded.QrCodeScanner, "Scan QR code", { scanQr(ctx) { vm.navigate(it) } }, size = 40.dp, tint = cs.onSurfaceVariant)
                SkinkIconButton(Icons.Rounded.Mic, "Voice search", ::listen, size = 40.dp, tint = cs.onSurfaceVariant)
            }
        }

        if (field.text.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp)
                    .springClickable(CircleShape, cs.surfaceContainer, pressedScale = 0.97f, onClick = { vm.screen = Screen.Settings })
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Settings, null, tint = cs.primary)
                Spacer(Modifier.width(10.dp))
                Text("Settings", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            }
        } else {
            val typed = field.text.trim()
            val looksLikeUrl = UrlUtils.isUrl(typed)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item(key = "primary") {
                    SuggestionRow(
                        icon = { Icon(Icons.Rounded.Search, null, tint = cs.primary) },
                        title = if (looksLikeUrl) "Go to $typed" else "Search for “$typed”",
                        subtitle = if (looksLikeUrl) null else vm.searchEngine.label,
                        onClick = { vm.navigate(typed) },
                    )
                }
                items(suggestions, key = { it.second }) { (title, url) ->
                    SuggestionRow(
                        icon = { SiteAvatar(UrlUtils.host(url), 32.dp) },
                        title = title, subtitle = UrlUtils.host(url), onClick = { vm.navigate(url) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(icon: @Composable () -> Unit, title: String, subtitle: String?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().springClickable(RoundedCornerShape(20.dp), pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
            if (subtitle != null) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}
