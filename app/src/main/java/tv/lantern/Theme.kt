package tv.lantern

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Warm Cinema / Ambient Lantern Light Design Tokens
val obsidian = Color(0xFF0B0D12)
val surfaceElevated = Color(0xFF141822)
val glassSurface = Color(0xC7141822) // rgba(20, 24, 34, 0.78)
val glassBorder = Color(0x18FFFFFF)
val glassLight = Color(0x0EFFFFFF)
val amberHighlight = Color(0xFFFFB84D)
val textSecondary = Color(0xFF94A3B8)
val textMuted = Color(0xFF64748B)
val liveRed = Color(0xFFEF4444)
val emeraldLive = Color(0xFF34D399)

// Backward-compatible aliases for existing Lantern TV composables
val navy = obsidian
val card = surfaceElevated
val amber = Color(0xFFF5A623)
val cream = Color(0xFFF8FAFC)
val mint = amberHighlight
val muted = textSecondary
val line = Color(0xFF262D3D)

val round = RoundedCornerShape(14.dp)
val roundLg = RoundedCornerShape(20.dp)
val pill = RoundedCornerShape(999.dp)
val gap = Arrangement.spacedBy(10.dp)

val palette =
    darkColorScheme(
        primary = amber,
        onPrimary = obsidian,
        background = obsidian,
        surface = surfaceElevated,
        onSurface = cream,
        onBackground = cream,
        secondary = amberHighlight,
    )

/**
 * Soft radial ambient glow behind the top canvas that crossfades to match the
 * currently focused or featured artwork. Zero-cost when [enabled] is false.
 */
@Composable
fun AmbientLanternBackdrop(
    accent: Color = amber,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return
    val animatedAccent by
        animateColorAsState(
            targetValue = accent,
            animationSpec = tween(durationMillis = 650),
            label = "AmbientAccent",
        )
    Box(
        modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush =
                        Brush.radialGradient(
                            colors =
                                listOf(
                                    animatedAccent.copy(alpha = 0.22f),
                                    animatedAccent.copy(alpha = 0.08f),
                                    Color.Transparent,
                                ),
                            center = Offset(size.width * 0.65f, size.height * 0.14f),
                            radius = size.maxDimension * 0.68f,
                        )
                )
                drawRect(
                    brush =
                        Brush.radialGradient(
                            colors =
                                listOf(
                                    Color(0xFFB45309).copy(alpha = 0.12f),
                                    Color.Transparent,
                                ),
                            center = Offset(size.width * 0.18f, size.height * 0.36f),
                            radius = size.maxDimension * 0.52f,
                        )
                )
            }
    )
}

/**
 * Signature 10-foot focus halo: scales to 1.04x with spring physics and renders
 * a crisp Lantern Amber border + outer glow while remaining cleanly tappable.
 */
fun Modifier.cinemaFocusable(
    shape: Shape = round,
    selected: Boolean = false,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by
        animateFloatAsState(
            targetValue = if (focused) 1.04f else 1f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "CinemaFocusScale",
        )
    val borderColor =
        when {
            focused -> amber
            selected -> amber.copy(alpha = 0.72f)
            else -> glassBorder
        }
    val borderWidth = if (focused) 2.5.dp else if (selected) 1.5.dp else 1.dp

    this.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (focused) {
                Modifier.shadow(
                    elevation = 16.dp,
                    shape = shape,
                    ambientColor = amber,
                    spotColor = amber,
                )
            } else Modifier
        )
        .clip(shape)
        .border(borderWidth, borderColor, shape)
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) onFocused?.invoke()
        }
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                )
            } else Modifier
        )
}

/**
 * Elevated frosted-glass card surface with optional click & D-pad focus halo.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = roundLg,
    selected: Boolean = false,
    backgroundColor: Color = glassSurface,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .background(backgroundColor, shape)
                .then(
                    if (onClick != null) {
                        Modifier.cinemaFocusable(
                            shape = shape,
                            selected = selected,
                            onFocused = onFocused,
                            onClick = onClick,
                        )
                    } else {
                        Modifier.clip(shape).border(1.dp, glassBorder, shape)
                    }
                ),
        content = content,
    )
}

/**
 * Crisp micro-badge for quality/region/status tags (e.g., 4K, UHD, US, MULTI SUB, LIVE).
 */
@Composable
fun MicroBadge(
    text: String,
    accent: Boolean = false,
    live: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val bg =
        when {
            live -> liveRed.copy(alpha = 0.90f)
            accent -> amber.copy(alpha = 0.18f)
            else -> glassLight
        }
    val border =
        when {
            live -> liveRed
            accent -> amber.copy(alpha = 0.42f)
            else -> glassBorder
        }
    val fg =
        when {
            live -> Color.White
            accent -> amberHighlight
            else -> cream.copy(alpha = 0.88f)
        }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (live) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
            }
            Text(
                text = text,
                color = fg,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun LivePulseDot(size: Dp = 8.dp, color: Color = liveRed, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}
