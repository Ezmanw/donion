package app.skink.browser.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.skink.browser.BrowserViewModel
import app.skink.browser.data.UrlUtils

private val defaultDials = listOf(
    "Wikipedia" to "https://www.wikipedia.org",
    "GitHub" to "https://github.com",
    "YouTube" to "https://www.youtube.com",
    "Reddit" to "https://www.reddit.com",
    "DuckDuckGo" to "https://duckduckgo.com",
    "Mozilla" to "https://www.mozilla.org",
    "Maps" to "https://www.openstreetmap.org",
    "Hacker News" to "https://news.ycombinator.com",
)

/** Slowly drifting colour blobs: the start page's "wallpaper". Tonal colours, so it follows light/dark/dynamic. */
@Composable
private fun AuroraBackground() {
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "aurora")
    val a by t.animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b by t.animateFloat(0f, 1f, infiniteRepeatable(tween(19000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(cs.primaryContainer, cs.background)))
        fun blob(color: Color, cx: Float, cy: Float, r: Float) {
            val c = Offset(cx, cy)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.50f), Color.Transparent), center = c, radius = r), radius = r, center = c)
        }
        blob(cs.primary, size.width * (0.15f + 0.65f * a), size.height * (0.10f + 0.10f * b), size.width * 0.75f)
        blob(cs.tertiary, size.width * (0.95f - 0.65f * b), size.height * (0.35f + 0.15f * a), size.width * 0.60f)
        blob(cs.secondary, size.width * (0.25f + 0.50f * b), size.height * (0.62f + 0.10f * a), size.width * 0.85f)
    }
}

@Composable
fun StartPage(vm: BrowserViewModel) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        AuroraBackground()
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 56.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item {
                StaggerIn(0, Modifier.fillMaxWidth()) {
                    Text(
                        "Skink", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.displayLarge.copy(
                            brush = Brush.linearGradient(listOf(cs.primary, cs.tertiary)),
                        ),
                    )
                }
            }
            item {
                StaggerIn(1, Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().height(60.dp)
                            .springClickable(CircleShape, cs.surfaceContainerHigh.copy(alpha = 0.92f), pressedScale = 0.97f, onClick = vm::openAddress)
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text("Search or ask anything", Modifier.weight(1f), color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge)
                        Icon(Icons.Rounded.QrCodeScanner, null, tint = cs.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Icon(Icons.Rounded.Mic, null, tint = cs.onSurfaceVariant)
                    }
                }
            }
            item { StaggerIn(2, Modifier.fillMaxWidth()) { SpeedDial(vm) } }
            if (vm.library.history.isNotEmpty()) item { StaggerIn(4, Modifier.fillMaxWidth()) { Recent(vm) } }
        }
    }
}

@Composable
private fun SpeedDial(vm: BrowserViewModel) {
    val cs = MaterialTheme.colorScheme
    val dials = vm.library.bookmarks.take(8).map { it.title to it.url }.ifEmpty { defaultDials }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (vm.library.bookmarks.isEmpty()) "Suggested" else "Speed dial", style = MaterialTheme.typography.titleMedium,
            color = cs.onSurface, modifier = Modifier.padding(start = 8.dp))
        dials.chunked(4).forEachIndexed { row, items ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                items.forEachIndexed { i, (title, url) ->
                    StaggerIn(3 + row * 2 + i / 2) {
                        Column(
                            Modifier.width(78.dp).springClickable(RoundedCornerShape(24.dp), onClick = { vm.navigate(url) }).padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(64.dp).background(cs.surfaceContainerHigh, RoundedCornerShape(22.dp)),
                                contentAlignment = Alignment.Center,
                            ) { SiteAvatar(UrlUtils.host(url), 38.dp) }
                            Spacer(Modifier.height(6.dp))
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelMedium, color = cs.onSurface)
                        }
                    }
                }
                repeat(4 - items.size) { Spacer(Modifier.width(78.dp)) }
            }
        }
    }
}

@Composable
private fun Recent(vm: BrowserViewModel) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Recently visited", style = MaterialTheme.typography.titleMedium, color = cs.onSurface,
            modifier = Modifier.padding(start = 8.dp))
        Surface(shape = RoundedCornerShape(28.dp), color = cs.surfaceContainer.copy(alpha = 0.92f)) {
            Column(Modifier.padding(vertical = 8.dp)) {
                vm.library.history.take(5).forEach { h ->
                    Row(
                        Modifier.fillMaxWidth().springClickable(RoundedCornerShape(20.dp), pressedScale = 0.98f, onClick = { vm.navigate(h.url) })
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteAvatar(UrlUtils.host(h.url), 36.dp)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(h.title.ifBlank { UrlUtils.host(h.url) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
                            Text(UrlUtils.host(h.url), maxLines = 1, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
