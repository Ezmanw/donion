package app.skink.browser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.skink.browser.BrowserViewModel
import app.skink.browser.data.UrlUtils
import app.skink.browser.engine.Tab
import org.mozilla.geckoview.GeckoView
import java.lang.ref.WeakReference

private val barSpring = spring<androidx.compose.ui.unit.IntSize>(dampingRatio = 0.8f, stiffness = 380f)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BrowserScreen(vm: BrowserViewModel) {
    val tab = vm.current ?: return
    val cs = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().background(cs.background)) {
        AnimatedVisibility(
            visible = !tab.showStart && !vm.fullscreen,
            enter = expandVertically(barSpring) + fadeIn(),
            exit = shrinkVertically(barSpring) + fadeOut(),
        ) { TopBar(vm, tab) }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab.showStart) StartPage(vm) else GeckoViewHost(vm, tab)

            // Explicit package: inside Box we sit under a Column too, and the layout DSL markers hide ColumnScope.
            androidx.compose.animation.AnimatedVisibility(
                visible = tab.loading && !tab.showStart,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn(), exit = fadeOut(),
            ) {
                LinearWavyProgressIndicator(
                    progress = { (tab.progress / 100f).coerceIn(0.04f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        AnimatedVisibility(
            visible = !vm.fullscreen,
            enter = slideInVertically(spring(0.8f, 380f)) { it } + fadeIn(),
            exit = slideOutVertically(spring(0.8f, 380f)) { it } + fadeOut(),
        ) { BottomBar(vm, tab) }
    }
}

@Composable
private fun GeckoViewHost(vm: BrowserViewModel, tab: Tab) {
    val session = tab.session
    LaunchedEffect(tab.id) { vm.activate(tab) }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx -> GeckoView(ctx).also { vm.geckoView = WeakReference(it) } },
        update = { view ->
            if (session != null && view.session !== session) {
                if (view.session != null) view.releaseSession()
                if (!session.isOpen) session.open(vm.engine.runtime)
                view.setSession(session)
            }
        },
        onRelease = { view -> if (view.session != null) view.releaseSession() },
    )
}

@Composable
private fun TopBar(vm: BrowserViewModel, tab: Tab) {
    val cs = MaterialTheme.colorScheme
    val pill = if (tab.isPrivate) cs.tertiaryContainer else cs.surfaceContainerHigh
    val onPill = if (tab.isPrivate) cs.onTertiaryContainer else cs.onSurface
    val host = UrlUtils.host(tab.url)

    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).height(52.dp)
                .springClickable(CircleShape, pill, pressedScale = 0.97f, onClick = vm::openAddress)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SiteAvatar(host, 32.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    tab.title.ifBlank { host }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, color = onPill,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (tab.secure || UrlUtils.isSecure(tab.url)) Icons.Rounded.Lock else Icons.Rounded.Warning,
                        null, Modifier.size(11.dp), tint = onPill.copy(alpha = 0.7f),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(host, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall, color = onPill.copy(alpha = 0.7f))
                }
            }
        }
        SkinkIconButton(Icons.Rounded.MoreVert, "More", { vm.menuOpen = true })
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun BottomBar(vm: BrowserViewModel, tab: Tab) {
    val cs = MaterialTheme.colorScheme
    val count = vm.tabs.count { it.isPrivate == tab.isPrivate }
    val canBack = tab.canGoBack || (tab.showStart && tab.session != null && tab.url.isNotEmpty())

    Surface(
        color = if (tab.isPrivate) cs.tertiaryContainer else cs.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkinkIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", vm::goBack, enabled = canBack)
            SkinkIconButton(Icons.AutoMirrored.Rounded.ArrowForward, "Forward", vm::goForward, enabled = tab.canGoForward)

            // Home on a page, Search on the start page (like Opera). The icon pops in with a spring.
            AnimatedContent(
                targetState = tab.showStart,
                transitionSpec = {
                    (scaleIn(spring(0.5f, 500f), initialScale = 0.4f) + fadeIn()) togetherWith
                        (scaleOut(targetScale = 0.4f) + fadeOut())
                },
                label = "center-action",
            ) { onStart ->
                if (onStart) SkinkIconButton(Icons.Rounded.Search, "Search", vm::openAddress, container = cs.primaryContainer, tint = cs.onPrimaryContainer)
                else SkinkIconButton(Icons.Rounded.Home, "Home", vm::goHome)
            }

            Box(
                Modifier.size(48.dp).springClickable(CircleShape, onLongClick = { vm.newTab(private = tab.isPrivate) }, onClick = vm::openSwitcher),
                contentAlignment = Alignment.Center,
            ) { TabCountBadge(count, tint = if (tab.isPrivate) cs.onTertiaryContainer else cs.onSurface) }

            SkinkIconButton(Icons.Rounded.AccountCircle, "Menu", { vm.menuOpen = true })
        }
    }
}
