package app.ammusic.data.search

import app.ammusic.youtube.YouTubeMusic
import app.ammusic.youtube.model.YtSearchFilter
import app.ammusic.youtube.model.YtTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class MoodProfile(
    val label: String,
    val accentColorHex: String,
    val queries: List<String>,
)

data class MoodRadioResult(
    val prompt: String,
    val moodLabel: String,
    val accentColorHex: String,
    val queries: List<String>,
    val tracks: List<YtTrack>,
)

@Singleton
class MoodRadioEngine @Inject constructor() {

    private data class VibeRule(
        val label: String,
        val accentColorHex: String,
        val keywords: List<String>,
        val queries: List<String>,
    )

    private val vibeRules = listOf(
        VibeRule(
            label = "Midnight Rain · Tokyo",
            accentColorHex = "#4A6FA5",
            keywords = listOf("rain", "raining", "tokyo", "japan", "2am", "3am", "midnight", "late night", "neon", "shibuya"),
            queries = listOf(
                "lofi rain late night tokyo",
                "japanese city pop midnight chill",
                "ambient night drive tokyo rain",
                "nujabes chill instrumental beats",
            ),
        ),
        VibeRule(
            label = "Gym PR Rage",
            accentColorHex = "#E63946",
            keywords = listOf("gym", "pr", "rage", "workout", "lift", "lifting", "beast", "pump", "training", "weights", "cardio"),
            queries = listOf(
                "aggressive drift phonk workout",
                "hard gym motivation trap rap",
                "heavy rock workout anthem",
                "high energy edm gym remix",
            ),
        ),
        VibeRule(
            label = "Coding Focus",
            accentColorHex = "#2A9D8F",
            keywords = listOf("coding", "code", "programming", "focus", "study", "deep work", "flow", "productive", "dev", "work"),
            queries = listOf(
                "deep focus instrumental electronic",
                "chill synthwave coding beats",
                "lofi hip hop study instrumental",
                "ambient piano minimal concentration",
            ),
        ),
        VibeRule(
            label = "Arabic Sunset",
            accentColorHex = "#F4A261",
            keywords = listOf("arabic", "arab", "sunset", "desert", "oud", "oriental", "habibi", "maghreb", "levant", "fairouz", "cairo", "dubai"),
            queries = listOf(
                "arabic chill sunset oud lounge",
                "modern arabic acoustic chill",
                "oriental deep house sunset mix",
                "amr diab fairouz chill classics",
            ),
        ),
        VibeRule(
            label = "Night Drive",
            accentColorHex = "#6C63FF",
            keywords = listOf("drive", "driving", "highway", "road trip", "cruise", "night drive", "car", "after hours"),
            queries = listOf(
                "synthwave night drive retrowave",
                "dark rnb late night drive",
                "after hours moody pop hits",
                "chill electronic highway cruise",
            ),
        ),
        VibeRule(
            label = "Heartbreak & Blue",
            accentColorHex = "#5C6B73",
            keywords = listOf("sad", "cry", "heartbreak", "lonely", "miss", "breakup", "melancholy", "blue", "empty"),
            queries = listOf(
                "sad indie acoustic ballads",
                "emotional late night rnb",
                "melancholic piano vocals",
                "heartbreak slow songs",
            ),
        ),
        VibeRule(
            label = "Coffee & Jazz",
            accentColorHex = "#9C6644",
            keywords = listOf("coffee", "cafe", "jazz", "morning", "sunday", "bossa", "vinyl", "warm", "cozy"),
            queries = listOf(
                "cozy coffee shop jazz instrumental",
                "bossa nova chill morning",
                "smooth saxophone jazz lounge",
                "warm acoustic indie morning",
            ),
        ),
        VibeRule(
            label = "Summer Party",
            accentColorHex = "#FF6B6B",
            keywords = listOf("party", "dance", "club", "summer", "beach", "hype", "friday", "turn up", "festival", "happy"),
            queries = listOf(
                "upbeat summer dance pop hits",
                "feel good tropical house mix",
                "club anthem electronic party",
                "afrobeats summer vibes",
            ),
        ),
        VibeRule(
            label = "Sleep & Drift",
            accentColorHex = "#3A506B",
            keywords = listOf("sleep", "nap", "calm", "meditate", "meditation", "peace", "ambient", "quiet", "dream"),
            queries = listOf(
                "soft ambient sleep music",
                "peaceful acoustic lullaby guitar",
                "calm ethereal dream pop",
                "slow piano sleep instrumental",
            ),
        ),
    )

    fun parseMood(prompt: String): MoodProfile {
        val normalized = prompt.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) {
            return MoodProfile(
                label = "Chill Mix",
                accentColorHex = "#457B9D",
                queries = listOf("chill indie pop hits", "lofi chill beats", "smooth rnb vibes"),
            )
        }

        val scored = vibeRules.map { rule ->
            val hits = rule.keywords.count { keyword -> normalized.contains(keyword) }
            rule to hits
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }

        if (scored.isEmpty()) {
            val cleaned = prompt.trim()
            return MoodProfile(
                label = cleaned.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }.take(32),
                accentColorHex = "#5E60CE",
                queries = listOf(
                    "$cleaned music",
                    "$cleaned vibe playlist",
                    "$cleaned chill",
                ),
            )
        }

        val primary = scored.first().first
        val combinedQueries = buildList {
            // Include the raw prompt first when it has specific nuance beyond a single keyword
            if (normalized.split(Regex("\\s+")).size >= 3) {
                add(prompt.trim())
            }
            addAll(primary.queries)
            if (scored.size > 1) {
                addAll(scored[1].first.queries.take(2))
            }
        }.distinct().take(5)

        val label = if (scored.size > 1 && scored[1].second == scored[0].second) {
            "${primary.label} × ${scored[1].first.label}"
        } else {
            primary.label
        }

        return MoodProfile(
            label = label,
            accentColorHex = primary.accentColorHex,
            queries = combinedQueries,
        )
    }

    suspend fun generateQueue(
        prompt: String,
        limit: Int = 25,
    ): Result<MoodRadioResult> = withContext(Dispatchers.IO) {
        runCatching {
            val profile = parseMood(prompt)
            val buckets = mutableListOf<List<YtTrack>>()

            for (query in profile.queries) {
                val found = YouTubeMusic.search(query, YtSearchFilter.Songs)
                    .getOrNull()
                    ?.items
                    ?.filterIsInstance<YtTrack>()
                    .orEmpty()
                if (found.isNotEmpty()) {
                    buckets.add(found.take(12))
                }
            }

            // Round-robin interleave across query buckets for variety
            val interleaved = mutableListOf<YtTrack>()
            val seenIds = HashSet<String>()
            val seenFingerprints = HashSet<String>()
            val maxBucketSize = buckets.maxOfOrNull { it.size } ?: 0

            outer@ for (i in 0 until maxBucketSize) {
                for (bucket in buckets) {
                    val track = bucket.getOrNull(i) ?: continue
                    val fp = "${track.title.lowercase(Locale.ROOT).trim()}|${track.artists.lowercase(Locale.ROOT).trim()}"
                    if (seenIds.add(track.id) && seenFingerprints.add(fp)) {
                        interleaved.add(track)
                        if (interleaved.size >= limit) break@outer
                    }
                }
            }

            MoodRadioResult(
                prompt = prompt.trim(),
                moodLabel = profile.label,
                accentColorHex = profile.accentColorHex,
                queries = profile.queries,
                tracks = interleaved,
            )
        }
    }
}
