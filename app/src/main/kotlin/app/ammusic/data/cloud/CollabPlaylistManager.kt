package app.ammusic.data.cloud

import android.content.Context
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
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CollabPlaylistMember(
    val playlist_id: String,
    val member_id: String,
    val owner_id: String,
    val invite_code: String,
    val title: String = "",
    val role: String = "editor",
    val joined_at: Long = System.currentTimeMillis(),
    val updated_at: Long = System.currentTimeMillis(),
)

@Singleton
class CollabPlaylistManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val syncManager: SupabaseSyncManager,
    private val client: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val authPrefs = context.getSharedPreferences("supabase_auth", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    private fun accessToken(): String? = authPrefs.getString("access_token", null)?.takeIf { it.isNotBlank() }

    fun generateInviteCode(length: Int = 6): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString(length) {
            repeat(length) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }

    suspend fun createSharedPlaylist(
        playlistId: String,
        title: String,
    ): Result<CollabPlaylistMember> = withContext(Dispatchers.IO) {
        runCatching {
            val user = syncManager.currentUser.value ?: error("Not signed in to Supabase")
            val token = accessToken() ?: error("Missing Supabase access token")

            val now = System.currentTimeMillis()
            val entry = CollabPlaylistMember(
                playlist_id = playlistId,
                member_id = user.id,
                owner_id = user.id,
                invite_code = generateInviteCode(),
                title = title,
                role = "owner",
                joined_at = now,
                updated_at = now,
            )

            val body = json.encodeToString(entry).toRequestBody(jsonMediaType)
            val request = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/collab_playlists?on_conflict=playlist_id,member_id")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .header("Prefer", "resolution=merge-duplicates,return=representation")
                .post(body)
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Create shared playlist failed (${res.code})")
                }
            }
            entry
        }
    }

    suspend fun joinByInviteCode(code: String): Result<CollabPlaylistMember> = withContext(Dispatchers.IO) {
        runCatching {
            val user = syncManager.currentUser.value ?: error("Not signed in to Supabase")
            val token = accessToken() ?: error("Missing Supabase access token")
            val normalizedCode = code.trim().uppercase()
            require(normalizedCode.isNotEmpty()) { "Invite code cannot be empty" }

            val lookupReq = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/collab_playlists?invite_code=eq.$normalizedCode&limit=1")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            val existing = client.newCall(lookupReq).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Invite lookup failed (${res.code})")
                }
                val raw = res.body?.string().orEmpty()
                if (raw.isBlank()) emptyList() else json.decodeFromString<List<CollabPlaylistMember>>(raw)
            }.firstOrNull() ?: error("Invalid or expired invite code")

            val now = System.currentTimeMillis()
            val membership = CollabPlaylistMember(
                playlist_id = existing.playlist_id,
                member_id = user.id,
                owner_id = existing.owner_id,
                invite_code = existing.invite_code,
                title = existing.title,
                role = if (user.id == existing.owner_id) "owner" else "editor",
                joined_at = now,
                updated_at = now,
            )

            val body = json.encodeToString(membership).toRequestBody(jsonMediaType)
            val joinReq = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/collab_playlists?on_conflict=playlist_id,member_id")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .header("Prefer", "resolution=merge-duplicates,return=representation")
                .post(body)
                .build()

            client.newCall(joinReq).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Join shared playlist failed (${res.code})")
                }
            }
            membership
        }
    }

    suspend fun fetchMySharedPlaylists(): Result<List<CollabPlaylistMember>> = withContext(Dispatchers.IO) {
        runCatching {
            val user = syncManager.currentUser.value ?: error("Not signed in to Supabase")
            val token = accessToken() ?: error("Missing Supabase access token")

            val request = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/collab_playlists?member_id=eq.${user.id}&order=updated_at.desc")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Fetch shared playlists failed (${res.code})")
                }
                val raw = res.body?.string().orEmpty()
                if (raw.isBlank()) emptyList() else json.decodeFromString<List<CollabPlaylistMember>>(raw)
            }
        }
    }

    suspend fun fetchMembers(playlistId: String): Result<List<CollabPlaylistMember>> = withContext(Dispatchers.IO) {
        runCatching {
            val token = accessToken() ?: error("Missing Supabase access token")
            val request = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/collab_playlists?playlist_id=eq.$playlistId&order=joined_at.asc")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Fetch playlist members failed (${res.code})")
                }
                val raw = res.body?.string().orEmpty()
                if (raw.isBlank()) emptyList() else json.decodeFromString<List<CollabPlaylistMember>>(raw)
            }
        }
    }

    suspend fun leaveSharedPlaylist(playlistId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val user = syncManager.currentUser.value ?: error("Not signed in to Supabase")
            val token = accessToken() ?: error("Missing Supabase access token")

            val request = Request.Builder()
                .url("${syncManager.supabaseUrl}/rest/v1/collab_playlists?playlist_id=eq.$playlistId&member_id=eq.${user.id}")
                .header("apikey", syncManager.supabaseAnonKey)
                .header("Authorization", "Bearer $token")
                .delete()
                .build()

            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    error("Leave shared playlist failed (${res.code})")
                }
            }
        }
    }
}
