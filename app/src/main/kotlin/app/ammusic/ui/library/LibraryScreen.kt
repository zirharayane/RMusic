package app.ammusic.ui.library

import app.ammusic.youtube.tr

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ammusic.data.UserSettings
import app.ammusic.data.library.DownloadState
import app.ammusic.data.library.SmartPlaylist
import app.ammusic.data.library.SmartPlaylistsRepository
import app.ammusic.data.library.songCount
import app.ammusic.data.local.LocalAudioScanner
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch
import app.ammusic.ui.LibraryKind
import app.ammusic.ui.LibraryViewModel
import app.ammusic.ui.components.AmIcon
import app.ammusic.ui.components.AmIcons
import app.ammusic.ui.components.AmText
import app.ammusic.ui.components.Cover
import app.ammusic.ui.components.EmptyState
import app.ammusic.ui.components.IconButton
import app.ammusic.ui.components.ItemRow
import app.ammusic.ui.components.ItemTile
import app.ammusic.ui.components.LargeTitleScreen
import app.ammusic.ui.components.ListCoverSize
import app.ammusic.ui.components.LocalActions
import app.ammusic.ui.components.LocalDownloads
import app.ammusic.ui.components.ProgressRing
import app.ammusic.ui.components.SwipeToRemove
import app.ammusic.ui.components.SectionHeader
import app.ammusic.ui.components.TileCoverSize
import app.ammusic.ui.components.cascade
import app.ammusic.ui.components.hairlineBelow
import app.ammusic.ui.components.listRow
import app.ammusic.ui.components.pressable
import app.ammusic.ui.components.sharedKey
import app.ammusic.ui.detail.PillButton
import app.ammusic.ui.home.ProfileButton
import app.ammusic.ui.theme.AmTheme
import app.ammusic.youtube.model.YtItem
import app.ammusic.youtube.model.YtPlaylist
import app.ammusic.youtube.model.YtTrack
import kotlinx.coroutines.delay

private class Shelf(val kind: String, val label: String, val icon: ImageVector)

private val Shelves get() = listOf(
    Shelf(LibraryKind.Playlists, "Playlists", AmIcons.Playlist),
    Shelf(LibraryKind.Artists, tr("Artistes", "Artists"), AmIcons.Artist),
    Shelf(LibraryKind.Albums, "Albums", AmIcons.Album),
    Shelf(LibraryKind.Liked, tr("Titres aimés", "Liked songs"), AmIcons.Heart),
    Shelf(LibraryKind.Downloads, tr("Téléchargés", "Downloaded"), AmIcons.Download),
    Shelf(LibraryKind.History, tr("Historique", "History"), AmIcons.Clock),
    Shelf(LibraryKind.Recap, tr("Récap", "Recap"), AmIcons.Chart),
)

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LibraryExtrasEntryPoint {
    fun smartPlaylists(): SmartPlaylistsRepository
    fun localScanner(): LocalAudioScanner
}

private val CoreShelves get() = listOf(
    Shelf(LibraryKind.Playlists, "Playlists", AmIcons.Playlist),
    Shelf(LibraryKind.Artists, tr("Artistes", "Artists"), AmIcons.Artist),
    Shelf(LibraryKind.Albums, "Albums", AmIcons.Album),
)

@Composable
fun LibraryScreen(onProfile: () -> Unit, viewModel: LibraryViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val liked by viewModel.liked.collectAsStateWithLifecycle()
    val downloaded by viewModel.downloaded.collectAsStateWithLifecycle()
    val downloadBytes by viewModel.downloadBytes.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val settings by UserSettings.state.collectAsStateWithLifecycle()
    val actions = LocalActions.current

    val extras = remember(context.applicationContext) {
        EntryPointAccessors.fromApplication(context.applicationContext, LibraryExtrasEntryPoint::class.java)
    }
    var smartPlaylists by remember { mutableStateOf<List<SmartPlaylist>>(emptyList()) }
    var localTracks by remember { mutableStateOf<List<YtTrack>>(emptyList()) }
    var showLocalList by rememberSaveable { mutableStateOf(false) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scope.launch {
                localTracks = extras.localScanner().scan()
                showLocalList = true
            }
        }
    }

    LaunchedEffect(account) { viewModel.refresh() }
    LaunchedEffect(liked.size, history.size) {
        smartPlaylists = extras.smartPlaylists().load()
    }
    LaunchedEffect(Unit) {
        if (extras.localScanner().hasPermission()) {
            localTracks = extras.localScanner().scan()
        }
    }

    LargeTitleScreen(title = tr("Bibliothèque", "Library"), trailing = { ProfileButton(onProfile) }) {
        // 2x2 Liquid Glass Bento Grid
        item(key = "bento", contentType = "bento") {
            LibraryBentoGrid(
                likedCount = liked.size,
                autoDownloadLiked = settings.autoDownloadLiked,
                downloadCount = downloaded.size,
                downloadBytes = downloadBytes,
                historyCount = history.size,
                onLiked = { actions.openLibrary(LibraryKind.Liked) },
                onDownloads = { actions.openLibrary(LibraryKind.Downloads) },
                onHistory = { actions.openLibrary(LibraryKind.History) },
                onRecap = { actions.openLibrary(LibraryKind.Recap) },
            )
        }

        // Core Navigation Rows (Playlists, Artists, Albums + On This Phone MP3)
        itemsIndexed(CoreShelves, key = { _, shelf -> shelf.kind }, contentType = { _, _ -> "shelf" }) { _, shelf ->
            ShelfRow(shelf, divided = true) { actions.openLibrary(shelf.kind) }
        }
        item(key = "localAudio", contentType = "localAudio") {
            val hasPerm = extras.localScanner().hasPermission()
            LocalAudioRow(
                count = localTracks.size,
                hasPermission = hasPerm,
                expanded = showLocalList,
                onClick = {
                    if (!hasPerm) {
                        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            android.Manifest.permission.READ_MEDIA_AUDIO
                        } else {
                            android.Manifest.permission.READ_EXTERNAL_STORAGE
                        }
                        audioPermissionLauncher.launch(perm)
                    } else {
                        scope.launch {
                            localTracks = extras.localScanner().scan()
                            showLocalList = !showLocalList
                        }
                    }
                },
            )
        }
        if (showLocalList && localTracks.isNotEmpty()) {
            item(key = "localHeader", contentType = "localHeader") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillButton(tr("Lire tout", "Play all"), AmIcons.Play, filled = true, enabled = true, onClick = { actions.playAll(localTracks, 0, false) }, modifier = Modifier.weight(1f))
                    PillButton(tr("Aléatoire", "Shuffle"), AmIcons.Shuffle, filled = false, enabled = true, onClick = { actions.playAll(localTracks, 0, true) }, modifier = Modifier.weight(1f))
                }
            }
            itemsIndexed(localTracks, key = { _, t -> "local:${t.id}" }, contentType = { _, _ -> "localTrack" }) { idx, track ->
                ItemRow(
                    item = track,
                    origin = "library:local",
                    modifier = Modifier.fillMaxWidth().animateItem().listRow(),
                    onClick = { actions.playAll(localTracks, idx, null) },
                )
            }
        }

        // Smart Auto-Playlists (#22)
        if (smartPlaylists.isNotEmpty()) {
            item(key = "smartHeader", contentType = "header") {
                SectionHeader(tr("Playlists intelligentes", "Smart Auto-Playlists"), top = 26.dp)
            }
            item(key = "smartStrip", contentType = "smartStrip") {
                SmartPlaylistsStrip(smartPlaylists) { playlist ->
                    actions.playAll(playlist.tracks, 0, null)
                }
            }
        }

        if (recent.isNotEmpty()) {
            item(key = "recentHeader", contentType = "header") { SectionHeader(tr("Ajouts récents", "Recently added")) }
            tileGrid(recent, "library")
        } else {
            item(key = "empty", contentType = "text") {
                EmptyState(AmIcons.Library, tr("Bibliothèque vide", "Your library is empty"), text = tr("Ajoutez des albums, des playlists ou des artistes.", "Add albums, playlists or artists."))
            }
        }
    }
}

@Composable
private fun LibraryBentoGrid(
    likedCount: Int,
    autoDownloadLiked: Boolean,
    downloadCount: Int,
    downloadBytes: Long,
    historyCount: Int,
    onLiked: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onRecap: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Liked Songs — warm orange tinted glass card
            BentoCard(
                modifier = Modifier.weight(1f),
                backgroundBrush = Brush.linearGradient(
                    listOf(Color(0x3DFF6B00), Color(0x1AFF8533), AmTheme.colors.surface.copy(alpha = 0.85f)),
                ),
                borderColor = Color(0x55FF6B00),
                icon = AmIcons.HeartFilled,
                iconTint = Color(0xFFFF6B00),
                title = tr("Titres aimés", "Liked Songs"),
                subtitle = songCount(likedCount),
                badge = if (autoDownloadLiked) tr("AUTO", "AUTO") else null,
                onClick = onLiked,
            )
            // Downloads — cool glass card
            BentoCard(
                modifier = Modifier.weight(1f),
                backgroundBrush = Brush.linearGradient(
                    listOf(Color(0x2E0EA5E9), Color(0x1438BDF8), AmTheme.colors.surface.copy(alpha = 0.85f)),
                ),
                borderColor = Color(0x4438BDF8),
                icon = AmIcons.Download,
                iconTint = Color(0xFF38BDF8),
                title = tr("Téléchargés", "Downloads"),
                subtitle = if (downloadCount > 0) "$downloadCount · ${storageSize(downloadBytes)}" else tr("Hors ligne", "Offline ready"),
                onClick = onDownloads,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // History — sleek neutral glass card
            BentoCard(
                modifier = Modifier.weight(1f),
                backgroundBrush = Brush.linearGradient(
                    listOf(AmTheme.colors.surfaceHigh.copy(alpha = 0.9f), AmTheme.colors.surface.copy(alpha = 0.85f)),
                ),
                borderColor = AmTheme.colors.hairline,
                icon = AmIcons.Clock,
                iconTint = AmTheme.colors.text,
                title = tr("Historique", "History"),
                subtitle = if (historyCount > 0) tr("$historyCount récents", "$historyCount recent") else tr("Récemment écoutés", "Recently played"),
                onClick = onHistory,
            )
            // Wrapped / Recap — vibrant ambient gradient card
            BentoCard(
                modifier = Modifier.weight(1f),
                backgroundBrush = Brush.linearGradient(
                    listOf(Color(0xFFFF6B00), Color(0xFFE0457B), Color(0xFF7B3FE4)),
                ),
                borderColor = Color(0x44FFFFFF),
                icon = AmIcons.Chart,
                iconTint = Color.White,
                title = tr("Wrapped", "Wrapped"),
                subtitle = tr("Ouvrir la story", "Open story"),
                contentColor = Color.White,
                subtitleColor = Color(0xE0FFFFFF),
                onClick = onRecap,
            )
        }
    }
}

@Composable
private fun BentoCard(
    modifier: Modifier,
    backgroundBrush: Brush,
    borderColor: Color,
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    badge: String? = null,
    contentColor: Color = AmTheme.colors.text,
    subtitleColor: Color = AmTheme.colors.textSecondary,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .height(116.dp)
            .clip(shape)
            .background(backgroundBrush)
            .border(0.85.dp, borderColor, shape)
            .pressable(scale = 0.95f, haptic = true, label = title, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (contentColor == Color.White) Color(0x33FFFFFF) else iconTint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                AmIcon(icon, tint = iconTint, size = 18.dp)
            }
            if (badge != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFFFF6B00), Color(0xFFFF9248))))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    AmText(
                        badge,
                        style = AmTheme.type.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.08.em),
                        color = Color.White,
                    )
                }
            }
        }
        Column {
            AmText(title, style = AmTheme.type.headline.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = contentColor, maxLines = 1)
            AmText(subtitle, style = AmTheme.type.caption.copy(fontSize = 12.sp), color = subtitleColor, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun LocalAudioRow(
    count: Int,
    hasPermission: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val colors = AmTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(scale = 0.98f, label = tr("Sur ce téléphone", "On This Phone"), onClick = onClick)
            .height(54.dp)
            .padding(start = 20.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            AmIcon(AmIcons.Album, tint = colors.accent, size = 19.dp)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            AmText(
                text = tr("Sur ce téléphone (MP3)", "On This Phone (MP3)"),
                style = AmTheme.type.body.copy(fontSize = 18.sp, lineHeight = 22.sp),
                maxLines = 1,
            )
            AmText(
                text = when {
                    !hasPermission -> tr("Autoriser l'accès audio", "Tap to grant audio access")
                    count > 0 -> tr("${songCount(count)} locaux", "${songCount(count)} local")
                    else -> tr("Scanner les fichiers audio", "Tap to scan local audio")
                },
                style = AmTheme.type.caption,
                color = colors.textSecondary,
                maxLines = 1,
            )
        }
        AmIcon(
            if (expanded) AmIcons.ChevronDown else AmIcons.ChevronRight,
            tint = colors.textTertiary,
            size = 15.dp,
        )
    }
}

@Composable
private fun SmartPlaylistsStrip(playlists: List<SmartPlaylist>, onPlay: (SmartPlaylist) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(playlists, key = { it.id }) { smart ->
            val accent = Color(smart.accentHex)
            Column(
                modifier = Modifier
                    .width(164.dp)
                    .height(106.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(accent.copy(alpha = 0.34f), AmTheme.colors.surface.copy(alpha = 0.92f)),
                        ),
                    )
                    .border(0.85.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .pressable(scale = 0.95f, haptic = true, label = smart.title) { onPlay(smart) }
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AmText(
                        text = tr("AUTO", "AUTO"),
                        style = AmTheme.type.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.1.em),
                        color = accent,
                    )
                    AmIcon(AmIcons.Play, tint = accent, size = 14.dp)
                }
                Column {
                    AmText(smart.title, style = AmTheme.type.headline.copy(fontSize = 15.sp), maxLines = 1)
                    AmText(
                        text = songCount(smart.tracks.size),
                        style = AmTheme.type.caption,
                        color = AmTheme.colors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfRow(shelf: Shelf, divided: Boolean, onClick: () -> Unit) {
    val colors = AmTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(scale = 0.98f, label = shelf.label, onClick = onClick)
            .height(50.dp)
            .hairlineBelow(if (divided) colors.hairline else Color.Transparent, 64.dp)
            .padding(start = 20.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
            AmIcon(shelf.icon, tint = colors.accent, size = 26.dp)
        }
        AmText(
            text = shelf.label,
            style = AmTheme.type.body.copy(fontSize = 20.sp, lineHeight = 25.sp),
            maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = 14.dp),
        )
        AmIcon(AmIcons.ChevronRight, tint = colors.textTertiary, size = 15.dp)
    }
}


private fun LazyListScope.tileGrid(items: List<YtItem>, origin: String) {
    items(items.chunked(2), key = { it.first().key }, contentType = { "tiles" }) { pair ->
        val actions = LocalActions.current
        Row(
            Modifier.fillMaxWidth().animateItem().padding(start = 20.dp, end = 20.dp, bottom = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            pair.forEach { item ->
                ItemTile(item, origin, Modifier.weight(1f)) { actions.open(item, origin, TileCoverSize) }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
fun LibraryListScreen(kind: String, viewModel: LibraryViewModel = hiltViewModel()) {
    val actions = LocalActions.current
    val origin = "library:$kind"
    val shelf = Shelves.first { it.kind == kind }
    val liked by viewModel.liked.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val downloaded by viewModel.downloaded.collectAsStateWithLifecycle()
    val downloadBytes by viewModel.downloadBytes.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val newPlaylist = {
        actions.prompt(tr("Nouvelle playlist", "New playlist"), "", null) { title ->
            viewModel.createPlaylist(title) { id -> actions.open(YtPlaylist(id, title, "", null, editable = true), origin, ListCoverSize) }
        }
    }
    val importPlaylist = {
        actions.promptCustom(
            tr("Importer une playlist", "Import playlist"),
            "",
            null,
            tr("Collez le lien Spotify ou YouTube...", "Paste Spotify or YouTube link..."),
            tr("Importer", "Import"),
        ) { url ->
            viewModel.importPlaylist(url) { id ->
                actions.open(YtPlaylist(id, tr("Playlist importée", "Imported Playlist"), "", null, editable = true), origin, ListCoverSize)
            }
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val key = query.searchKey()
    fun <T : YtItem> List<T>.matching(): List<T> = if (key.isEmpty()) this else filter { (it.title + " " + it.subtitle).searchKey().contains(key) }
    val source: List<YtItem> = when (kind) {
        LibraryKind.Liked -> liked
        LibraryKind.Downloads -> downloaded
        LibraryKind.History -> history
        LibraryKind.Albums -> albums
        LibraryKind.Artists -> artists
        else -> playlists
    }
    var settled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(600)
        settled = true
    }

    LargeTitleScreen(
        title = shelf.label,
        leading = { IconButton(AmIcons.ChevronLeft, label = tr("Retour", "Back"), onClick = actions.back) },
        trailing = {
            when {
                kind == LibraryKind.Liked -> {
                    val autoOn = UserSettings.current.autoDownloadLiked
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(end = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (autoOn) AmTheme.colors.accent else AmTheme.colors.surface)
                                .pressable(haptic = true, label = if (autoOn) "Auto-download ON" else "Auto-download OFF") {
                                    val next = !autoOn
                                    UserSettings.update { copy(autoDownloadLiked = next) }
                                    if (next && liked.isNotEmpty()) {
                                        actions.download(liked)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                AmIcon(
                                    AmIcons.Download,
                                    tint = if (autoOn) Color.White else AmTheme.colors.textSecondary,
                                    size = 15.dp,
                                )
                                AmText(
                                    text = if (autoOn) tr("AUTO ACTIF", "AUTO ON") else tr("AUTO", "AUTO"),
                                    style = AmTheme.type.footnote.copy(fontWeight = FontWeight.Bold),
                                    color = if (autoOn) Color.White else AmTheme.colors.textSecondary,
                                )
                            }
                        }
                        if (liked.isNotEmpty()) {
                            IconButton(
                                AmIcons.Download,
                                label = tr("Tout télécharger", "Download all"),
                                onClick = { actions.download(liked) },
                                tint = AmTheme.colors.accent,
                                iconSize = 22.dp,
                            )
                        }
                    }
                }
                kind == LibraryKind.History && history.isNotEmpty() ->
                    IconButton(AmIcons.Trash, label = tr("Effacer l'historique", "Clear history"), onClick = viewModel::clearHistory, tint = AmTheme.colors.textSecondary)
            }
        },
    ) {
        if (source.size > 1 || query.isNotEmpty()) {
            item(key = "filter", contentType = "filter") { FilterField(query, { query = it }, Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 10.dp)) }
        }
        if (key.isNotEmpty() && source.matching().isEmpty()) {
            item(key = "noMatch") { EmptyState(AmIcons.Search, tr("Aucun résultat", "No results"), text = tr("Rien ne correspond à « $query ».", "Nothing matches “$query”.")) }
            return@LargeTitleScreen
        }
        when (kind) {
            LibraryKind.Liked -> tracks(liked.matching(), origin, AmIcons.Heart, tr("Aucun titre aimé", "No liked songs"))
            LibraryKind.Downloads -> downloads(downloaded.matching(), downloadBytes, origin, viewModel::removeDownloads)
            LibraryKind.History -> tracks(history.matching(), origin, AmIcons.Clock, tr("Historique vide", "No history"))
            LibraryKind.Albums -> {
                if (albums.isEmpty()) item(key = "empty") { EmptyState(AmIcons.Album, tr("Aucun album", "No albums")) }
                item(key = "top") { Spacer(Modifier.height(12.dp)) }
                tileGrid(albums.matching(), origin)
            }
            LibraryKind.Artists -> {
                if (artists.isEmpty()) item(key = "empty") { EmptyState(AmIcons.Artist, tr("Aucun artiste suivi", "No followed artists")) }
                rows(artists.matching(), origin)
            }
            else -> {
                if (key.isEmpty()) {
                    item(key = "new", contentType = "new") { NewPlaylistRow(newPlaylist, Modifier.cascade(0, enabled = !settled)) }
                    item(key = "import", contentType = "import") { ImportPlaylistRow(importPlaylist, Modifier.cascade(1, enabled = !settled)) }
                }
                itemsIndexed(playlists.matching(), key = { _, playlist -> playlist.key }, contentType = { _, _ -> "playlist" }) { index, playlist ->
                    PlaylistRow(playlist, origin, Modifier.animateItem().cascade(index + 1, enabled = !settled))
                }
            }
        }
    }
}

private fun LazyListScope.rows(items: List<YtItem>, origin: String) {
    items(items, key = { it.key }, contentType = { "row" }) { item ->
        ItemRow(item, origin, Modifier.fillMaxWidth().animateItem().listRow())
    }
}

private fun LazyListScope.tracks(tracks: List<YtTrack>, origin: String, emptyIcon: ImageVector, emptyTitle: String) {
    if (tracks.isEmpty()) {
        item(key = "empty") { EmptyState(emptyIcon, emptyTitle) }
        return
    }
    item(key = "buttons", contentType = "buttons") {
        val actions = LocalActions.current
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(tr("Lecture", "Play"), AmIcons.Play, filled = true, enabled = true, onClick = { actions.playAll(tracks, 0, false) }, modifier = Modifier.weight(1f))
            PillButton(tr("Aléatoire", "Shuffle"), AmIcons.Shuffle, filled = false, enabled = true, onClick = { actions.playAll(tracks, 0, true) }, modifier = Modifier.weight(1f))
        }
    }
    itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
        val actions = LocalActions.current
        ItemRow(
            item = track,
            origin = origin,
            modifier = Modifier.fillMaxWidth().animateItem().listRow(),
            onClick = { actions.playAll(tracks, index, null) },
        )
    }
}

@Composable
private fun NewPlaylistRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AmTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .pressable(scale = 0.98f, haptic = true, label = tr("Nouvelle playlist", "New playlist"), onClick = onClick)
            .hairlineBelow(colors.hairline, 106.dp)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(9.dp)).background(colors.surface), contentAlignment = Alignment.Center) {
            AmIcon(AmIcons.Plus, tint = colors.accent, size = 28.dp)
        }
        AmText(tr("Nouvelle playlist…", "New playlist…"), color = colors.accent, modifier = Modifier.padding(start = 14.dp))
    }
}


@Composable
private fun ImportPlaylistRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AmTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .pressable(scale = 0.98f, haptic = true, label = tr("Importer une playlist", "Import playlist"), onClick = onClick)
            .hairlineBelow(colors.hairline, 106.dp)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(9.dp)).background(colors.surface), contentAlignment = Alignment.Center) {
            AmIcon(AmIcons.Download, tint = colors.accent, size = 26.dp)
        }
        AmText(tr("Importer une playlist (Spotify, YouTube)…", "Import playlist (Spotify, YouTube)…"), color = colors.accent, modifier = Modifier.padding(start = 14.dp))
    }
}

@Composable
private fun PlaylistRow(playlist: YtPlaylist, origin: String, modifier: Modifier = Modifier) {
    val colors = AmTheme.colors
    val actions = LocalActions.current
    Row(
        modifier
            .fillMaxWidth()
            .pressable(scale = 0.98f) { actions.open(playlist, origin, ListCoverSize) }
            .hairlineBelow(colors.hairline, 106.dp)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(
            url = playlist.thumbnail,
            modifier = Modifier.size(72.dp),
            corner = 9.dp,
            requestSize = ListCoverSize,
            sharedKey = sharedKey(origin, playlist),
            glyph = AmIcons.Playlist,
        )
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            AmText(playlist.title, style = AmTheme.type.body.copy(fontWeight = FontWeight.Medium), maxLines = 1)
            if (playlist.subtitle.isNotBlank()) {
                AmText(playlist.subtitle, style = AmTheme.type.footnote, color = colors.textSecondary, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
        AmIcon(AmIcons.ChevronRight, tint = colors.textTertiary, size = 18.dp)
    }
}

private fun LazyListScope.downloads(tracks: List<YtTrack>, bytes: Long, origin: String, onRemove: (Collection<String>) -> Unit) {
    item(key = "downloadStatus", contentType = "status") { DownloadStatus(tracks.size, bytes) }
    if (tracks.isEmpty()) {
        item(key = "empty") {
            EmptyState(AmIcons.Download, tr("Aucun téléchargement", "No downloads"), text = tr("Pour écouter sans connexion.", "To listen offline."))
        }
        return
    }
    item(key = "buttons", contentType = "buttons") {
        val actions = LocalActions.current
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(tr("Lecture", "Play"), AmIcons.Play, filled = true, enabled = true, onClick = { actions.playAll(tracks, 0, false) }, modifier = Modifier.weight(1f))
            PillButton(tr("Aléatoire", "Shuffle"), AmIcons.Shuffle, filled = false, enabled = true, onClick = { actions.playAll(tracks, 0, true) }, modifier = Modifier.weight(1f))
        }
    }
    itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
        val actions = LocalActions.current
        SwipeToRemove(onRemove = { onRemove(listOf(track.id)) }, modifier = Modifier.fillMaxWidth().animateItem()) {
            ItemRow(
                item = track,
                origin = origin,
                modifier = Modifier.fillMaxWidth().listRow(),
                onClick = { actions.playAll(tracks, index, null) },
            )
        }
    }
}

@Composable
private fun DownloadStatus(count: Int, bytes: Long) {
    val colors = AmTheme.colors
    val context = LocalContext.current
    val info = LocalDownloads.current
    val settings by UserSettings.state.collectAsStateWithLifecycle()
    val pending = info.states.count { it.value == DownloadState.Queued || it.value == DownloadState.Running }
    val running = info.running.values.firstOrNull()
    val waiting = pending > 0 && running == null && settings.downloadOnWifi && UserSettings.onMeteredNetwork(context)
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AmText(
            text = listOf(songCount(count), storageSize(bytes)).joinToString(" · "),
            style = AmTheme.type.subhead,
            color = colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        if (pending > 0) {
            if (running != null) ProgressRing(running, colors.accent, Modifier.size(16.dp), stroke = 2.dp)
            AmText(
                text = when {
                    waiting -> tr("En attente du Wi-Fi", "Waiting for Wi-Fi")
                    else -> tr("$pending en cours", "$pending in progress")
                },
                style = AmTheme.type.subhead,
                color = colors.accent,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

fun storageSize(bytes: Long): String {
    val megabytes = bytes / (1024f * 1024f)
    return when {
        megabytes >= 1024f -> "${"%.1f".format(megabytes / 1024f)}" + tr(" Go", " GB")
        else -> "${megabytes.toInt()}" + tr(" Mo", " MB")
    }
}

private val Marks = Regex("\\p{M}+")

private fun String.searchKey(): String =
    Marks.replace(java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFD), "").lowercase().trim()

@Composable
internal fun FilterField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = tr("Rechercher", "Search")) {
    val colors = AmTheme.colors
    val focus = LocalFocusManager.current
    Row(
        modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(colors.text.copy(alpha = 0.08f))
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AmIcon(AmIcons.Search, tint = colors.textSecondary, size = 18.dp)
        Box(Modifier.padding(start = 8.dp).weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) AmText(placeholder, color = colors.textTertiary, maxLines = 1)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = AmTheme.type.body.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(AmIcons.Close, label = tr("Effacer", "Clear"), onClick = { onChange("") }, tint = colors.textSecondary, iconSize = 16.dp)
        }
    }
}
