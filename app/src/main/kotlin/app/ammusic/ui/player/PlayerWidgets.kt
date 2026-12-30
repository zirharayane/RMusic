package app.ammusic.ui.player

import app.ammusic.youtube.tr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import app.ammusic.ui.components.AmIcon
import app.ammusic.ui.components.AmIcons
import app.ammusic.ui.components.AmText
import app.ammusic.ui.components.Cover
import app.ammusic.ui.components.pressable
import app.ammusic.ui.theme.AmTheme
import app.ammusic.youtube.model.thumbnailAt
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
data class PlayerColors(val base: Color, val glow: Color, val shade: Color)

private val DefaultColors = PlayerColors(Color(0xFF17151A), Color(0xFF4A3A46), Color(0xFF2B2630))

private fun tone(rgb: Int, lightness: Float): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rgb, hsl)
    if (hsl[1] > 0.08f) hsl[1] = hsl[1].coerceIn(0.35f, 0.8f)
    hsl[2] = lightness
    return Color(ColorUtils.HSLToColor(hsl))
}

@Composable
fun rememberPlayerColors(artworkUrl: String?, stiffness: Float = 18f): PlayerColors {
    val context = LocalContext.current
    var target by remember { mutableStateOf(DefaultColors) }
    LaunchedEffect(artworkUrl) {
        if (artworkUrl == null) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(artworkUrl.thumbnailAt(120)).size(120).allowHardware(false).build()
        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        target = withContext(Dispatchers.Default) {
            val palette = Palette.from(bitmap).generate()
            val dominant = palette.getDominantColor(DefaultColors.glow.toArgb())
            PlayerColors(
                base = tone(palette.getDarkMutedColor(dominant), 0.12f),
                glow = tone(palette.getVibrantColor(dominant), 0.40f),
                shade = tone(palette.getMutedColor(palette.getLightVibrantColor(dominant)), 0.28f),
            )
        }
    }
    val slow = spring<Color>(stiffness = stiffness)
    val base by animateColorAsState(target.base, slow, label = "base")
    val glow by animateColorAsState(target.glow, slow, label = "glow")
    val shade by animateColorAsState(target.shade, slow, label = "shade")
    return PlayerColors(base, glow, shade)
}

@Composable
fun PlayerBackdrop(colors: PlayerColors, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "waterEffect")
    val phase1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase1"
    )
    val phase2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase2"
    )
    val phase3 by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase3"
    )

    val orange = Color(0xFFFF6B00)
    val orangeSoft = Color(0x99FF6B00)
    val whiteSoft = Color(0x35FFFFFF)
    val black = Color(0xFF000000)

    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // 1. Pure OLED Black base
        drawRect(black)

        // 2. Primary floating Electric Orange liquid blob
        val blob1X = w * (0.35f + 0.25f * kotlin.math.sin(phase1))
        val blob1Y = h * (0.28f + 0.15f * kotlin.math.cos(phase2))
        val radius1 = size.maxDimension * (0.55f + 0.08f * kotlin.math.sin(phase3))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orangeSoft, orange.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(blob1X, blob1Y),
                radius = radius1,
            ),
            center = Offset(blob1X, blob1Y),
            radius = radius1,
        )

        // 3. Fluid liquid white water ripple
        val blob2X = w * (0.65f + 0.20f * kotlin.math.cos(phase1))
        val blob2Y = h * (0.58f + 0.16f * kotlin.math.sin(phase2))
        val radius2 = size.maxDimension * (0.42f + 0.06f * kotlin.math.cos(phase3))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(whiteSoft, Color(0x12FFFFFF), Color.Transparent),
                center = Offset(blob2X, blob2Y),
                radius = radius2,
            ),
            center = Offset(blob2X, blob2Y),
            radius = radius2,
        )

        // 4. Secondary deep orange fluid water wave
        val blob3X = w * (0.50f + 0.28f * kotlin.math.sin(phase2))
        val blob3Y = h * (0.76f + 0.14f * kotlin.math.cos(phase1))
        val radius3 = size.maxDimension * (0.58f + 0.10f * kotlin.math.sin(phase2))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x80FF8533), Color(0x18FF6B00), Color.Transparent),
                center = Offset(blob3X, blob3Y),
                radius = radius3,
            ),
            center = Offset(blob3X, blob3Y),
            radius = radius3,
        )

        // 5. Flowing water sine wave
        val wavePath = Path()
        val waveY = h * 0.42f
        wavePath.moveTo(0f, waveY)
        val steps = 24
        for (i in 0..steps) {
            val px = w * (i.toFloat() / steps)
            val py = waveY + (h * 0.04f) * kotlin.math.sin((i.toFloat() / steps) * 4f + phase1)
            wavePath.lineTo(px, py)
        }
        wavePath.lineTo(w, h)
        wavePath.lineTo(0f, h)
        wavePath.close()

        drawPath(
            path = wavePath,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0x15FFFFFF), Color(0x22FF6B00), Color(0x99000000)),
                startY = waveY - 40f,
                endY = h,
            )
        )

        // 6. Contrast control gradient overlay
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0x66000000), Color.Transparent, Color(0xBB000000))
            )
        )
    }
}

private val PauseShape = floatArrayOf(
    0.24f, 0.18f, 0.42f, 0.18f, 0.42f, 0.82f, 0.24f, 0.82f,
    0.58f, 0.18f, 0.76f, 0.18f, 0.76f, 0.82f, 0.58f, 0.82f,
)
private val PlayShape = floatArrayOf(
    0.28f, 0.16f, 0.56f, 0.33f, 0.56f, 0.67f, 0.28f, 0.84f,
    0.56f, 0.33f, 0.84f, 0.50f, 0.84f, 0.50f, 0.56f, 0.67f,
)

@Composable
fun PlayPauseIcon(playing: Boolean, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val morph by animateFloatAsState(if (playing) 0f else 1f, spring(dampingRatio = 1f, stiffness = 520f), label = "playPause")
    val path = remember { Path() }
    Canvas(modifier.size(size)) {
        val side = this.size.minDimension
        path.rewind()
        for (quad in 0 until 2) {
            for (point in 0 until 4) {
                val i = (quad * 4 + point) * 2
                val x = lerp(PauseShape[i], PlayShape[i], morph) * side
                val y = lerp(PauseShape[i + 1], PlayShape[i + 1], morph) * side
                if (point == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        drawPath(path, color)
        drawPath(path, color, style = Stroke(width = side * 0.07f, join = StrokeJoin.Round))
    }
}

@Composable
fun HeartButton(liked: Boolean, onToggle: () -> Unit, tint: Color, likedTint: Color, modifier: Modifier = Modifier) {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(liked) {
        if (liked) {
            scale.snapTo(0.6f)
            scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f))
        }
    }
    Box(
        modifier.size(48.dp).pressable(scale = 0.85f, haptic = true, label = if (liked) tr("Ne plus aimer", "Unlike") else tr("J'aime", "Like"), onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        AmIcon(
            icon = if (liked) AmIcons.HeartFilled else AmIcons.Heart,
            tint = if (liked) likedTint else tint,
            size = 26.dp,
            modifier = Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        )
    }
}

@Composable
fun ThinSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onRelease: (Float) -> Unit = {},
    isProgress: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf(value) }
    var lastDetent by remember { mutableIntStateOf((value * 10f).toInt().coerceIn(0, 10)) }
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onRelease)
    val thickness by animateDpAsState(
        targetValue = when {
            dragging && isProgress -> 14.dp
            dragging -> 12.dp
            else -> 5.dp
        },
        animationSpec = spring(dampingRatio = if (isProgress) 0.72f else 0.86f, stiffness = 480f),
        label = "thickness",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (dragging && isProgress) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
        label = "glowAlpha",
    )
    val fill by animateColorAsState(if (dragging) Color.White else Color(0xD9FFFFFF), label = "fill")
    val shown = if (dragging) local else value.coerceIn(0f, 1f)
    val electricOrange = Color(0xFFFF6B00)
    val electricHighlight = Color(0xFFFFA85C)

    Canvas(
        modifier.fillMaxWidth().height(36.dp).pointerInput(isProgress) {
            awaitEachGesture {
                val down = awaitFirstDown()
                dragging = true
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                local = (down.position.x / size.width).coerceIn(0f, 1f)
                lastDetent = (local * 10f).toInt().coerceIn(0, 10)
                change(local)
                drag(down.id) { event ->
                    val next = (event.position.x / size.width).coerceIn(0f, 1f)
                    if (isProgress) {
                        val bucket = (next * 10f).toInt().coerceIn(0, 10)
                        if (bucket != lastDetent) {
                            lastDetent = bucket
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                    local = next
                    change(local)
                    event.consume()
                }
                dragging = false
                release(local)
            }
        },
    ) {
        val height = thickness.toPx()
        val top = (size.height - height) / 2f
        val radius = CornerRadius(height / 2f)
        val fillWidth = (size.width * shown).coerceAtLeast(height)
        drawRoundRect(Color(0x38FFFFFF), Offset(0f, top), Size(size.width, height), radius)
        if (isProgress) {
            if (glowAlpha > 0.01f) {
                val glowPad = 5.dp.toPx() * glowAlpha
                drawRoundRect(
                    color = electricOrange.copy(alpha = 0.34f * glowAlpha),
                    topLeft = Offset(-glowPad * 0.25f, top - glowPad),
                    size = Size((fillWidth + glowPad * 0.5f).coerceAtMost(size.width + glowPad), height + glowPad * 2f),
                    cornerRadius = CornerRadius((height + glowPad * 2f) / 2f),
                )
            }
            val progressBrush = Brush.horizontalGradient(
                colors = if (dragging) {
                    listOf(electricOrange, electricHighlight, Color.White)
                } else {
                    listOf(electricOrange.copy(alpha = 0.90f), Color(0xFFFF8C3A), Color(0xF0FFFFFF))
                },
                startX = 0f,
                endX = fillWidth.coerceAtLeast(1f),
            )
            drawRoundRect(progressBrush, Offset(0f, top), Size(fillWidth, height), radius)
        } else {
            drawRoundRect(fill, Offset(0f, top), Size(fillWidth, height), radius)
        }
    }
}

const val DeckStyleCover = 0
const val DeckStyleVinyl = 1
const val DeckStyleCd = 2
const val DeckStyleCassette = 3
private const val DeckStyleCount = 4

fun deckStyleLabel(style: Int): String = when (style.mod(DeckStyleCount)) {
    DeckStyleVinyl -> tr("Vinyle", "Vinyl")
    DeckStyleCd -> "CD"
    DeckStyleCassette -> "Cassette"
    else -> tr("Pochette", "Cover")
}

@Composable
fun rememberDeckStyle(): Pair<Int, (Int) -> Unit> {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var style by remember { mutableIntStateOf(prefs.getInt("deckStyle", DeckStyleCover).coerceIn(0, DeckStyleCount - 1)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
            if (key == "deckStyle") {
                style = sp.getInt("deckStyle", DeckStyleCover).coerceIn(0, DeckStyleCount - 1)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val setStyle: (Int) -> Unit = { next ->
        val clamped = next.mod(DeckStyleCount)
        style = clamped
        prefs.edit { putInt("deckStyle", clamped) }
    }
    return style to setStyle
}

@Composable
fun rememberLowPerfPref(): Boolean {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var lowPerf by remember { mutableStateOf(prefs.getBoolean("lowPerfMode", false)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
            if (key == "lowPerfMode") {
                lowPerf = sp.getBoolean("lowPerfMode", false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return lowPerf
}

@Composable
private fun rememberDeckRotation(active: Boolean, degreesPerSecond: Float): Float {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, degreesPerSecond) {
        if (!active) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val deltaSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    angle = (angle + deltaSec * degreesPerSecond) % 360f
                }
                lastNanos = now
            }
        }
    }
    return angle
}

@Composable
fun DeckStylePill(
    style: Int,
    onCycle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(Color(0x99121216))
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x22FFFFFF))),
                shape = CircleShape,
            )
            .pressable(scale = 0.92f, haptic = false, label = deckStyleLabel(style)) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onCycle()
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (style == DeckStyleCover) Color(0xB3FFFFFF) else Color(0xFFFF6B00)),
        )
        AmText(
            text = deckStyleLabel(style),
            style = AmTheme.type.footnote.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
        )
    }
}

/**
 * #8 Deck Switcher artwork supporting 4 tactile GPU-friendly deck styles:
 * 0 = Glass Cover, 1 = Spinning Vinyl, 2 = Holographic CD, 3 = Retro Cassette.
 */
@Composable
fun DeckArtwork(
    thumbnailUrl: String?,
    title: String,
    artists: String,
    playing: Boolean,
    modifier: Modifier = Modifier,
    style: Int? = null,
    lowPerfMode: Boolean? = null,
    showTogglePill: Boolean = true,
    onStyleChange: ((Int) -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val (storedStyle, setStoredStyle) = rememberDeckStyle()
    val storedLowPerf = rememberLowPerfPref()
    val activeStyle = (style ?: storedStyle).mod(DeckStyleCount)
    val effectiveLowPerf = lowPerfMode ?: storedLowPerf
    val cycleStyle: () -> Unit = {
        val next = (activeStyle + 1) % DeckStyleCount
        if (onStyleChange != null) onStyleChange(next) else setStoredStyle(next)
    }
    val spinning = playing && !effectiveLowPerf
    val vinylAngle = rememberDeckRotation(active = spinning && activeStyle == DeckStyleVinyl, degreesPerSecond = 26f)
    val cdAngle = rememberDeckRotation(active = spinning && activeStyle == DeckStyleCd, degreesPerSecond = 44f)
    val reelAngle = rememberDeckRotation(active = spinning && activeStyle == DeckStyleCassette, degreesPerSecond = 62f)
    val armAngle by animateFloatAsState(
        targetValue = if (playing) 22f else 6f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 200f),
        label = "tonearm",
    )

    Box(
        modifier = modifier.pointerInput(activeStyle, onStyleChange) {
            detectTapGestures(
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    cycleStyle()
                },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        when (activeStyle) {
            DeckStyleVinyl -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = vinylAngle }) {
                        val r = size.minDimension / 2f
                        val c = center
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFF1C1C20), Color(0xFF0A0A0D), Color(0xFF18181D), Color(0xFF070709)),
                                center = c,
                                radius = r,
                            ),
                            radius = r,
                            center = c,
                        )
                        // Subtle vinyl specular sheen wedges
                        drawCircle(
                            brush = Brush.sweepGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color(0x28FFFFFF),
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color(0x22FFFFFF),
                                    Color.Transparent,
                                ),
                                center = c,
                            ),
                            radius = r * 0.98f,
                            center = c,
                        )
                        // Concentric grooves
                        for (i in 1..11) {
                            val gr = r * (0.48f + i * 0.043f)
                            drawCircle(
                                color = if (i % 3 == 0) Color(0x26FFFFFF) else Color(0x14FFFFFF),
                                radius = gr,
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }
                        // Rim highlight
                        drawCircle(Color(0x40FFFFFF), radius = r - 1.dp.toPx(), center = c, style = Stroke(1.2.dp.toPx()))
                    }
                    // Rotating circular center artwork label
                    Box(
                        Modifier
                            .fillMaxSize(0.44f)
                            .graphicsLayer { rotationZ = vinylAngle }
                            .clip(CircleShape)
                            .border(2.dp, Color(0xFFFF6B00), CircleShape),
                    ) {
                        Cover(thumbnailUrl, Modifier.fillMaxSize(), corner = 0.dp, requestSize = 544)
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF0A0A0D))
                                .border(1.5.dp, Color(0x88FFFFFF), CircleShape),
                        )
                    }
                    // Sleek tonearm indicator
                    Canvas(Modifier.fillMaxSize()) {
                        val pivot = Offset(size.width * 0.88f, size.height * 0.14f)
                        val armLen = size.minDimension * 0.44f
                        rotate(degrees = armAngle, pivot = pivot) {
                            drawLine(
                                color = Color(0xFFDDE1E7),
                                start = pivot,
                                end = Offset(pivot.x - armLen * 0.18f, pivot.y + armLen),
                                strokeWidth = 4.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            drawRoundRect(
                                color = Color(0xFFFF6B00),
                                topLeft = Offset(pivot.x - armLen * 0.18f - 6.dp.toPx(), pivot.y + armLen - 8.dp.toPx()),
                                size = Size(12.dp.toPx(), 18.dp.toPx()),
                                cornerRadius = CornerRadius(3.dp.toPx()),
                            )
                        }
                        drawCircle(Color(0xFF2B2B32), radius = 12.dp.toPx(), center = pivot)
                        drawCircle(Color(0xFFDDE1E7), radius = 6.dp.toPx(), center = pivot)
                    }
                }
            }

            DeckStyleCd -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .fillMaxSize(0.94f)
                            .graphicsLayer { rotationZ = cdAngle }
                            .clip(CircleShape),
                    ) {
                        Cover(thumbnailUrl, Modifier.fillMaxSize(), corner = 0.dp, requestSize = 544)
                        Canvas(Modifier.fillMaxSize()) {
                            val r = size.minDimension / 2f
                            drawCircle(
                                brush = Brush.sweepGradient(
                                    colors = listOf(
                                        Color(0x36FFFFFF),
                                        Color(0x2800E5FF),
                                        Color(0x32FF6B00),
                                        Color(0x22FFFFFF),
                                        Color(0x30A855F7),
                                        Color(0x2400FFA3),
                                        Color(0x36FFFFFF),
                                    ),
                                    center = center,
                                ),
                                radius = r,
                            )
                            // Outer glass rim
                            drawCircle(Color(0x99FFFFFF), radius = r - 1.5.dp.toPx(), style = Stroke(2.dp.toPx()))
                            // Inner holographic polycarbonate ring
                            drawCircle(Color(0xCCFFFFFF), radius = r * 0.25f, style = Stroke(10.dp.toPx()))
                            drawCircle(Color(0xFF101014), radius = r * 0.14f)
                            drawCircle(Color(0x66FFFFFF), radius = r * 0.14f, style = Stroke(1.5.dp.toPx()))
                        }
                    }
                }
            }

            DeckStyleCassette -> {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.48f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(listOf(Color(0xFF232229), Color(0xFF121216))),
                        )
                        .border(
                            width = 1.2.dp,
                            brush = Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x22FF6B00))),
                            shape = RoundedCornerShape(18.dp),
                        )
                        .padding(14.dp),
                ) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                        // Top label strip with mini art + title
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.verticalGradient(listOf(Color(0xFFF6F2EA), Color(0xFFE7DFD2))),
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Cover(thumbnailUrl, Modifier.size(44.dp), corner = 6.dp, requestSize = 160)
                            Column(Modifier.weight(1f)) {
                                AmText(
                                    text = title.ifBlank { "RMusic" },
                                    style = AmTheme.type.body.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                                    color = Color(0xFF141418),
                                    maxLines = 1,
                                )
                                AmText(
                                    text = artists,
                                    style = AmTheme.type.footnote.copy(fontSize = 11.sp),
                                    color = Color(0xFF4F4B45),
                                    maxLines = 1,
                                )
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0xFFFF6B00)))
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Tape window with dual spinning reels
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(62.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0A0A0D))
                                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(10.dp)),
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val cy = size.height / 2f
                                val leftC = Offset(size.width * 0.25f, cy)
                                val rightC = Offset(size.width * 0.75f, cy)
                                val reelR = size.height * 0.34f
                                // Magnetic tape ribbon connecting reels
                                drawLine(
                                    color = Color(0xFF3A281E),
                                    start = Offset(leftC.x, cy + reelR * 0.85f),
                                    end = Offset(rightC.x, cy + reelR * 0.85f),
                                    strokeWidth = 3.dp.toPx(),
                                )
                                listOf(leftC, rightC).forEach { c ->
                                    drawCircle(Color(0xFF2E2119), radius = reelR * 1.18f, center = c)
                                    drawCircle(Color(0xFFDADDE2), radius = reelR, center = c, style = Stroke(2.dp.toPx()))
                                    rotate(degrees = reelAngle, pivot = c) {
                                        for (spoke in 0 until 6) {
                                            val rad = (spoke * 60.0) * PI / 180.0
                                            val start = Offset(
                                                c.x + (reelR * 0.30f) * cos(rad).toFloat(),
                                                c.y + (reelR * 0.30f) * sin(rad).toFloat(),
                                            )
                                            val end = Offset(
                                                c.x + (reelR * 0.90f) * cos(rad).toFloat(),
                                                c.y + (reelR * 0.90f) * sin(rad).toFloat(),
                                            )
                                            drawLine(Color(0xFFFFFFFF), start, end, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                        }
                                    }
                                    drawCircle(Color(0xFF0A0A0D), radius = reelR * 0.32f, center = c)
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(listOf(Color(0x55FFFFFF), Color(0x0DFFFFFF), Color(0x33FF6B00))),
                            shape = RoundedCornerShape(18.dp),
                        ),
                ) {
                    Cover(thumbnailUrl, Modifier.fillMaxSize(), corner = 0.dp, requestSize = 160)
                    Cover(thumbnailUrl, Modifier.fillMaxSize(), corner = 0.dp, requestSize = 1080, placeholder = false)
                }
            }
        }

        if (showTogglePill) {
            DeckStylePill(
                style = activeStyle,
                onCycle = cycleStyle,
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            )
        }
    }
}

@Composable
fun rememberSystemVolume(): Pair<State<Float>, (Float) -> Unit> {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val volume = remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                volume.floatValue = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val set: (Float) -> Unit = { fraction ->
        volume.floatValue = fraction
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (fraction * max).roundToInt(), 0)
    }
    return volume to set
}

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
