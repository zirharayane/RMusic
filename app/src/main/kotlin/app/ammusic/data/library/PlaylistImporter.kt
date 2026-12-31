package app.ammusic.data.library

import android.util.Base64
import android.util.Log
import app.ammusic.youtube.YouTubeMusic
import app.ammusic.youtube.model.YtSearchFilter
import app.ammusic.youtube.model.YtTrack
import app.ammusic.youtube.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ImportResult {
    data class Success(val playlistId: String, val trackCount: Int, val title: String) : ImportResult
    data class Error(val message: String) : ImportResult
}

@Singleton
class PlaylistImporter @Inject constructor(
    private val library: LibraryRepository,
) {
    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    data class RawItem(val title: String, val artist: String)

    suspend fun importFromUrl(url: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): ImportResult = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        when {
            trimmed.contains("spotify") || trimmed.contains("spoti.fi") -> importSpotify(trimmed, onProgress)
            trimmed.contains("youtube") || trimmed.contains("youtu.be") -> importYouTube(trimmed)
            trimmed.contains("music.apple.com") -> importAppleMusic(trimmed, onProgress)
            trimmed.contains("soundcloud.com") -> importSoundCloud(trimmed, onProgress)
            trimmed.contains("deezer.com") || trimmed.contains("deezer.page.link") -> importDeezer(trimmed, onProgress)
            else -> ImportResult.Error(
                tr(
                    "Lien non supporté (Spotify, YouTube, Apple Music, SoundCloud ou Deezer requis)",
                    "Unsupported link (Spotify, YouTube, Apple Music, SoundCloud, or Deezer required)",
                ),
            )
        }
    }

    private suspend fun importSpotify(url: String, onProgress: (Int, Int) -> Unit): ImportResult = withContext(Dispatchers.IO) {
        var resolvedUrl = url
        val hadInviteParam = url.contains("pt=") || url.contains("pi=")

        // 1. Extract pure URL from surrounding text if any
        val linkMatcher = Pattern.compile("https?://[^\\s]+").matcher(resolvedUrl)
        if (linkMatcher.find()) {
            resolvedUrl = linkMatcher.group(0) ?: resolvedUrl
        }

        // 2. Resolve short links (e.g. spotify.link/xyz or spoti.fi/xyz)
        if (resolvedUrl.contains("spotify.link") || resolvedUrl.contains("spoti.fi")) {
            try {
                val req = Request.Builder()
                    .url(resolvedUrl)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .build()
                client.newCall(req).execute().use { res ->
                    resolvedUrl = res.request.url.toString()
                }
            } catch (e: Exception) {
                Log.w("PlaylistImporter", "Failed to resolve shortlink: ${e.message}")
            }
        }

        // 3. Extract Spotify Playlist or Album ID
        val idMatcher = Pattern.compile("(?:playlist|album)[/:]([a-zA-Z0-9_-]+)").matcher(resolvedUrl)
        if (!idMatcher.find()) {
            Log.e("PlaylistImporter", "Could not find playlist or album ID in: $resolvedUrl")
            return@withContext ImportResult.Error(tr("Lien Spotify non reconnu (playlist ou album requis)", "Unrecognized Spotify link (playlist or album required)"))
        }

        val entityId = idMatcher.group(1) ?: return@withContext ImportResult.Error(tr("Identifiant Spotify manquant", "Missing Spotify ID"))
        val isAlbum = resolvedUrl.contains("/album") || resolvedUrl.contains(":album:")
        val entityType = if (isAlbum) "album" else "playlist"

        var playlistName: String = if (isAlbum) "Spotify Album" else "Spotify Playlist"
        val rawTracks = mutableListOf<RawItem>()

        // 4. If Album, primary extraction is via Spotify Embed page (__NEXT_DATA__)
        if (isAlbum) {
            try {
                val embedUrl = "https://open.spotify.com/embed/album/$entityId"
                val req = Request.Builder()
                    .url(embedUrl)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .build()

                val html = client.newCall(req).execute().use { it.body?.string() }
                if (html != null) {
                    val jsonMatcher = Pattern.compile("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>").matcher(html)
                    if (jsonMatcher.find()) {
                        val nextDataJson = jsonMatcher.group(1)
                        if (!nextDataJson.isNullOrBlank()) {
                        val parsed = json.parseToJsonElement(nextDataJson).jsonObject
                        val entity = parsed["props"]?.jsonObject
                            ?.get("pageProps")?.jsonObject
                            ?.get("state")?.jsonObject
                            ?.get("data")?.jsonObject
                            ?.get("entity")?.jsonObject

                        val foundName = entity?.get("title")?.jsonPrimitive?.contentOrNull
                            ?: entity?.get("name")?.jsonPrimitive?.contentOrNull
                        if (!foundName.isNullOrBlank()) {
                            playlistName = foundName
                        }

                        val trackList = entity?.get("trackList")?.jsonArray
                        if (trackList != null) {
                            for (element in trackList) {
                                val obj = element.jsonObject
                                val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: continue
                                val subtitle = obj["subtitle"]?.jsonPrimitive?.contentOrNull ?: ""
                                rawTracks.add(RawItem(title, subtitle))
                            }
                        }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("PlaylistImporter", "Album embed scrape failed: ${e.message}")
            }
        } else {
            // 5. If Playlist, primary extraction: Fetch clean playlist page and decode initialState base64
            try {
                val pageUrl = "https://open.spotify.com/playlist/$entityId"
                val req = Request.Builder()
                    .url(pageUrl)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build()

                val html = client.newCall(req).execute().use { it.body?.string() }
                if (html != null) {
                    val stateMatcher = Pattern.compile("<script id=\"initialState\"[^>]*>(.*?)</script>").matcher(html)
                    if (stateMatcher.find()) {
                        val base64Data = stateMatcher.group(1)
                        if (!base64Data.isNullOrBlank()) {
                        val decodedBytes = Base64.decode(base64Data, Base64.DEFAULT)
                        val jsonString = String(decodedBytes, Charsets.UTF_8)
                        val root = json.parseToJsonElement(jsonString).jsonObject

                        val itemsObj = root["entities"]?.jsonObject?.get("items")?.jsonObject
                        val playlistObj = itemsObj?.values?.firstOrNull()?.jsonObject

                        val foundName = playlistObj?.get("name")?.jsonPrimitive?.contentOrNull
                        if (!foundName.isNullOrBlank()) {
                            playlistName = foundName
                        }

                        val contentItems = playlistObj?.get("content")?.jsonObject?.get("items")?.jsonArray
                        if (contentItems != null) {
                            for (item in contentItems) {
                                val data = item.jsonObject["itemV2"]?.jsonObject?.get("data")?.jsonObject
                                val title = data?.get("name")?.jsonPrimitive?.contentOrNull
                                if (!title.isNullOrBlank()) {
                                    val artistsArray = data["artists"]?.jsonObject?.get("items")?.jsonArray
                                    val artist = artistsArray?.mapNotNull {
                                        it.jsonObject["profile"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                                    }?.joinToString(", ") ?: ""
                                    rawTracks.add(RawItem(title, artist))
                                }
                            }
                        }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("PlaylistImporter", "initialState scrape failed: ${e.message}")
            }

            // 6. Secondary fallback for Playlist: Spotify Embed page (__NEXT_DATA__)
            if (rawTracks.isEmpty()) {
                try {
                    val embedUrl = "https://open.spotify.com/embed/playlist/$entityId"
                    val req = Request.Builder()
                        .url(embedUrl)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                        .build()

                    val html = client.newCall(req).execute().use { it.body?.string() }
                    if (html != null) {
                        val jsonMatcher = Pattern.compile("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>").matcher(html)
                        if (jsonMatcher.find()) {
                            val nextDataJson = jsonMatcher.group(1)
                            if (!nextDataJson.isNullOrBlank()) {
                            val parsed = json.parseToJsonElement(nextDataJson).jsonObject
                            val entity = parsed["props"]?.jsonObject
                                ?.get("pageProps")?.jsonObject
                                ?.get("state")?.jsonObject
                                ?.get("data")?.jsonObject
                                ?.get("entity")?.jsonObject

                            val foundName = entity?.get("title")?.jsonPrimitive?.contentOrNull
                                ?: entity?.get("name")?.jsonPrimitive?.contentOrNull
                            if (!foundName.isNullOrBlank()) {
                                playlistName = foundName
                            }

                            val trackList = entity?.get("trackList")?.jsonArray
                            if (trackList != null) {
                                for (element in trackList) {
                                    val obj = element.jsonObject
                                    val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: continue
                                    val subtitle = obj["subtitle"]?.jsonPrimitive?.contentOrNull ?: ""
                                    rawTracks.add(RawItem(title, subtitle))
                                }
                            }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w("PlaylistImporter", "Playlist embed scrape failed: ${e.message}")
                }
            }
        }

        // 7. Tertiary fallback for title: oEmbed
        if (playlistName == "Spotify Playlist" || playlistName == "Spotify Album") {
            try {
                val oembedUrl = "https://open.spotify.com/oembed?url=https://open.spotify.com/$entityType/$entityId"
                val req = Request.Builder().url(oembedUrl).build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string()
                    if (body != null) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        val oembedTitle = obj["title"]?.jsonPrimitive?.contentOrNull
                        if (!oembedTitle.isNullOrBlank()) playlistName = oembedTitle
                    }
                }
            } catch (e: Exception) {
                Log.w("PlaylistImporter", "Spotify oEmbed lookup failed: ${e.message}")
            }
        }

        if (rawTracks.isEmpty()) {
            Log.e("PlaylistImporter", "No tracks found for Spotify $entityType: $entityId")
            return@withContext if (hadInviteParam) {
                ImportResult.Error(tr("Cette playlist Spotify est privée ou une invitation collaborative (connexion Spotify requise)", "This Spotify playlist is private or a collaborative invite (requires Spotify login)"))
            } else {
                ImportResult.Error(tr("Aucun titre trouvé dans ce lien Spotify", "No tracks found in this Spotify link"))
            }
        }

        Log.i("PlaylistImporter", "Found ${rawTracks.size} tracks for '$playlistName', matching on YouTube Music...")
        matchAndSavePlaylist(playlistName, rawTracks, onProgress)
    }

    private suspend fun importAppleMusic(url: String, onProgress: (Int, Int) -> Unit): ImportResult = withContext(Dispatchers.IO) {
        val cleanUrl = extractFirstUrl(url)
        var playlistName = "Apple Music Playlist"
        val rawTracks = mutableListOf<RawItem>()

        try {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            val html = client.newCall(req).execute().use { it.body?.string() }
            if (html != null) {
                extractMetaTitle(html)?.let { metaTitle ->
                    playlistName = metaTitle
                        .removeSuffix(" - Apple Music")
                        .replace(" on Apple Music", "")
                        .trim()
                }

                // 1. Try JSON-LD structured metadata (common on Apple Music album/playlist/song pages)
                val ldMatcher = Pattern.compile(
                    "<script[^>]*type=\"application/ld\\+json\"[^>]*>(.*?)</script>",
                    Pattern.DOTALL,
                ).matcher(html)
                while (ldMatcher.find()) {
                    val ldJson = ldMatcher.group(1)?.trim() ?: continue
                    runCatching {
                        val root = json.parseToJsonElement(ldJson).jsonObject
                        root["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                            playlistName = it
                        }
                        val tracksArr = root["track"]?.jsonArray
                        if (tracksArr != null) {
                            for (el in tracksArr) {
                                val obj = el.jsonObject
                                val title = obj["name"]?.jsonPrimitive?.contentOrNull ?: continue
                                val artist = obj["byArtist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                                    ?: obj["byArtist"]?.jsonArray?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                                    ?: ""
                                rawTracks.add(RawItem(title, artist))
                            }
                        } else if (root["@type"]?.jsonPrimitive?.contentOrNull == "MusicRecording") {
                            val title = root["name"]?.jsonPrimitive?.contentOrNull
                            val artist = root["byArtist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: ""
                            if (!title.isNullOrBlank()) {
                                rawTracks.add(RawItem(title, artist))
                            }
                        }
                    }
                }

                // 2. Fallback: parse og:title as "Title by Artist" when page represents a single track
                if (rawTracks.isEmpty()) {
                    extractMetaTitle(html)?.let { ogTitle ->
                        val cleaned = ogTitle
                            .removeSuffix(" - Apple Music")
                            .replace(" on Apple Music", "")
                            .trim()
                        if (cleaned.contains(" by ")) {
                            val parts = cleaned.split(" by ", limit = 2)
                            rawTracks.add(RawItem(parts[0].trim(), parts[1].trim()))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("PlaylistImporter", "Apple Music scrape failed: ${e.message}")
        }

        if (rawTracks.isEmpty()) {
            return@withContext ImportResult.Error(
                tr("Aucun titre trouvé dans ce lien Apple Music", "No tracks found in this Apple Music link"),
            )
        }
        matchAndSavePlaylist(playlistName, rawTracks, onProgress)
    }

    private suspend fun importSoundCloud(url: String, onProgress: (Int, Int) -> Unit): ImportResult = withContext(Dispatchers.IO) {
        val resolvedUrl = resolveRedirect(extractFirstUrl(url))
        var playlistName = "SoundCloud Import"
        val rawTracks = mutableListOf<RawItem>()

        // 1. Try SoundCloud oEmbed for reliable title/author metadata
        var oembedAuthor = ""
        try {
            val encoded = java.net.URLEncoder.encode(resolvedUrl, "UTF-8")
            val req = Request.Builder()
                .url("https://soundcloud.com/oembed?format=json&url=$encoded")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string()
                if (body != null && res.isSuccessful) {
                    val obj = json.parseToJsonElement(body).jsonObject
                    obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                        playlistName = it
                    }
                    oembedAuthor = obj["author_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            }
        } catch (e: Exception) {
            Log.w("PlaylistImporter", "SoundCloud oEmbed failed: ${e.message}")
        }

        // 2. Try SoundCloud hydration JSON from HTML for full playlist/set tracklists
        try {
            val req = Request.Builder()
                .url(resolvedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .build()
            val html = client.newCall(req).execute().use { it.body?.string() }
            if (html != null) {
                val hydrationMatcher = Pattern.compile(
                    "window\\.__sc_hydration\\s*=\\s*(\\[.*?\\]);",
                    Pattern.DOTALL,
                ).matcher(html)
                if (hydrationMatcher.find()) {
                    val hydrationJson = hydrationMatcher.group(1)
                    if (!hydrationJson.isNullOrBlank()) {
                        val entries = json.parseToJsonElement(hydrationJson).jsonArray
                        for (entry in entries) {
                            val obj = entry.jsonObject
                            val hydratable = obj["hydratable"]?.jsonPrimitive?.contentOrNull
                            val data = obj["data"]?.jsonObject ?: continue
                            when (hydratable) {
                                "playlist" -> {
                                    data["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                                        playlistName = it
                                    }
                                    data["tracks"]?.jsonArray?.forEach { t ->
                                        val tObj = t.jsonObject
                                        val title = tObj["title"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                                        val artist = tObj["user"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
                                        rawTracks.add(RawItem(title, artist))
                                    }
                                }
                                "sound" -> if (rawTracks.isEmpty()) {
                                    val title = data["title"]?.jsonPrimitive?.contentOrNull
                                    val artist = data["user"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
                                    if (!title.isNullOrBlank()) {
                                        playlistName = title
                                        rawTracks.add(RawItem(title, artist))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("PlaylistImporter", "SoundCloud hydration scrape failed: ${e.message}")
        }

        // 3. Fallback: single track from oEmbed
        if (rawTracks.isEmpty() && playlistName != "SoundCloud Import") {
            val cleanedTitle = if (oembedAuthor.isNotBlank()) {
                playlistName.removeSuffix(" by $oembedAuthor").trim()
            } else {
                playlistName
            }
            rawTracks.add(RawItem(cleanedTitle, oembedAuthor))
        }

        if (rawTracks.isEmpty()) {
            return@withContext ImportResult.Error(
                tr("Aucun titre trouvé dans ce lien SoundCloud", "No tracks found in this SoundCloud link"),
            )
        }
        matchAndSavePlaylist(playlistName, rawTracks, onProgress)
    }

    private suspend fun importDeezer(url: String, onProgress: (Int, Int) -> Unit): ImportResult = withContext(Dispatchers.IO) {
        val resolvedUrl = resolveRedirect(extractFirstUrl(url))
        val idMatcher = Pattern.compile("(playlist|album|track)/([0-9]+)").matcher(resolvedUrl)
        if (!idMatcher.find()) {
            return@withContext ImportResult.Error(
                tr("Lien Deezer non reconnu (playlist, album ou titre requis)", "Unrecognized Deezer link (playlist, album, or track required)"),
            )
        }

        val entityType = idMatcher.group(1) ?: return@withContext ImportResult.Error(
            tr("Lien Deezer invalide", "Invalid Deezer link"),
        )
        val entityId = idMatcher.group(2) ?: return@withContext ImportResult.Error(
            tr("Identifiant Deezer manquant", "Missing Deezer ID"),
        )

        var playlistName = "Deezer ${entityType.replaceFirstChar { it.uppercase() }}"
        val rawTracks = mutableListOf<RawItem>()

        try {
            val req = Request.Builder()
                .url("https://api.deezer.com/$entityType/$entityId")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string()
                if (body != null && res.isSuccessful) {
                    val obj = json.parseToJsonElement(body).jsonObject
                    obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                        playlistName = it
                    }
                    if (entityType == "track") {
                        val artist = obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                        rawTracks.add(RawItem(playlistName, artist))
                    } else {
                        val albumArtist = obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val dataArr = obj["tracks"]?.jsonObject?.get("data")?.jsonArray
                        dataArr?.forEach { el ->
                            val tObj = el.jsonObject
                            val title = tObj["title"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                            val artist = tObj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: albumArtist
                            rawTracks.add(RawItem(title, artist))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("PlaylistImporter", "Deezer API lookup failed: ${e.message}")
        }

        if (rawTracks.isEmpty()) {
            // Fallback to Deezer oEmbed
            try {
                val encoded = java.net.URLEncoder.encode(resolvedUrl, "UTF-8")
                val req = Request.Builder()
                    .url("https://api.deezer.com/oembed?url=$encoded")
                    .build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string()
                    if (body != null && res.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        val title = obj["title"]?.jsonPrimitive?.contentOrNull
                        val author = obj["author_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (!title.isNullOrBlank()) {
                            playlistName = title
                            rawTracks.add(RawItem(title, author))
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("PlaylistImporter", "Deezer oEmbed fallback failed: ${e.message}")
            }
        }

        if (rawTracks.isEmpty()) {
            return@withContext ImportResult.Error(
                tr("Aucun titre trouvé dans ce lien Deezer", "No tracks found in this Deezer link"),
            )
        }
        matchAndSavePlaylist(playlistName, rawTracks, onProgress)
    }

    private suspend fun matchAndSavePlaylist(
        playlistName: String,
        rawTracks: List<RawItem>,
        onProgress: (Int, Int) -> Unit,
    ): ImportResult {
        val newPlaylistId = library.createPlaylist(playlistName)
            ?: return ImportResult.Error(tr("Impossible de créer la playlist locale", "Could not create local playlist"))
        val matchedTracks = mutableListOf<YtTrack>()

        for ((index, raw) in rawTracks.withIndex()) {
            onProgress(index + 1, rawTracks.size)
            try {
                val query = "${raw.title} ${raw.artist}".trim()
                val searchResult = YouTubeMusic.search(query, YtSearchFilter.Songs).getOrNull()
                val match = searchResult?.items?.filterIsInstance<YtTrack>()?.firstOrNull()
                if (match != null) {
                    matchedTracks.add(match)
                }
            } catch (e: Exception) {
                Log.w("PlaylistImporter", "Match failed for '${raw.title}': ${e.message}")
            }
        }

        if (matchedTracks.isNotEmpty()) {
            library.addAllToPlaylist(newPlaylistId, playlistName, matchedTracks)
        }

        Log.i("PlaylistImporter", "Successfully imported ${matchedTracks.size}/${rawTracks.size} tracks into '$playlistName'")
        return ImportResult.Success(newPlaylistId, matchedTracks.size, playlistName)
    }

    private fun extractFirstUrl(raw: String): String {
        val matcher = Pattern.compile("https?://[^\\s]+").matcher(raw)
        return if (matcher.find()) matcher.group(0) ?: raw else raw
    }

    private fun resolveRedirect(url: String): String = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()
        client.newCall(req).execute().use { res ->
            res.request.url.toString()
        }
    } catch (e: Exception) {
        Log.w("PlaylistImporter", "Redirect resolve failed for $url: ${e.message}")
        url
    }

    private fun extractMetaTitle(html: String): String? {
        val ogMatcher = Pattern.compile(
            "<meta[^>]*property=\"og:title\"[^>]*content=\"([^\"]+)\"",
            Pattern.CASE_INSENSITIVE,
        ).matcher(html)
        if (ogMatcher.find()) return ogMatcher.group(1)?.let(::decodeHtmlEntities)

        val titleMatcher = Pattern.compile(
            "<title[^>]*>(.*?)</title>",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL,
        ).matcher(html)
        return if (titleMatcher.find()) titleMatcher.group(1)?.let(::decodeHtmlEntities)?.trim() else null
    }

    private fun decodeHtmlEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private suspend fun importYouTube(url: String): ImportResult = withContext(Dispatchers.IO) {
        val listMatcher = Pattern.compile("[?&]list=([a-zA-Z0-9_-]+)").matcher(url)
        val videoMatcher = Pattern.compile("(?:[?&]v=|youtu\\.be/|/shorts/)([a-zA-Z0-9_-]{11})").matcher(url)
        val listId = if (listMatcher.find()) listMatcher.group(1) else null
        val videoId = if (videoMatcher.find()) videoMatcher.group(1) else null

        // Handle YouTube / YouTube Music auto-generated Mixes (list=RD... / RDAMVM...)
        if (listId != null && (listId.startsWith("RD") || listId.startsWith("RDAMVM"))) {
            val seed = videoId
                ?: listId.removePrefix("RDAMVM").removePrefix("RDMM").removePrefix("RD").takeIf { it.length >= 11 }?.take(11)
                ?: return@withContext ImportResult.Error(tr("Lien Mix YouTube invalide", "Invalid YouTube Mix link"))
            val mixTracks = YouTubeMusic.radio(seed).getOrNull().orEmpty()
            if (mixTracks.isEmpty()) {
                return@withContext ImportResult.Error(tr("Mix YouTube introuvable", "YouTube Mix not found"))
            }
            val title = mixTracks.firstOrNull()?.let { "Mix - ${it.title}" } ?: "YouTube Mix"
            val newPlaylistId = library.createPlaylist(title)
                ?: return@withContext ImportResult.Error(tr("Impossible de créer la playlist", "Could not create playlist"))
            library.addAllToPlaylist(newPlaylistId, title, mixTracks)
            return@withContext ImportResult.Success(newPlaylistId, mixTracks.size, title)
        }

        if (listId == null) {
            return@withContext ImportResult.Error(tr("Lien de playlist YouTube invalide", "Invalid YouTube playlist link"))
        }
        val page = YouTubeMusic.playlist(listId).getOrNull() ?: return@withContext ImportResult.Error(tr("Playlist YouTube introuvable", "YouTube playlist not found"))
        val newPlaylistId = library.createPlaylist(page.playlist.title) ?: return@withContext ImportResult.Error(tr("Impossible de créer la playlist", "Could not create playlist"))
        if (page.tracks.isNotEmpty()) {
            library.addAllToPlaylist(newPlaylistId, page.playlist.title, page.tracks)
        }
        ImportResult.Success(newPlaylistId, page.tracks.size, page.playlist.title)
    }
}
