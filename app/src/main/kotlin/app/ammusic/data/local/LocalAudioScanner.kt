package app.ammusic.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.ammusic.youtube.model.YtTrack
import app.ammusic.youtube.tr
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Discovers local audio files (MP3, M4A, FLAC, OGG, WAV, OPUS, AAC) from Android's MediaStore
 * and maps them cleanly to [YtTrack] entries with `local://` identifiers.
 */
@Singleton
class LocalAudioScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Returns the runtime permission required for audio discovery on the current API level. */
    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    /** Whether the app currently holds permission to read local audio files. */
    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, requiredPermission()) == PackageManager.PERMISSION_GRANTED

    /**
     * Queries [MediaStore.Audio.Media.EXTERNAL_CONTENT_URI] for local music files.
     * Returns an empty list if permission is missing or if the query fails.
     */
    suspend fun scan(minDurationMs: Long = 10_000L): List<YtTrack> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()

        val tracks = mutableListOf<YtTrack>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf(minDurationMs.toString())
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val displayNameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val mime = cursor.getString(mimeCol)?.lowercase().orEmpty()
                    val displayName = cursor.getString(displayNameCol)?.lowercase().orEmpty()
                    if (!isSupportedFormat(mime, displayName)) continue

                    val id = cursor.getLong(idCol)
                    val rawTitle = cursor.getString(titleCol)?.trim().orEmpty()
                    val title = rawTitle.ifBlank {
                        displayName.substringBeforeLast('.').ifBlank { tr("Titre local", "Local track") }
                    }
                    val rawArtist = cursor.getString(artistCol)?.trim().orEmpty()
                    val artist = if (rawArtist.isBlank() || rawArtist == MediaStore.UNKNOWN_STRING) {
                        tr("Artiste inconnu", "Unknown artist")
                    } else {
                        rawArtist
                    }
                    val album = cursor.getString(albumCol)?.trim()?.takeUnless {
                        it.isBlank() || it == MediaStore.UNKNOWN_STRING
                    }
                    val albumId = cursor.getLong(albumIdCol)
                    val durationSeconds = (cursor.getLong(durationCol) / 1000L).toInt().takeIf { it > 0 }
                    val artworkUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(AlbumArtBaseUri, albumId).toString()
                    } else {
                        null
                    }

                    tracks += YtTrack(
                        id = "$LocalIdPrefix$id",
                        title = title,
                        artists = artist,
                        album = album,
                        thumbnail = artworkUri,
                        durationSeconds = durationSeconds,
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(Tag, "Missing audio permission during local scan", e)
        } catch (e: Exception) {
            Log.w(Tag, "Local audio scan failed: ${e.message}", e)
        }

        tracks
    }

    private fun isSupportedFormat(mime: String, displayName: String): Boolean {
        if (mime in SupportedMimeTypes) return true
        val ext = displayName.substringAfterLast('.', "")
        return ext in SupportedExtensions
    }

    companion object {
        private const val Tag = "LocalAudioScanner"
        const val LocalIdPrefix = "local://"
        private val AlbumArtBaseUri: Uri = "content://media/external/audio/albumart".toUri()

        private val SupportedMimeTypes = setOf(
            "audio/mpeg",
            "audio/mp3",
            "audio/mp4",
            "audio/x-m4a",
            "audio/m4a",
            "audio/flac",
            "audio/x-flac",
            "audio/ogg",
            "application/ogg",
            "audio/opus",
            "audio/wav",
            "audio/x-wav",
            "audio/aac",
        )

        private val SupportedExtensions = setOf(
            "mp3", "m4a", "flac", "ogg", "opus", "wav", "aac",
        )

        fun isLocal(track: YtTrack): Boolean = track.id.startsWith(LocalIdPrefix)

        fun isLocalId(trackId: String): Boolean = trackId.startsWith(LocalIdPrefix)

        /** Converts a `local://<mediaStoreId>` track ID back into a playable MediaStore content URI. */
        fun contentUri(trackId: String): Uri? {
            if (!trackId.startsWith(LocalIdPrefix)) return null
            val mediaId = trackId.removePrefix(LocalIdPrefix).toLongOrNull() ?: return null
            return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
        }
    }
}
