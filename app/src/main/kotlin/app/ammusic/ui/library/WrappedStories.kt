package app.ammusic.ui.library

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import app.ammusic.R
import app.ammusic.data.library.PlayRow
import app.ammusic.ui.components.AmIcon
import app.ammusic.ui.components.AmIcons
import app.ammusic.ui.components.AmText
import app.ammusic.ui.components.Cover
import app.ammusic.ui.components.IconButton
import app.ammusic.ui.components.RowCoverSize
import app.ammusic.ui.components.TileCoverSize
import app.ammusic.ui.components.pressable
import app.ammusic.ui.player.PlayerBackdrop
import app.ammusic.ui.player.rememberPlayerColors
import app.ammusic.ui.theme.AmTheme
import app.ammusic.youtube.model.YtTrack
import app.ammusic.youtube.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import kotlin.math.roundToInt

private const val SlideCount = 6
private const val SlideDurationMs = 6_500f

private data class TimePersona(
    val title: String,
    val subtitle: String,
    val peakHour: Int,
)

private data class MusicArchetype(
    val title: String,
    val description: String,
    val rarity: String,
    val accent: Color,
)

private data class WrappedInsights(
    val hourlyCounts: IntArray,
    val timePersona: TimePersona,
    val archetype: MusicArchetype,
    val topArtistSharePct: Int,
    val funEquivalent: String,
    val totalPlays: Int,
    val uniqueTracks: Int,
    val uniqueArtists: Int,
)

private fun computeInsights(recap: Recap, plays: List<PlayRow>, period: RecapPeriod): WrappedInsights {
    val totalPlays = recap.tracks.sumOf { it.plays }.coerceAtLeast(1)
    val uniqueTracks = recap.tracks.size
    val uniqueArtists = recap.artists.size

    val topArtistPlays = recap.artists.firstOrNull()?.plays ?: 0
    val topArtistSharePct = ((topArtistPlays * 100f) / totalPlays).roundToInt().coerceIn(0, 100)

    val days = recap.minutes / 1440f
    val movies = (recap.minutes / 110f).roundToInt()
    val funEquivalent = when {
        recap.minutes >= 1440 -> tr("≈ ${"%.1f".format(days)} jours non-stop", "≈ ${"%.1f".format(days)} days nonstop")
        recap.minutes >= 220 -> tr("≈ $movies films complets", "≈ $movies full movies")
        recap.minutes >= 60 -> tr("≈ ${recap.minutes / 60} h de pur son", "≈ ${recap.minutes / 60} hrs of pure sound")
        else -> tr("${recap.minutes} min de vibes", "${recap.minutes} min of pure vibes")
    }

    val periodCutoff = if (period == RecapPeriod.All) 0L else {
        Calendar.getInstance().apply {
            if (period == RecapPeriod.Year) set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val hourly = IntArray(24)
    val cal = Calendar.getInstance()
    plays.asSequence().filter { it.startedAt >= periodCutoff }.forEach { row ->
        cal.timeInMillis = row.startedAt
        val h = cal.get(Calendar.HOUR_OF_DAY)
        if (h in 0..23) hourly[h]++
    }

    val peakHour = hourly.indices.maxByOrNull { hourly[it] } ?: 21
    val nightPlays = listOf(22, 23, 0, 1, 2, 3, 4).sumOf { hourly[it] }
    val morningPlays = (5..10).sumOf { hourly[it] }
    val dayPlays = (11..16).sumOf { hourly[it] }
    val eveningPlays = (17..21).sumOf { hourly[it] }
    val totalTimed = (nightPlays + morningPlays + dayPlays + eveningPlays).coerceAtLeast(1)

    val timePersona = when {
        nightPlays >= morningPlays && nightPlays >= dayPlays && nightPlays >= eveningPlays -> TimePersona(
            title = tr("Oiseau de nuit", "Night Owl"),
            subtitle = tr("Pic à ${peakHour}h · la musique s'allume quand la ville dort.", "Peaks at ${peakHour}:00 · your speakers wake when the city sleeps."),
            peakHour = peakHour,
        )
        morningPlays >= dayPlays && morningPlays >= eveningPlays -> TimePersona(
            title = tr("Lève-tôt", "Early Bird"),
            subtitle = tr("Pic à ${peakHour}h · tu lances la journée avant tout le monde.", "Peaks at ${peakHour}:00 · you soundtrack the sunrise."),
            peakHour = peakHour,
        )
        eveningPlays >= dayPlays -> TimePersona(
            title = tr("Golden Hour", "Sunset Cruiser"),
            subtitle = tr("Pic à ${peakHour}h · la bande-son parfaite de la fin de journée.", "Peaks at ${peakHour}:00 · prime golden-hour rotation."),
            peakHour = peakHour,
        )
        else -> TimePersona(
            title = tr("Pilote de jour", "Day Cruiser"),
            subtitle = tr("Pic à ${peakHour}h · toujours dans le flow au cœur de la journée.", "Peaks at ${peakHour}:00 · steady energy all afternoon."),
            peakHour = peakHour,
        )
    }

    val repeatRatio = totalPlays.toFloat() / uniqueTracks.coerceAtLeast(1).toFloat()
    val lateNightRatio = nightPlays.toFloat() / totalTimed.toFloat()
    val artistDiversity = uniqueArtists.toFloat() / uniqueTracks.coerceAtLeast(1).toFloat()

    val archetype = when {
        lateNightRatio >= 0.38f -> MusicArchetype(
            title = tr("Pilote de minuit", "Midnight Driver"),
            description = tr(
                "${(lateNightRatio * 100).roundToInt()}% de tes écoutes tombent entre 22h et 5h. Ambiance néons et route vide.",
                "${(lateNightRatio * 100).roundToInt()}% of your plays happen between 10 PM and 5 AM. Neon lights and open roads.",
            ),
            rarity = tr("TOP 6%", "TOP 6%"),
            accent = Color(0xFF0EA5E9),
        )
        repeatRatio >= 4.0f -> MusicArchetype(
            title = tr("Récidiviste", "Repeat Offender"),
            description = tr(
                "${"%.1f".format(repeatRatio)}× par titre en moyenne. Quand tu aimes un son, tu l'uses jusqu'à la corde.",
                "${"%.1f".format(repeatRatio)}× per song on average. When a track hits, it lives on loop.",
            ),
            rarity = tr("TOP 4%", "TOP 4%"),
            accent = Color(0xFFFF6B00),
        )
        artistDiversity >= 0.65f && uniqueArtists >= 5 -> MusicArchetype(
            title = tr("Chineur de pépites", "Crate Digger"),
            description = tr(
                "$uniqueArtists artistes uniques explorés. Tu préfères découvrir que tourner en rond.",
                "$uniqueArtists unique artists explored. Always hunting for the next cut.",
            ),
            rarity = tr("TOP 9%", "TOP 9%"),
            accent = Color(0xFF10B981),
        )
        else -> MusicArchetype(
            title = tr("Grosse rotation", "Heavy Rotation"),
            description = tr(
                "$totalPlays écoutes bien ciblées. Un équilibre parfait entre classiques et nouveautés.",
                "$totalPlays dialed-in plays. A tight balance between anthems and fresh finds.",
            ),
            rarity = tr("TOP 12%", "TOP 12%"),
            accent = Color(0xFFA855F7),
        )
    }

    return WrappedInsights(
        hourlyCounts = hourly,
        timePersona = timePersona,
        archetype = archetype,
        topArtistSharePct = topArtistSharePct,
        funEquivalent = funEquivalent,
        totalPlays = totalPlays,
        uniqueTracks = uniqueTracks,
        uniqueArtists = uniqueArtists,
    )
}

@Composable
fun WrappedStories(
    recap: Recap,
    plays: List<PlayRow>,
    period: RecapPeriod,
    onPlayTrack: (YtTrack) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val insights = remember(recap, plays, period) { computeInsights(recap, plays, period) }
    var slideIndex by remember { mutableIntStateOf(0) }
    var slideProgress by remember { mutableFloatStateOf(0f) }
    var paused by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    val activeCover = when (slideIndex) {
        1 -> recap.tracks.firstOrNull()?.track?.thumbnail
        2 -> recap.artists.firstOrNull()?.cover
        else -> recap.tracks.firstOrNull()?.track?.thumbnail
    }
    val palette = rememberPlayerColors(activeCover, stiffness = 45f)

    // Auto-advance timer driven by frame clock so pausing is instant and smooth.
    LaunchedEffect(slideIndex, paused) {
        if (paused) return@LaunchedEffect
        var lastNanos = 0L
        while (slideProgress < 1f) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val deltaMs = (now - lastNanos) / 1_000_000f
                    slideProgress = (slideProgress + deltaMs / SlideDurationMs).coerceAtMost(1f)
                }
                lastNanos = now
            }
        }
        if (slideIndex < SlideCount - 1) {
            slideIndex++
            slideProgress = 0f
        }
    }

    fun goNext() {
        if (slideIndex < SlideCount - 1) {
            slideIndex++
            slideProgress = 0f
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else {
            onClose()
        }
    }

    fun goPrev() {
        if (slideIndex > 0) {
            slideIndex--
            slideProgress = 0f
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else {
            slideProgress = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060608)),
    ) {
        PlayerBackdrop(palette, Modifier.fillMaxSize())
        // Deep vignette & subtle ambient glow for crisp contrast
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xAA000000),
                            Color(0x55000000),
                            Color(0xCC000000),
                        ),
                    ),
                ),
        )

        // Gesture layer behind interactive buttons
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(slideIndex) {
                    detectTapGestures(
                        onPress = {
                            paused = true
                            tryAwaitRelease()
                            paused = false
                        },
                        onTap = { offset ->
                            if (offset.x < size.width * 0.35f) goPrev() else goNext()
                        },
                    )
                }
                .pointerInput(slideIndex) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccum = 0f },
                        onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                        onDragEnd = {
                            if (dragAccum < -90f) goNext()
                            else if (dragAccum > 90f) goPrev()
                            dragAccum = 0f
                        },
                        onDragCancel = { dragAccum = 0f },
                    )
                },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            // Top Progress Bar Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                repeat(SlideCount) { idx ->
                    val fill = when {
                        idx < slideIndex -> 1f
                        idx == slideIndex -> slideProgress
                        else -> 0f
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(Color(0x44FFFFFF)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fill.coerceIn(0f, 1f))
                                .clip(CircleShape)
                                .background(Color.White),
                        )
                    }
                }
            }

            // Header bar with branding + close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF6B00)),
                    )
                    AmText(
                        text = tr("RMUSIC WRAPPED", "RMUSIC WRAPPED"),
                        style = AmTheme.type.caption.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.14.em,
                        ),
                        color = Color(0xE6FFFFFF),
                    )
                    if (paused) {
                        AmText(
                            text = tr("· EN PAUSE", "· PAUSED"),
                            style = AmTheme.type.caption.copy(letterSpacing = 0.1.em),
                            color = Color(0x99FFFFFF),
                        )
                    }
                }
                IconButton(
                    icon = AmIcons.Close,
                    label = tr("Fermer", "Close"),
                    onClick = onClose,
                    tint = Color.White,
                    iconSize = 20.dp,
                )
            }

            // Main Slide Content
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = slideIndex,
                    transitionSpec = {
                        val forward = targetState >= initialState
                        (fadeIn(tween(280)) +
                            scaleIn(initialScale = 0.94f, animationSpec = tween(320)) +
                            slideInHorizontally(tween(300)) { if (forward) it / 5 else -it / 5 })
                            .togetherWith(
                                fadeOut(tween(180)) +
                                    slideOutHorizontally(tween(240)) { if (forward) -it / 6 else it / 6 },
                            )
                    },
                    label = "wrappedSlide",
                ) { idx ->
                    when (idx) {
                        0 -> SlideTotalTime(recap, insights, period)
                        1 -> SlideTopTrack(recap.tracks.firstOrNull(), onPlay = {
                            recap.tracks.firstOrNull()?.track?.let {
                                onPlayTrack(it)
                                onClose()
                            }
                        })
                        2 -> SlideTopArtist(recap.artists.firstOrNull(), insights.topArtistSharePct)
                        3 -> SlideListeningClock(insights)
                        4 -> SlideArchetype(insights)
                        else -> SlideShareSummary(
                            recap = recap,
                            insights = insights,
                            sharing = sharing,
                            onShare = {
                                if (!sharing) {
                                    sharing = true
                                    scope.launch {
                                        try {
                                            val bmp = renderWrappedCard(context, recap, insights)
                                            shareWrappedCard(context, bmp)
                                        } finally {
                                            sharing = false
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }

            // Bottom subtle hint
            AmText(
                text = if (slideIndex == SlideCount - 1) {
                    tr("Appuie sur Partager pour sauvegarder ta carte", "Tap Share to post your Wrapped card")
                } else {
                    tr("Appuie gauche/droite · Maintiens pour mettre en pause", "Tap left/right · Hold to pause")
                },
                style = AmTheme.type.caption,
                color = Color(0x88FFFFFF),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun SlideTotalTime(recap: Recap, insights: WrappedInsights, period: RecapPeriod) {
    val counter = remember { Animatable(0f) }
    LaunchedEffect(recap.minutes) {
        counter.snapTo(0f)
        counter.animateTo(recap.minutes.toFloat(), tween(1_200, easing = FastOutSlowInEasing))
    }
    val periodText = when (period) {
        RecapPeriod.Month -> tr("ce mois-ci", "this month")
        RecapPeriod.Year -> tr("cette année", "this year")
        RecapPeriod.All -> tr("depuis le début", "all time")
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AmText(
            text = tr("TON TEMPS D'ÉCOUTE", "YOUR LISTENING TIME"),
            style = AmTheme.type.caption.copy(letterSpacing = 0.16.em, fontWeight = FontWeight.Bold),
            color = Color(0xFFFF8533),
        )
        Spacer(Modifier.height(14.dp))
        AmText(
            text = "%,d".format(counter.value.toInt()).replace(',', ' '),
            style = AmTheme.type.largeTitle.copy(
                fontSize = 82.sp,
                lineHeight = 84.sp,
                letterSpacing = (-0.05).em,
                fontFeatureSettings = "tnum",
            ),
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        AmText(
            text = tr("minutes $periodText", "minutes $periodText"),
            style = AmTheme.type.title.copy(fontSize = 22.sp, fontWeight = FontWeight.Medium),
            color = Color(0xCCFFFFFF),
        )
        Spacer(Modifier.height(22.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(Color(0x2EFF6B00))
                .border(1.dp, Color(0x66FF6B00), RoundedCornerShape(100.dp))
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            AmText(
                text = insights.funEquivalent,
                style = AmTheme.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                color = Color(0xFFFFB27D),
            )
        }
        Spacer(Modifier.height(34.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            MiniGlassStat("${insights.totalPlays}", tr("écoutes", "plays"))
            MiniGlassStat("${insights.uniqueTracks}", tr("titres", "songs"))
            MiniGlassStat("${insights.uniqueArtists}", tr("artistes", "artists"))
        }
    }
}

@Composable
private fun MiniGlassStat(value: String, label: String) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x18FFFFFF))
            .border(0.75.dp, Color(0x2EFFFFFF), RoundedCornerShape(18.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AmText(
            text = value,
            style = AmTheme.type.section.copy(fontFeatureSettings = "tnum"),
            color = Color.White,
        )
        AmText(
            text = label,
            style = AmTheme.type.caption,
            color = Color(0xAAFFFFFF),
        )
    }
}

@Composable
private fun SlideTopTrack(top: RankedTrack?, onPlay: () -> Unit) {
    if (top == null) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AmText(
            text = tr("TON TITRE N°1", "YOUR #1 TRACK"),
            style = AmTheme.type.caption.copy(letterSpacing = 0.16.em, fontWeight = FontWeight.Bold),
            color = Color(0xFFFF8533),
        )
        Spacer(Modifier.height(24.dp))
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(258.dp)
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0x66FF6B00), Color.Transparent),
                        ),
                    ),
            )
            Cover(
                url = top.track.thumbnail,
                modifier = Modifier
                    .size(236.dp)
                    .shadow(28.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x80FF6B00), spotColor = Color(0x99FF6B00)),
                corner = 24.dp,
                requestSize = TileCoverSize,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 6.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color(0xFFFF6B00))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                AmText(
                    "#1",
                    style = AmTheme.type.footnote.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        AmText(
            text = top.track.title,
            style = AmTheme.type.title.copy(fontSize = 26.sp),
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(6.dp))
        AmText(
            text = top.track.artists,
            style = AmTheme.type.headline.copy(fontWeight = FontWeight.Medium),
            color = Color(0xCCFFFFFF),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Spacer(Modifier.height(10.dp))
        AmText(
            text = tr("${top.plays} écoutes · ${top.minutes} min", "${top.plays} plays · ${top.minutes} min"),
            style = AmTheme.type.subhead,
            color = Color(0xFFFFB27D),
        )
        Spacer(Modifier.height(28.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(Color.White)
                .pressable(scale = 0.94f, haptic = true, label = tr("Écouter", "Play now"), onClick = onPlay)
                .padding(horizontal = 26.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AmIcon(AmIcons.Play, tint = Color(0xFF111111), size = 18.dp)
            AmText(
                tr("Écouter maintenant", "Play now"),
                style = AmTheme.type.headline.copy(fontSize = 16.sp),
                color = Color(0xFF111111),
            )
        }
    }
}

@Composable
private fun SlideTopArtist(artist: RankedArtist?, sharePct: Int) {
    if (artist == null) return
    val barProgress = remember { Animatable(0f) }
    LaunchedEffect(sharePct) {
        barProgress.snapTo(0f)
        barProgress.animateTo(sharePct / 100f, tween(950, easing = FastOutSlowInEasing))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AmText(
            text = tr("TON ARTISTE N°1", "YOUR #1 ARTIST"),
            style = AmTheme.type.caption.copy(letterSpacing = 0.16.em, fontWeight = FontWeight.Bold),
            color = Color(0xFFFF8533),
        )
        Spacer(Modifier.height(26.dp))
        Box(
            modifier = Modifier
                .size(220.dp)
                .clip(CircleShape)
                .border(3.5.dp, Brush.linearGradient(listOf(Color(0xFFFF6B00), Color(0xFFFFC371))), CircleShape)
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Cover(
                url = artist.cover,
                modifier = Modifier.fillMaxSize(),
                circle = true,
                requestSize = TileCoverSize,
            )
        }
        Spacer(Modifier.height(24.dp))
        AmText(
            text = artist.name,
            style = AmTheme.type.largeTitle.copy(fontSize = 32.sp),
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(8.dp))
        AmText(
            text = tr("${artist.plays} écoutes · ${artist.minutes} min", "${artist.plays} plays · ${artist.minutes} min"),
            style = AmTheme.type.subhead,
            color = Color(0xCCFFFFFF),
        )
        Spacer(Modifier.height(28.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0x1EFFFFFF))
                .border(0.75.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                .padding(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                AmText(
                    tr("Part d'obsession", "Obsession share"),
                    style = AmTheme.type.subhead,
                    color = Color(0xCCFFFFFF),
                )
                AmText(
                    "$sharePct%",
                    style = AmTheme.type.title.copy(fontSize = 26.sp, fontFeatureSettings = "tnum"),
                    color = Color(0xFFFF8533),
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(CircleShape)
                    .background(Color(0x33FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(barProgress.value.coerceIn(0.03f, 1f))
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(Color(0xFFFF6B00), Color(0xFFFFB27D)))),
                )
            }
            Spacer(Modifier.height(8.dp))
            AmText(
                tr("de toutes tes écoutes viennent de cet artiste.", "of all your plays belong to this artist."),
                style = AmTheme.type.caption,
                color = Color(0xAAFFFFFF),
            )
        }
    }
}

@Composable
private fun SlideListeningClock(insights: WrappedInsights) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(insights.hourlyCounts) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    val maxCount = (insights.hourlyCounts.maxOrNull() ?: 1).coerceAtLeast(1)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AmText(
            text = tr("HORLOGE D'ÉCOUTE", "LISTENING CLOCK"),
            style = AmTheme.type.caption.copy(letterSpacing = 0.16.em, fontWeight = FontWeight.Bold),
            color = Color(0xFFFF8533),
        )
        Spacer(Modifier.height(12.dp))
        AmText(
            text = insights.timePersona.title,
            style = AmTheme.type.largeTitle.copy(fontSize = 36.sp),
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        AmText(
            text = insights.timePersona.subtitle,
            style = AmTheme.type.subhead,
            color = Color(0xCCFFFFFF),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(28.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0x1CFFFFFF))
                .border(0.75.dp, Color(0x30FFFFFF), RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 20.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(168.dp),
            ) {
                val barCount = 24
                val gap = 4.dp.toPx()
                val barWidth = (size.width - gap * (barCount - 1)) / barCount
                for (hour in 0 until barCount) {
                    val ratio = insights.hourlyCounts[hour].toFloat() / maxCount.toFloat()
                    val h = (size.height * (0.08f + 0.92f * ratio) * reveal.value).coerceAtLeast(6f)
                    val x = hour * (barWidth + gap)
                    val y = size.height - h
                    val isPeak = hour == insights.timePersona.peakHour
                    val color = when {
                        isPeak -> Color(0xFFFF6B00)
                        ratio > 0.55f -> Color(0xCCFF8533)
                        ratio > 0.2f -> Color(0x77FFFFFF)
                        else -> Color(0x2EFFFFFF)
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("0h", "6h", "12h", "18h", "23h").forEach { label ->
                    AmText(label, style = AmTheme.type.caption, color = Color(0x99FFFFFF))
                }
            }
        }
    }
}

@Composable
private fun SlideArchetype(insights: WrappedInsights) {
    val arch = insights.archetype
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AmText(
            text = tr("TON ARCHÉTYPE MUSICAL", "YOUR MUSIC PERSONALITY"),
            style = AmTheme.type.caption.copy(letterSpacing = 0.16.em, fontWeight = FontWeight.Bold),
            color = arch.accent,
        )
        Spacer(Modifier.height(22.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(30.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            arch.accent.copy(alpha = 0.32f),
                            Color(0xCC121216),
                            Color(0xE60A0A0D),
                        ),
                    ),
                )
                .border(
                    1.25.dp,
                    Brush.linearGradient(listOf(arch.accent.copy(alpha = 0.8f), Color(0x33FFFFFF))),
                    RoundedCornerShape(30.dp),
                )
                .padding(horizontal = 24.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(arch.accent.copy(alpha = 0.25f))
                    .border(1.dp, arch.accent.copy(alpha = 0.7f), RoundedCornerShape(100.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                AmText(
                    text = arch.rarity,
                    style = AmTheme.type.caption.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.12.em),
                    color = Color.White,
                )
            }
            Spacer(Modifier.height(22.dp))
            AmText(
                text = arch.title,
                style = AmTheme.type.largeTitle.copy(fontSize = 34.sp, lineHeight = 38.sp),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            AmText(
                text = arch.description,
                style = AmTheme.type.body.copy(fontSize = 16.sp, lineHeight = 23.sp),
                color = Color(0xD9FFFFFF),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ArchetypeTag(insights.timePersona.title)
                ArchetypeTag("${insights.topArtistSharePct}% #1")
            }
        }
    }
}

@Composable
private fun ArchetypeTag(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(Color(0x22FFFFFF))
            .border(0.75.dp, Color(0x33FFFFFF), RoundedCornerShape(100.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        AmText(text, style = AmTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
    }
}

@Composable
private fun SlideShareSummary(
    recap: Recap,
    insights: WrappedInsights,
    sharing: Boolean,
    onShare: () -> Unit,
) {
    val top5 = recap.tracks.take(5)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1A110C), Color(0xFF0E0E12), Color(0xFF170F0A)),
                    ),
                )
                .border(1.dp, Color(0x55FF6B00), RoundedCornerShape(26.dp))
                .padding(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AmText(
                    "RMUSIC WRAPPED",
                    style = AmTheme.type.caption.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.14.em),
                    color = Color(0xFFFF8533),
                )
                AmText(
                    insights.archetype.title,
                    style = AmTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = Color(0xCCFFFFFF),
                )
            }
            Spacer(Modifier.height(10.dp))
            AmText(
                text = "%,d".format(recap.minutes).replace(',', ' ') + tr(" min écoutées", " min listened"),
                style = AmTheme.type.title.copy(fontSize = 26.sp, fontFeatureSettings = "tnum"),
                color = Color.White,
            )
            Spacer(Modifier.height(16.dp))
            top5.forEachIndexed { idx, ranked ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AmText(
                        "${idx + 1}",
                        style = AmTheme.type.subhead.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        color = if (idx == 0) Color(0xFFFF6B00) else Color(0x88FFFFFF),
                        modifier = Modifier.width(22.dp),
                    )
                    Cover(
                        ranked.track.thumbnail,
                        modifier = Modifier.size(38.dp),
                        corner = 7.dp,
                        requestSize = RowCoverSize,
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp),
                    ) {
                        AmText(ranked.track.title, style = AmTheme.type.subhead, color = Color.White, maxLines = 1)
                        AmText(ranked.track.artists, style = AmTheme.type.caption, color = Color(0xAAFFFFFF), maxLines = 1)
                    }
                    AmText(
                        "${ranked.plays}×",
                        style = AmTheme.type.caption.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        color = Color(0xCCFFFFFF),
                    )
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFFFF6B00), Color(0xFFFF8F3D))))
                .pressable(scale = 0.95f, haptic = true, label = tr("Partager", "Share Card"), onClick = onShare)
                .padding(horizontal = 30.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AmIcon(AmIcons.Share, tint = Color.White, size = 18.dp)
            AmText(
                text = if (sharing) tr("Création…", "Rendering…") else tr("Partager ma carte", "Share Wrapped Card"),
                style = AmTheme.type.headline.copy(fontSize = 16.sp),
                color = Color.White,
            )
        }
    }
}

private suspend fun renderWrappedCard(
    context: Context,
    recap: Recap,
    insights: WrappedInsights,
): Bitmap = withContext(Dispatchers.Default) {
    val width = 1080
    val height = 1920
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val base = ResourcesCompat.getFont(context, R.font.inter) ?: Typeface.DEFAULT

    // Ambient dark orange gradient backdrop
    canvas.drawRect(
        0f, 0f, width.toFloat(), height.toFloat(),
        Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(0xFF140B07.toInt(), 0xFF060608.toInt(), 0xFF1C0E06.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
        },
    )
    canvas.drawRect(
        0f, 0f, width.toFloat(), height.toFloat(),
        Paint().apply {
            shader = RadialGradient(
                width * 0.5f, height * 0.25f, 820f,
                0x55FF6B00, 0x00000000, Shader.TileMode.CLAMP,
            )
        },
    )

    val margin = 84f
    val card = RectF(margin, 200f, width - margin, height - 220f)
    canvas.drawRoundRect(card, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC121216.toInt() })
    canvas.drawRoundRect(card, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0x66FF6B00
    })

    val left = card.left + 72f
    val maxTextW = card.width() - 144f

    val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF8533.toInt()
        textSize = 34f
        typeface = base
        letterSpacing = 0.14f
        fontVariationSettings = "'wght' 700"
    }
    canvas.drawText("RMUSIC WRAPPED", left, card.top + 110f, badgePaint)

    val minutesPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 112f
        typeface = base
        letterSpacing = -0.04f
        fontVariationSettings = "'wght' 800"
    }
    canvas.drawText("%,d".format(recap.minutes).replace(',', ' '), left, card.top + 250f, minutesPaint)

    val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textSize = 42f
        typeface = base
        fontVariationSettings = "'wght' 500"
    }
    canvas.drawText("${insights.timePersona.title} · ${insights.archetype.title}", left, card.top + 320f, subPaint)

    val rankPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF6B00.toInt()
        textSize = 48f
        typeface = base
        fontVariationSettings = "'wght' 760"
    }
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 44f
        typeface = base
        fontVariationSettings = "'wght' 650"
    }
    val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAAFFFFFF.toInt()
        textSize = 34f
        typeface = base
        fontVariationSettings = "'wght' 480"
    }

    var y = card.top + 460f
    canvas.drawText("TOP 5", left, y, badgePaint)
    y += 96f
    recap.tracks.take(5).forEachIndexed { idx, ranked ->
        rankPaint.color = if (idx == 0) 0xFFFF6B00.toInt() else 0x88FFFFFF.toInt()
        canvas.drawText("${idx + 1}", left, y, rankPaint)
        val textLeft = left + 76f
        val available = maxTextW - 180f
        canvas.drawText(
            TextUtils.ellipsize(ranked.track.title, titlePaint, available, TextUtils.TruncateAt.END).toString(),
            textLeft, y - 6f, titlePaint,
        )
        canvas.drawText(
            TextUtils.ellipsize(ranked.track.artists, artistPaint, available, TextUtils.TruncateAt.END).toString(),
            textLeft, y + 40f, artistPaint,
        )
        val countLabel = "${ranked.plays}×"
        val cw = artistPaint.measureText(countLabel)
        canvas.drawText(countLabel, card.right - 72f - cw, y + 12f, artistPaint)
        y += 146f
    }

    val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFFFFF.toInt()
        textSize = 32f
        typeface = base
        fontVariationSettings = "'wght' 550"
    }
    canvas.drawText("RMusic · ${insights.totalPlays} plays · ${insights.uniqueArtists} artists", left, card.bottom - 72f, footerPaint)
    bitmap
}

private fun shareWrappedCard(context: Context, bitmap: Bitmap) {
    val folder = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(folder, "wrapped-${System.currentTimeMillis()}.jpg")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/jpeg")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TITLE, "My RMusic Wrapped")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.packageManager.queryIntentActivities(send, PackageManager.MATCH_DEFAULT_ONLY).forEach { target ->
        context.grantUriPermission(target.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, tr("Partager mon Wrapped", "Share my Wrapped"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    chooser.clipData = send.clipData
    context.startActivity(chooser)
}
