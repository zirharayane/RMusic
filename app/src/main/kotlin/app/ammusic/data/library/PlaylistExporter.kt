package app.ammusic.data.library

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.ammusic.youtube.model.YtTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class PlaylistExportFormat(val extension: String, val mimeType: String) {
    M3U("m3u", "audio/x-mpegurl"),
    JSON("json", "application/json"),
}

@Serializable
data class ExportedPlaylist(
    val format: String = "rmusic-playlist",
    val version: Int = 1,
    val title: String,
    val subtitle: String = "",
    val exportedAt: Long = System.currentTimeMillis(),
    val tracks: List<ExportedTrack>,
)

@Serializable
data class ExportedTrack(
    val id: String,
    val title: String,
    val artists: String,
    val album: String? = null,
    val durationSeconds: Int? = null,
    val thumbnail: String? = null,
    val url: String = "https://music.youtube.com/watch?v=$id",
)

@Singleton
class PlaylistExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val library: LibraryRepository,
) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun exportPlaylist(
        playlistId: String,
        format: PlaylistExportFormat,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val (playlist, tracks) = library.playlistWithTracks(playlistId).first()
            requireNotNull(playlist) { "Playlist not found: $playlistId" }
            writeExportFile(
                title = playlist.title,
                subtitle = playlist.subtitle,
                tracks = tracks,
                format = format,
            )
        }
    }

    suspend fun exportTracks(
        title: String,
        tracks: List<YtTrack>,
        format: PlaylistExportFormat,
        subtitle: String = "",
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            writeExportFile(
                title = title,
                subtitle = subtitle,
                tracks = tracks,
                format = format,
            )
        }
    }

    suspend fun sharePlaylist(
        playlistId: String,
        format: PlaylistExportFormat,
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val (playlist, tracks) = library.playlistWithTracks(playlistId).first()
            requireNotNull(playlist) { "Playlist not found: $playlistId" }
            val file = writeExportFile(
                title = playlist.title,
                subtitle = playlist.subtitle,
                tracks = tracks,
                format = format,
            )
            buildShareIntent(file, format, playlist.title)
        }
    }

    fun buildShareIntent(
        file: File,
        format: PlaylistExportFormat,
        title: String,
    ): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun writeExportFile(
        title: String,
        subtitle: String,
        tracks: List<YtTrack>,
        format: PlaylistExportFormat,
    ): File {
        val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
        val safeName = sanitizeFileName(title).ifBlank { "playlist" }
        val file = File(sharedDir, "${safeName}_${System.currentTimeMillis()}.${format.extension}")
        val content = when (format) {
            PlaylistExportFormat.M3U -> formatAsM3u(title, tracks)
            PlaylistExportFormat.JSON -> formatAsJson(title, subtitle, tracks)
        }
        file.writeText(content, Charsets.UTF_8)
        return file
    }

    fun formatAsM3u(title: String, tracks: List<YtTrack>): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:${title.replace('\n', ' ').trim()}")
        for (track in tracks) {
            val duration = track.durationSeconds ?: -1
            val label = listOf(track.artists, track.title)
                .filter { it.isNotBlank() }
                .joinToString(" - ")
                .replace('\n', ' ')
            appendLine("#EXTINF:$duration,$label")
            appendLine("https://music.youtube.com/watch?v=${track.id}")
        }
    }

    fun formatAsJson(title: String, subtitle: String, tracks: List<YtTrack>): String {
        val payload = ExportedPlaylist(
            title = title,
            subtitle = subtitle,
            tracks = tracks.map { track ->
                ExportedTrack(
                    id = track.id,
                    title = track.title,
                    artists = track.artists,
                    album = track.album,
                    durationSeconds = track.durationSeconds,
                    thumbnail = track.thumbnail,
                )
            },
        )
        return json.encodeToString(payload)
    }

    private fun sanitizeFileName(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^a-z0-9._-]+"), "_")
            .trim('_')
            .take(64)
}
