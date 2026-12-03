package app.skink.browser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** Springy press feedback (squish + overshoot on release) plus ripple, clipped to [shape]. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.springClickable(
    shape: Shape = RectangleShape,
    container: Color = Color.Transparent,
    enabled: Boolean = true,
    pressedScale: Float = 0.92f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 620f),
        label = "press",
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(shape)
        .background(container)
        .combinedClickable(
            interactionSource = source, indication = LocalIndication.current, enabled = enabled,
            onLongClick = onLongClick, onClick = onClick,
        )
}

/** Drag a card sideways to dismiss it; springs back if released early. */
fun Modifier.swipeToClose(onClose: () -> Unit): Modifier = composed {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableFloatStateOf(1f) }
    this
        .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
        .graphicsLayer {
            translationX = offset.value
            alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 1f) * 0.85f
            rotationZ = offset.value / width * 8f
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    scope.launch {
                        if (abs(offset.value) > width * 0.38f) {
                            offset.animateTo(sign(offset.value) * width * 1.3f, tween(170))
                            onClose()
                        } else offset.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 420f))
                    }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f, spring()) } },
                onHorizontalDrag = { change, delta ->
                    change.consume()
                    scope.launch { offset.snapTo(offset.value + delta) }
                },
            )
        }
}

@Composable
fun SkinkIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    container: Color = Color.Transparent,
    enabled: Boolean = true,
    size: Dp = 48.dp,
    onLongClick: (() -> Unit)? = null,
) {
    Box(
        modifier.size(size).springClickable(CircleShape, container, enabled, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (enabled) tint else tint.copy(alpha = 0.38f))
    }
}

/** Fade + rise + slight scale, staggered by [index]; used for start-page sections and list entrances. */
@Composable
fun StaggerIn(index: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(index * 70L); shown = true }
    val p by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow),
        label = "stagger",
    )
    Box(
        modifier.graphicsLayer {
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * 64f
            val sc = 0.94f + 0.06f * p
            scaleX = sc; scaleY = sc
        }
    ) { content() }
}

private val avatarPalette = listOf(
    0xFF6750A4, 0xFF7D5260, 0xFF386A20, 0xFF00639B, 0xFF9C4146, 0xFF006B5E, 0xFF8B5000, 0xFF5A5F00,
)

/** Round letter avatar: GeckoView exposes no favicons, so we derive a stable coloured badge from the host. */
@Composable
fun SiteAvatar(host: String, size: Dp = 28.dp, modifier: Modifier = Modifier) {
    val letter = host.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "•"
    val color = Color(avatarPalette[(host.hashCode() and 0x7fffffff) % avatarPalette.size])
    Box(modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Text(letter, color = Color.White, fontSize = (size.value * 0.46f).sp, fontWeight = FontWeight.Bold)
    }
}

/** The rounded-square tab counter used in the bottom bar; the number slides when it changes. */
@Composable
fun TabCountBadge(count: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Box(
        modifier.size(26.dp).border(2.dp, tint, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                (slideInVertically(spring(0.6f, 500f)) { it } + fadeIn()) togetherWith
                    (slideOutVertically(spring(0.6f, 500f)) { -it } + fadeOut())
            },
            label = "tabcount",
        ) { n ->
            Text(if (n > 99) ":)" else n.toString(), color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun animatedContainer(selected: Boolean, on: Color, off: Color): Color =
    animateColorAsState(if (selected) on else off, spring(stiffness = Spring.StiffnessMedium), label = "container").value

@Composable
fun onSurfaceVariant(): Color = MaterialTheme.colorScheme.onSurfaceVariant
