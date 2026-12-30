package app.ammusic.data.cloud

import app.ammusic.youtube.model.YtTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

data class DiscordActivity(
    val name: String,
    val details: String,
    val state: String,
    val largeImageUrl: String?,
    val largeImageText: String?,
    val startTimestampMs: Long?,
    val endTimestampMs: Long?,
    val listenUrl: String,
)

@Serializable
private data class DiscordWebhookEmbedThumbnail(val url: String)

@Serializable
private data class DiscordWebhookEmbedFooter(val text: String)

@Serializable
private data class DiscordWebhookEmbed(
    val title: String,
    val description: String,
    val url: String,
    val color: Int = 0x5865F2,
    val thumbnail: DiscordWebhookEmbedThumbnail? = null,
    val footer: DiscordWebhookEmbedFooter? = null,
)

@Serializable
private data class DiscordWebhookPayload(
    val username: String = "RMusic",
    val embeds: List<DiscordWebhookEmbed>,
)

@Singleton
class DiscordPresence @Inject constructor(
    private val client: OkHttpClient,
) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun listenUrl(track: YtTrack): String = "https://music.youtube.com/watch?v=${track.id}"

    fun buildActivity(
        track: YtTrack,
        positionMs: Long = 0L,
        isPlaying: Boolean = true,
    ): DiscordActivity {
        val now = System.currentTimeMillis()
        val durationMs = track.durationSeconds?.times(1000L)
        val startMs = if (isPlaying) now - positionMs.coerceAtLeast(0L) else null
        val endMs = if (isPlaying && durationMs != null && durationMs > 0L) {
            (startMs ?: now) + durationMs
        } else {
            null
        }
        return DiscordActivity(
            name = "RMusic",
            details = track.title.take(128),
            state = track.artists.ifBlank { "Unknown Artist" }.take(128),
            largeImageUrl = track.thumbnail,
            largeImageText = track.album?.take(128) ?: "Listening on RMusic",
            startTimestampMs = startMs,
            endTimestampMs = endMs,
            listenUrl = listenUrl(track),
        )
    }

    fun formatListeningCard(
        track: YtTrack,
        positionMs: Long = 0L,
        isPlaying: Boolean = true,
    ): String {
        val statusIcon = if (isPlaying) "▶️" else "⏸️"
        val artist = track.artists.ifBlank { "Unknown Artist" }
        val durationMs = track.durationSeconds?.times(1000L)
        val progressLine = if (durationMs != null && durationMs > 0L) {
            "\n`${formatTime(positionMs)} / ${formatTime(durationMs)}`"
        } else {
            ""
        }
        val albumLine = track.album?.takeIf { it.isNotBlank() }?.let { " · *$it*" } ?: ""
        return "$statusIcon **${track.title}** — $artist$albumLine$progressLine\n${listenUrl(track)}"
    }

    fun buildWebhookPayloadJson(
        track: YtTrack,
        positionMs: Long = 0L,
        isPlaying: Boolean = true,
        username: String = "RMusic",
    ): String {
        val artist = track.artists.ifBlank { "Unknown Artist" }
        val durationMs = track.durationSeconds?.times(1000L)
        val progress = if (durationMs != null && durationMs > 0L) {
            "\n${formatTime(positionMs)} / ${formatTime(durationMs)}"
        } else {
            ""
        }
        val description = buildString {
            append("**").append(artist).append("**")
            track.album?.takeIf { it.isNotBlank() }?.let {
                append("\n*").append(it).append("*")
            }
            append(progress)
        }
        val payload = DiscordWebhookPayload(
            username = username,
            embeds = listOf(
                DiscordWebhookEmbed(
                    title = track.title.take(256),
                    description = description,
                    url = listenUrl(track),
                    thumbnail = track.thumbnail?.takeIf { it.startsWith("http") }?.let { DiscordWebhookEmbedThumbnail(it) },
                    footer = DiscordWebhookEmbedFooter(
                        text = if (isPlaying) "Listening on RMusic" else "Paused on RMusic",
                    ),
                ),
            ),
        )
        return json.encodeToString(payload)
    }

    suspend fun postToWebhook(
        webhookUrl: String,
        track: YtTrack,
        positionMs: Long = 0L,
        isPlaying: Boolean = true,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = webhookUrl.trim()
            require(
                trimmed.startsWith("https://discord.com/api/webhooks/") ||
                    trimmed.startsWith("https://discordapp.com/api/webhooks/"),
            ) { "Invalid Discord webhook URL" }

            val body = buildWebhookPayloadJson(track, positionMs, isPlaying).toRequestBody(jsonMediaType)
            val request = Request.Builder()
                .url(trimmed)
                .post(body)
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Discord webhook failed (${res.code})")
                }
            }
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return "%d:%02d".format(minutes, seconds)
    }
}
