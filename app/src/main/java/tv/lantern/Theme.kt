package tv.lantern

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.material3.ripple
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

// Midnight-Obsidian Frosted Glass Design Tokens
val obsidian = Color(0xFF05070B)
val surfaceElevated = Color(0xFF0F1420)
val glassSurface = Color(0xE00F1420)
val glassPillBg = Color(0xBF0F1420)
val glassBorder = Color(0x28FFFFFF)
val glassLight = Color(0x16FFFFFF)
val activePillBg = Color(0xFFF8FAFC)
val amberHighlight = Color(0xFFFFC15E)
val textSecondary = Color(0xFFA6B4C8)
val textMuted = Color(0xFF94A3B8)
val liveRed = Color(0xFFEF4444)
val emeraldLive = Color(0xFF34D399)

// Backward-compatible aliases
val navy = obsidian
val amber = Color(0xFFF5A623)
val cream = Color(0xFFF8FAFC)
val muted = textSecondary

val round = RoundedCornerShape(12.dp)
val roundLg = RoundedCornerShape(18.dp)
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
 * Whisper-subtle radial ambient glow behind the top canvas over pure obsidian #05070B.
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
                if (size.width <= 0f || size.height <= 0f) return@drawBehind
                drawRect(
                    brush =
                        Brush.radialGradient(
                            colors =
                                listOf(
                                    animatedAccent.copy(alpha = 0.06f),
                                    animatedAccent.copy(alpha = 0.02f),
                                    Color.Transparent,
                                ),
                            center = Offset(size.width * 0.58f, size.height * 0.08f),
                            radius = (size.maxDimension * 0.62f).coerceAtLeast(1f),
                        )
                )
            }
    )
}

private val cinemaFocusRingBrush =
    Brush.linearGradient(colors = listOf(amberHighlight, amber, amberHighlight))
private val cinemaAmberFocusRingBrush =
    Brush.linearGradient(colors = listOf(cream, amberHighlight, cream))
private val cinemaSelectedBorderBrush = SolidColor(Color(0x47FFFFFF))
private val cinemaIdleBorderBrush = SolidColor(glassBorder)
private val cinemaFocusGlowOuter = amber.copy(alpha = 0.16f)
private val cinemaFocusGlowInner = amberHighlight.copy(alpha = 0.24f)
private val cinemaFocusScaleSpec =
    spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

/**
 * 10-foot living-room focus modifier: scales to 1.06x with snappy spring physics
 * and renders a warm golden-amber 2.5.dp glow ring + GPU-friendly ambient border glow on focus.
 */
fun Modifier.cinemaFocusable(
    shape: Shape = round,
    selected: Boolean = false,
    showIdleBorder: Boolean = false,
    backgroundColor: Color = Color.Unspecified,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by
        animateFloatAsState(
            targetValue = if (focused) 1.06f else 1f,
            animationSpec = cinemaFocusScaleSpec,
            label = "CinemaFocusScale",
        )

    this.zIndex(if (focused) 1f else 0f)
        .then(
            if (focused || scale != 1f) {
                Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
            } else Modifier
        )
        .then(
            if (focused) {
                Modifier.drawBehind {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        color = cinemaFocusGlowOuter,
                        style = Stroke(width = 10.dp.toPx()),
                    )
                    drawOutline(
                        outline = outline,
                        color = cinemaFocusGlowInner,
                        style = Stroke(width = 5.dp.toPx()),
                    )
                }
            } else Modifier
        )
        .clip(shape)
        .then(if (backgroundColor != Color.Unspecified) Modifier.background(backgroundColor, shape) else Modifier)
        .then(
            when {
                focused ->
                    Modifier.border(
                        2.5.dp,
                        if (backgroundColor == amber) cinemaAmberFocusRingBrush else cinemaFocusRingBrush,
                        shape,
                    )
                selected -> Modifier.border(1.dp, cinemaSelectedBorderBrush, shape)
                showIdleBorder -> Modifier.border(1.dp, cinemaIdleBorderBrush, shape)
                else -> Modifier
            }
        )
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) onFocused?.invoke()
        }
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    interactionSource = null,
                    indication = ripple(color = if (backgroundColor == amber || backgroundColor == activePillBg) obsidian else cream),
                    onClick = onClick,
                )
            } else Modifier.focusable()
        )
}

/**
 * Frosted dark-glass tonal card with optional hairline border and D-pad focus halo.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = roundLg,
    selected: Boolean = false,
    backgroundColor: Color = surfaceElevated,
    hairline: Boolean = false,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier.then(
                if (onClick != null) {
                    Modifier.cinemaFocusable(
                        shape = shape,
                        selected = selected,
                        showIdleBorder = hairline,
                        backgroundColor = backgroundColor,
                        onFocused = onFocused,
                        onClick = onClick,
                    )
                } else {
                    Modifier.clip(shape)
                        .background(backgroundColor, shape)
                        .then(if (hairline) Modifier.border(0.75.dp, glassBorder, shape) else Modifier)
                }
            ),
        content = content,
    )
}

/**
 * Sleek compact filter / action pill (36.dp height).
 * Concept #1: solid crisp white pill when selected (unless [accent] is true).
 */
@Composable
fun Chip(
    label: String,
    selected: Boolean = false,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg =
        when {
            selected && accent -> amber
            selected -> activePillBg
            else -> glassPillBg
        }
    Box(
        modifier
            .defaultMinSize(minHeight = 48.dp)
            .cinemaFocusable(
                shape = pill,
                selected = selected,
                showIdleBorder = !selected,
                backgroundColor = bg,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) obsidian else cream,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Sleek borderless search pill (44.dp height).
 */
@Composable
fun CinemaSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(pill)
            .background(glassPillBg)
            .then(
                if (focused) Modifier.border(2.dp, amber, pill)
                else Modifier.border(1.dp, glassBorder, pill)
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CinemaIcon("search", tint = if (focused) amber else textSecondary, size = 18.dp)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = textMuted,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = cream, fontSize = 15.sp, fontWeight = FontWeight.Normal),
                cursorBrush = SolidColor(amber),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder }.onFocusChanged { focused = it.isFocused },
            )
        }
        if (value.isNotEmpty()) {
            Box(
                Modifier.size(48.dp).semantics { contentDescription = "Clear search" }
                    .cinemaFocusable(
                        shape = CircleShape,
                        backgroundColor = Color(0x22FFFFFF),
                        onClick = { onValueChange("") },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CinemaIcon("close", tint = cream, size = 14.dp)
            }
        }
    }
}

/**
 * Concept #1 frosted-glass text input field for Sign-In and Settings dialogs.
 */
@Composable
fun CinemaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = if (focused) amber else textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Box(
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(round)
                .background(glassPillBg)
                .then(
                    if (focused) Modifier.border(2.dp, amber, round)
                    else Modifier.border(1.dp, glassBorder, round)
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                keyboardOptions = keyboardOptions,
                visualTransformation = visualTransformation,
                textStyle = TextStyle(color = cream, fontSize = 15.sp, fontWeight = FontWeight.Normal),
                cursorBrush = SolidColor(amber),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }.onFocusChanged { focused = it.isFocused },
            )
        }
    }
}

/**
 * Crisp custom Compose Canvas vector icons with rounded strokes.
 */
@Composable
fun CinemaIcon(
    name: String,
    tint: Color = cream,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (name) {
            "search" -> {
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                drawLine(tint, Offset(w * 0.65f, h * 0.65f), Offset(w * 0.86f, h * 0.86f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            "home" -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.44f)
                    lineTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.44f)
                    lineTo(w * 0.86f, h * 0.84f)
                    lineTo(w * 0.62f, h * 0.84f)
                    lineTo(w * 0.62f, h * 0.58f)
                    lineTo(w * 0.38f, h * 0.58f)
                    lineTo(w * 0.38f, h * 0.84f)
                    lineTo(w * 0.14f, h * 0.84f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            "live" -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.10f, h * 0.22f),
                    size = Size(w * 0.80f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.32f, h * 0.86f), Offset(w * 0.68f, h * 0.86f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            "movies" -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.12f, h * 0.16f),
                    size = Size(w * 0.76f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                val tri = Path().apply {
                    moveTo(w * 0.42f, h * 0.36f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.42f, h * 0.64f)
                    close()
                }
                drawPath(tri, tint)
            }
            "shows" -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.14f, h * 0.26f),
                    size = Size(w * 0.72f, h * 0.58f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.34f, h * 0.14f), Offset(w * 0.50f, h * 0.26f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.66f, h * 0.14f), Offset(w * 0.50f, h * 0.26f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            "list" -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.16f)
                    lineTo(w * 0.76f, h * 0.16f)
                    lineTo(w * 0.76f, h * 0.86f)
                    lineTo(w * 0.50f, h * 0.68f)
                    lineTo(w * 0.24f, h * 0.86f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            "cast" -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.60f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke,
                )
                drawCircle(tint, radius = w * 0.05f, center = Offset(w * 0.24f, h * 0.66f))
                drawArc(tint, startAngle = -90f, sweepAngle = 90f, useCenter = false, topLeft = Offset(w * 0.04f, h * 0.48f), size = Size(w * 0.38f, h * 0.38f), style = stroke)
            }
            "settings" -> {
                drawCircle(tint, radius = w * 0.13f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
                for (i in 0 until 8) {
                    val angle = i * (Math.PI / 4.0)
                    val sx = (w * 0.5f + kotlin.math.cos(angle) * w * 0.28f).toFloat()
                    val sy = (h * 0.5f + kotlin.math.sin(angle) * h * 0.28f).toFloat()
                    val ex = (w * 0.5f + kotlin.math.cos(angle) * w * 0.40f).toFloat()
                    val ey = (h * 0.5f + kotlin.math.sin(angle) * h * 0.40f).toFloat()
                    drawLine(tint, Offset(sx, sy), Offset(ex, ey), strokeWidth = stroke.width * 1.1f, cap = StrokeCap.Round)
                }
            }
            "close" -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), strokeWidth = stroke.width * 1.15f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.78f, h * 0.22f), Offset(w * 0.22f, h * 0.78f), strokeWidth = stroke.width * 1.15f, cap = StrokeCap.Round)
            }
            "sports" -> {
                val cup = Path().apply {
                    moveTo(w * 0.28f, h * 0.18f)
                    lineTo(w * 0.72f, h * 0.18f)
                    lineTo(w * 0.66f, h * 0.48f)
                    quadraticTo(w * 0.50f, h * 0.62f, w * 0.34f, h * 0.48f)
                    close()
                }
                drawPath(cup, tint, style = stroke)
                drawArc(tint, 90f, 180f, false, Offset(w * 0.14f, h * 0.20f), Size(w * 0.20f, h * 0.24f), style = stroke)
                drawArc(tint, -90f, 180f, false, Offset(w * 0.66f, h * 0.20f), Size(w * 0.20f, h * 0.24f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.56f), Offset(w * 0.50f, h * 0.78f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, h * 0.80f), Offset(w * 0.68f, h * 0.80f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            "captions" -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.12f, h * 0.20f),
                    size = Size(w * 0.76f, h * 0.60f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.26f, h * 0.42f), Offset(w * 0.52f, h * 0.42f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.62f, h * 0.42f), Offset(w * 0.74f, h * 0.42f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.26f, h * 0.58f), Offset(w * 0.40f, h * 0.58f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.58f), Offset(w * 0.74f, h * 0.58f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
        }
    }
}

/**
 * Crisp micro-badge for quality/status tags (e.g., 4K, UHD, HDR, LIVE).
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
    val fg =
        when {
            live -> Color.White
            accent -> amberHighlight
            else -> cream.copy(alpha = 0.90f)
        }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = if (live) null else BorderStroke(0.75.dp, if (accent) amber.copy(alpha = 0.45f) else glassBorder),
    ) {
        Row(
            Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (live) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
            }
            Text(
                text = text,
                color = fg,
                fontSize = 12.sp,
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
