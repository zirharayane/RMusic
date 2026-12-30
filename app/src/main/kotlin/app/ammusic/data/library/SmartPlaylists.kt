package app.ammusic.data.library

import app.ammusic.youtube.model.YtTrack
import app.ammusic.youtube.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

private const val DayMs = 24L * 60L * 60L * 1000L
private const val ThirtyDaysMs = 30L * DayMs
private const val MaxSmartTracks = 30

enum class SmartPlaylistKind(val id: String) {
    OnRepeat("smart:on_repeat"),
    ForgottenFavorites("smart:forgotten_favorites"),
    LateNightDrives("smart:late_night_drives"),
    DeepCuts("smart:deep_cuts"),
}

data class SmartPlaylist(
    val kind: SmartPlaylistKind,
    val title: String,
    val subtitle: String,
    val accentHex: Long,
    val tracks: List<YtTrack>,
) {
    val id: String get() = kind.id
}

/**
 * Pure computation of Smart Auto-Playlists (#22) from Room track, play history, and liked state.
 */
fun computeSmartPlaylists(
    tracks: List<TrackRow>,
    plays: List<PlayRow>,
    likedIds: Set<String>,
    nowMs: Long = System.currentTimeMillis(),
): List<SmartPlaylist> {
    if (tracks.isEmpty()) return emptyList()
    val byId = tracks.associateBy { it.id }
    val recentCutoff = nowMs - ThirtyDaysMs
    val playsByTrack = plays.groupBy { it.trackId }

    // 1. On Repeat — most replayed tracks in the last 30 days (fallback to all-time plays)
    val recentCounts = plays.asSequence()
        .filter { it.startedAt >= recentCutoff }
        .groupBy { it.trackId }
    val repeatSource = if (recentCounts.values.any { it.size >= 2 }) recentCounts else playsByTrack
    val onRepeat = repeatSource.entries
        .mapNotNull { (id, rows) ->
            val track = byId[id] ?: return@mapNotNull null
            Triple(track, rows.size, rows.sumOf { it.listenedMs })
        }
        .filter { it.second >= 2 }
        .sortedWith(compareByDescending<Triple<TrackRow, Int, Long>> { it.second }.thenByDescending { it.third })
        .take(MaxSmartTracks)
        .map { it.first.toTrack() }

    // 2. Forgotten Favorites — liked or previously loved tracks not played in the last 30 days
    val forgotten = byId.values
        .mapNotNull { track ->
            val history = playsByTrack[track.id].orEmpty()
            val lastPlayed = history.maxOfOrNull { it.startedAt } ?: 0L
            val isFavorite = track.id in likedIds || history.size >= 2
            val isStale = lastPlayed < recentCutoff
            if (isFavorite && isStale) Triple(track, history.size, lastPlayed) else null
        }
        .sortedWith(compareByDescending<Triple<TrackRow, Int, Long>> { it.second }.thenBy { it.third })
        .take(MaxSmartTracks)
        .map { it.first.toTrack() }

    // 3. Late Night Drives — tracks predominantly played between 22:00 and 04:59 local time
    val cal = Calendar.getInstance()
    val lateNightHours = setOf(22, 23, 0, 1, 2, 3, 4)
    val lateNight = playsByTrack.entries
        .mapNotNull { (id, rows) ->
            val track = byId[id] ?: return@mapNotNull null
            val nightPlays = rows.count { row ->
                cal.timeInMillis = row.startedAt
                cal.get(Calendar.HOUR_OF_DAY) in lateNightHours
            }
            if (nightPlays > 0) Triple(track, nightPlays, rows.sumOf { it.listenedMs }) else null
        }
        .sortedWith(compareByDescending<Triple<TrackRow, Int, Long>> { it.second }.thenByDescending { it.third })
        .take(MaxSmartTracks)
        .map { it.first.toTrack() }

    // 4. Deep Cuts — lightly played gems (1–2 listens) or liked tracks waiting for a revisit
    val deepCuts = byId.values
        .mapNotNull { track ->
            val rows = playsByTrack[track.id].orEmpty()
            val count = rows.size
            val liked = track.id in likedIds
            if (count in 1..2 || (liked && count == 0)) {
                Triple(track, if (liked) 1 else 0, rows.sumOf { it.listenedMs })
            } else {
                null
            }
        }
        .sortedWith(compareByDescending<Triple<TrackRow, Int, Long>> { it.second }.thenByDescending { it.third })
        .take(MaxSmartTracks)
        .map { it.first.toTrack() }

    return buildList {
        if (onRepeat.isNotEmpty()) {
            add(
                SmartPlaylist(
                    kind = SmartPlaylistKind.OnRepeat,
                    title = tr("En boucle", "On Repeat"),
                    subtitle = tr("Tes obsessions récentes", "Your recent obsessions"),
                    accentHex = 0xFFFF6B00L,
                    tracks = onRepeat,
                ),
            )
        }
        if (forgotten.isNotEmpty()) {
            add(
                SmartPlaylist(
                    kind = SmartPlaylistKind.ForgottenFavorites,
                    title = tr("Favoris oubliés", "Forgotten Favorites"),
                    subtitle = tr("À redécouvrir maintenant", "Worth revisiting now"),
                    accentHex = 0xFF7B61FFL,
                    tracks = forgotten,
                ),
            )
        }
        if (lateNight.isNotEmpty()) {
            add(
                SmartPlaylist(
                    kind = SmartPlaylistKind.LateNightDrives,
                    title = tr("Trajets nocturnes", "Late Night Drives"),
                    subtitle = tr("Tes sons de 22h à 5h", "22:00 – 05:00 vibes"),
                    accentHex = 0xFF0EA5E9L,
                    tracks = lateNight,
                ),
            )
        }
        if (deepCuts.isNotEmpty()) {
            add(
                SmartPlaylist(
                    kind = SmartPlaylistKind.DeepCuts,
                    title = tr("Pépites cachées", "Deep Cuts"),
                    subtitle = tr("Peu écoutés, déjà aimés", "Rarely spun gems"),
                    accentHex = 0xFF10B981L,
                    tracks = deepCuts,
                ),
            )
        }
    }
}

@Singleton
class SmartPlaylistsRepository @Inject constructor(
    private val library: LibraryRepository,
) {
    suspend fun load(): List<SmartPlaylist> = withContext(Dispatchers.IO) {
        val tracks = library.dao.allTracks()
        val plays = library.dao.allPlays()
        val liked = library.likedIds.value
        computeSmartPlaylists(tracks, plays, liked)
    }
}
