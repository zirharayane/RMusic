package app.ammusic.ui.components

import app.ammusic.youtube.tr

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import app.ammusic.data.UserSettings
import app.ammusic.playback.PlayerState
import app.ammusic.ui.player.PlayPauseIcon
import app.ammusic.ui.player.PlayerSheetState
import app.ammusic.ui.theme.AmTheme

enum class Tab(private val fr: String, private val en: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home("Accueil", "Home", AmIcons.Home, AmIcons.HomeFilled),
    Search("Recherche", "Search", AmIcons.Search, AmIcons.SearchBold),
    Library("Bibliothèque", "Library", AmIcons.Library, AmIcons.LibraryFilled),
    ;

    val label: String get() = tr(fr, en)
}

private val TabBarHeight = 64.dp
private val MiniPlayerHeight = 56.dp
private val Gap = 8.dp

val FloatingBarsHeight = TabBarHeight + Gap + MiniPlayerHeight + 24.dp

@Composable
fun FloatingBars(
    current: Tab,
    onSelect: (Tab) -> Unit,
    collapsed: Boolean,
    onExpand: () -> Unit,
    player: PlayerState,
    sheet: PlayerSheetState,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onPrevious: () -> Unit = {},
) {
    val hasTrack = player.track != null
    val folded = collapsed && hasTrack
    val progress = animateFloatAsState(
        targetValue = if (folded) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 300f),
        label = "bars",
    )
    val presence = animateFloatAsState(
        targetValue = if (hasTrack) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 260f),
        label = "miniPresence",
    )
    Layout(
        content = {
            TabBar(current, onSelect, folded, { progress.value }, onExpand)
            if (hasTrack || presence.value > 0.01f) {
                Box(
                    Modifier.graphicsLayer {
                        val shown = presence.value.coerceIn(0f, 1f)
                        alpha = shown
                        scaleX = 0.94f + 0.06f * presence.value
                        scaleY = scaleX
                    },
                ) {
                    MiniPlayer(player, sheet, onTogglePlay, onNext, onPrevious)
                }
            }
        },
        modifier = modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    ) { measurables, constraints ->
        val t = progress.value.coerceIn(0f, 1f)
        val width = constraints.maxWidth
        val tabHeight = TabBarHeight.roundToPx()
        val miniHeight = MiniPlayerHeight.roundToPx()
        val gap = Gap.roundToPx()

        val tabW = lerp(width, miniHeight, t)
        val tabH = lerp(tabHeight, miniHeight, t)
        val miniX = lerp(0, miniHeight + gap, t)
        val miniSpace = ((gap + miniHeight) * presence.value.coerceAtLeast(0f)).roundToInt()
        val height = lerp(tabHeight + miniSpace, miniHeight, t)

        val tab = measurables[0].measure(Constraints.fixed(tabW, tabH))
        val mini = measurables.getOrNull(1)?.measure(Constraints.fixed(width - miniX, miniHeight))
        layout(width, height) {
            mini?.place(miniX, 0)
            tab.place(0, height - tabH)
        }
    }
}

@Composable
private fun TabBar(
    current: Tab,
    onSelect: (Tab) -> Unit,
    collapsed: Boolean,
    progress: () -> Float,
    onExpand: () -> Unit,
) {
    val colors = AmTheme.colors
    val settings by UserSettings.state.collectAsState()
    val position = animateFloatAsState(
        targetValue = current.ordinal.toFloat(),
        animationSpec = if (settings.lowPerfMode) {
            spring(dampingRatio = 1f, stiffness = 620f)
        } else {
            spring(dampingRatio = 0.68f, stiffness = 380f)
        },
        label = "tabPill",
    )
    val pillColor = colors.text.copy(alpha = 0.085f)
    val count = Tab.entries.size
    val targetIndex = current.ordinal.toFloat()
    Box(Modifier.fillMaxSize().barShadow().glass(CircleShape)) {
        Row(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - progress() * 2.2f).coerceIn(0f, 1f) }
                .drawBehind {
                    val cell = size.width / count
                    val pad = 4.dp.toPx()
                    val pos = position.value
                    val stretch = if (settings.lowPerfMode) 0f else abs(targetIndex - pos).coerceIn(0f, 1f)
                    val extraW = cell * 0.16f * stretch
                    val squishY = 2.dp.toPx() * stretch
                    val left = (pos * cell + pad - extraW / 2f).coerceAtLeast(pad)
                    val maxRight = size.width - pad
                    val right = (left + (cell - 2 * pad) + extraW).coerceAtMost(maxRight)
                    drawRoundRect(
                        color = pillColor,
                        topLeft = Offset(left, pad + squishY),
                        size = Size((right - left).coerceAtLeast(0f), size.height - 2 * (pad + squishY)),
                        cornerRadius = CornerRadius(28.dp.toPx()),
                    )
                },
        ) {
            Tab.entries.forEach { tab ->
                val tint by animateColorAsState(
                    targetValue = if (tab == current) colors.accent else colors.textSecondary,
                    animationSpec = spring(stiffness = 400f),
                    label = "tabTint",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pressable(scale = 0.9f, haptic = true, label = tab.label) { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    AmIcon(if (tab == current) tab.selectedIcon else tab.icon, tint = tint)
                    Spacer(Modifier.height(4.dp))
                    AmText(tab.label, style = AmTheme.type.caption, color = tint, maxLines = 1)
                }
            }
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = ((progress() - 0.55f) * 2.2f).coerceIn(0f, 1f) },
            contentAlignment = Alignment.Center,
        ) {
            AmIcon(current.selectedIcon, tint = colors.accent)
        }
        if (collapsed) {
            Box(Modifier.fillMaxSize().pressable(scale = 0.9f, haptic = true, label = tr("Afficher les onglets", "Show tabs"), onClick = onExpand))
        }
    }
}

@Composable
private fun MiniPlayer(
    player: PlayerState,
    sheet: PlayerSheetState,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    val colors = AmTheme.colors
    val settings by UserSettings.state.collectAsState()
    val track = player.track
    val active = player.isPlaying || player.isLoading
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val skipThresholdPx = remember(density) { with(density) { 68.dp.toPx() } }
    val maxSwipePx = remember(density) { with(density) { 96.dp.toPx() } }
    val swipeOffset = remember { Animatable(0f) }
    var triggeredHaptic by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { sheet.miniBounds = it.boundsInRoot() }
            .graphicsLayer {
                val dx = swipeOffset.value
                translationX = dx
                if (!settings.lowPerfMode && abs(dx) > 0.5f) {
                    val norm = (abs(dx) / maxSwipePx).coerceIn(0f, 1f)
                    scaleX = 1f - 0.025f * norm
                    scaleY = 1f - 0.015f * norm
                }
            }
            .barShadow()
            .glass(CircleShape)
            .draggable(
                state = rememberDraggableState { sheet.dragBy(-it) },
                orientation = Orientation.Vertical,
                enabled = track != null,
                onDragStopped = { sheet.settle(-it) },
            )
            .draggable(
                state = rememberDraggableState { delta ->
                    val next = (swipeOffset.value + delta * 0.72f).coerceIn(-maxSwipePx, maxSwipePx)
                    scope.launch { swipeOffset.snapTo(next) }
                    val over = abs(next) >= skipThresholdPx
                    if (over && !triggeredHaptic) {
                        triggeredHaptic = true
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    } else if (!over && triggeredHaptic) {
                        triggeredHaptic = false
                    }
                },
                orientation = Orientation.Horizontal,
                enabled = track != null,
                onDragStopped = { velocity ->
                    val dx = swipeOffset.value
                    val fastLeft = velocity < -900f && dx < -18f
                    val fastRight = velocity > 900f && dx > 18f
                    when {
                        dx <= -skipThresholdPx || fastLeft -> {
                            if (!triggeredHaptic) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            onNext()
                        }
                        dx >= skipThresholdPx || fastRight -> {
                            if (!triggeredHaptic) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            onPrevious()
                        }
                    }
                    triggeredHaptic = false
                    scope.launch {
                        swipeOffset.animateTo(
                            targetValue = 0f,
                            animationSpec = if (settings.lowPerfMode) {
                                spring(dampingRatio = 1f, stiffness = 520f)
                            } else {
                                spring(dampingRatio = 0.62f, stiffness = 420f)
                            },
                        )
                    }
                },
            )
            .pressable(scale = 0.985f, label = tr("Ouvrir le lecteur", "Open player")) { if (track != null) sheet.expand() }
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(
            url = track?.thumbnail,
            modifier = Modifier
                .size(40.dp)
                .onGloballyPositioned { sheet.miniArtBounds = it.boundsInRoot() }
                .graphicsLayer { alpha = if (sheet.progress.value > 0f) 0f else 1f },
            requestSize = 160,
            circle = true,
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            AmText(track?.title ?: tr("Aucune lecture en cours", "Nothing playing"), style = AmTheme.type.subhead, maxLines = 1)
            val subtitle = when {
                track == null -> tr("Choisissez un titre", "Pick a song")
                player.failed -> tr("Lecture impossible, nouvel essai…", "Playback failed, retrying…")
                player.isLoading -> tr("Chargement…", "Loading…")
                else -> track.artists
            }
            AmText(subtitle, style = AmTheme.type.footnote, color = colors.textSecondary, maxLines = 1)
        }
        if (track != null) {
            Box(
                Modifier.size(48.dp).pressable(scale = 0.85f, haptic = true, label = if (active) "Pause" else tr("Lecture", "Play"), onClick = onTogglePlay),
                contentAlignment = Alignment.Center,
            ) {
                PlayPauseIcon(playing = active, color = colors.text, size = 26.dp)
            }
            IconButton(
                icon = AmIcons.Next,
                label = tr("Titre suivant", "Next song"),
                onClick = onNext,
                tint = if (player.hasNext) colors.text else colors.textTertiary,
            )
        }
    }
}

@Composable
private fun Modifier.barShadow(): Modifier {
    val dark = AmTheme.colors.isDark
    val settings by UserSettings.state.collectAsState()
    return shadow(
        elevation = when {
            settings.lowPerfMode -> 4.dp
            dark -> 10.dp
            else -> 18.dp
        },
        shape = CircleShape,
        ambientColor = Color.Black.copy(alpha = if (dark) 0.3f else 0.12f),
        spotColor = Color.Black.copy(alpha = if (dark) 0.4f else 0.18f),
    )
}
