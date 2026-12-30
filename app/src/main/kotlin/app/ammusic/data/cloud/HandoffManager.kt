package app.ammusic.data.cloud

import android.content.Context
import android.os.Build
import app.ammusic.youtube.model.YtTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class HandoffState(
    val user_id: String,
    val device_id: String,
    val device_name: String,
    val platform: String = "android",
    val track_id: String,
    val title: String,
    val artists: String = "",
    val thumbnail: String? = null,
    val duration_seconds: Int? = null,
    val position_ms: Long = 0L,
    val is_playing: Boolean = true,
    val queue_json: String = "[]",
    val updated_at: Long = System.currentTimeMillis(),
) {
    fun toYtTrack(): YtTrack = YtTrack(
        id = track_id,
        title = title,
        artists = artists,
        thumbnail = thumbnail,
        durationSeconds = duration_seconds,
    )
}

@Singleton
class HandoffManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val syncManager: SupabaseSyncManager,
    private val client: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val authPrefs = context.getSharedPreferences("supabase_auth", Context.MODE_PRIVATE)
    private val handoffPrefs = context.getSharedPreferences("rmusic_handoff", Context.MODE_PRIVATE)

    val deviceId: String by lazy {
        handoffPrefs.getString("device_id", null) ?: UUID.randomUUID().toString().also { generated ->
            handoffPrefs.edit().putString("device_id", generated).apply()
        }
    }

    val deviceName: String
        get() = listOfNotNull(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Android Device" }

    private fun accessToken(): String? = authPrefs.getString("access_token", null)?.takeIf { it.isNotBlank() }

    suspend fun pushHandoff(
        track: YtTrack,
        positionMs: Long,
        isPlaying: Boolean,
        queue: List<YtTrack> = emptyList(),
    ): Result<HandoffState> = withContext(Dispatchers.IO) {
        runCatching {
            val user = syncManager.currentUser.value ?: error("Not signed in to Supabase")
            val token = accessToken() ?: error("Missing Supabase access token")

            val queueItems = queue.take(50).map {
                CloudTrackItem(
                    id = it.id,
                    title = it.title,
                    artists = it.artists,
                    album = it.album,
                    thumbnail = it.thumbnail,
                    durationSeconds = it.durationSeconds,
                    artistId = it.artistId,
                    albumId = it.albumId,
                )
            }

            val state = HandoffState(
                user_id = user.id,
                device_id = deviceId,
                device_name = deviceName,
                platform = "android",
                track_id = track.id,
                title = track.title,
                artists = track.artists,
                thumbnail = track.thumbnail,
                duration_seconds = track.durationSeconds,
                position_ms = positionMs.coerceAtLeast(0L),
                is_playing = isPlaying,
                queue_json = json.encodeToString(queueItems),
                updated_at = System.currentTimeMillis(),
            )

            val body = json.encodeToString(state).toRequestBody(jsonMediaType)
            val request = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/playback_handoff?on_conflict=user_id,device_id")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .header("Prefer", "resolution=merge-duplicates,return=representation")
                .post(body)
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Handoff push failed (${res.code})")
                }
            }
            state
        }
    }

    suspend fun pullActiveHandoff(
        preferOtherPlatform: Boolean = true,
        maxAgeMs: Long = 60 * 60 * 1000L,
    ): Result<HandoffState?> = withContext(Dispatchers.IO) {
        runCatching {
            val user = syncManager.currentUser.value ?: error("Not signed in to Supabase")
            val token = accessToken() ?: error("Missing Supabase access token")

            val request = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/playback_handoff?user_id=eq.${user.id}&order=updated_at.desc&limit=5")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            val states = client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Handoff pull failed (${res.code})")
                }
                val raw = res.body?.string().orEmpty()
                if (raw.isBlank()) emptyList() else json.decodeFromString<List<HandoffState>>(raw)
            }

            val cutoff = System.currentTimeMillis() - maxAgeMs
            val fresh = states.filter { it.updated_at >= cutoff && it.device_id != deviceId }
            if (preferOtherPlatform) {
                fresh.firstOrNull { it.platform.equals("desktop", ignoreCase = true) } ?: fresh.firstOrNull()
            } else {
                fresh.firstOrNull()
            }
        }
    }

    suspend fun clearDeviceHandoff(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val user = syncManager.currentUser.value ?: error("Not signed in to Supabase")
            val token = accessToken() ?: error("Missing Supabase access token")

            val request = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/playback_handoff?user_id=eq.${user.id}&device_id=eq.$deviceId")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .delete()
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Handoff clear failed (${res.code})")
                }
            }
        }
    }

    fun decodeQueue(state: HandoffState): List<YtTrack> = runCatching {
        json.decodeFromString<List<CloudTrackItem>>(state.queue_json).map {
            YtTrack(
                id = it.id,
                title = it.title,
                artists = it.artists,
                album = it.album,
                thumbnail = it.thumbnail,
                durationSeconds = it.durationSeconds,
                artistId = it.artistId,
                albumId = it.albumId,
            )
        }
    }.getOrDefault(emptyList())
}
