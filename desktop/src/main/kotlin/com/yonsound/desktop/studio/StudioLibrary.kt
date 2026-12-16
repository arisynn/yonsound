package com.yonsound.desktop.studio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.engine.api.*

private enum class Shelf(val title: String, val empty: String, val hint: String) {
    Playlists("Playlist", "Belum ada playlist", "Impor playlist dari tautan YouTube Music atau akun Google."),
    Liked("Disukai", "Belum ada lagu favorit", "Tandai lagu dengan hati untuk menyimpannya di sini."),
    Recent("Riwayat", "Belum ada riwayat", "Lagu yang baru kamu putar akan muncul di sini."),
    Albums("Album", "Belum ada album", "Album yang kamu simpan akan muncul di sini."),
    Artists("Artis", "Belum ada artis", "Artis favoritmu akan muncul di sini.")
}

private enum class PlaylistInput { Create, Import }

/** UI only: the host owns IO, URL validation, loading/error state, playback and all writes. */
@Composable
internal fun StudioLibrary(
    library: LibraryState,
    onPlay: (List<TrackItem>, Int) -> Unit,
    onImportUrl: (String) -> Unit,
    onImportGoogle: () -> Unit,
    onRemovePlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
    onLike: ((TrackItem) -> Unit)? = null,
    onQueue: ((TrackItem) -> Unit)? = null,
    onCreatePlaylist: ((String) -> Unit)? = null,
    onAddToPlaylist: ((String, TrackItem) -> Unit)? = null,
    onAlbum: ((AlbumItem) -> Unit)? = null,
    onArtist: ((ArtistItem) -> Unit)? = null,
    loading: Boolean = false,
    error: String? = null,
    onRetry: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    var shelfName by rememberSaveable { mutableStateOf(Shelf.Playlists.name) }
    val shelf = Shelf.valueOf(shelfName)
    var playlistId by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var input by remember { mutableStateOf<PlaylistInput?>(null) }
    var removingId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<TrackItem?>(null) }
    val active = library.playlists.firstOrNull { it.id == playlistId }
    val ready = !loading && error.isNullOrBlank()
    val hasDetails = active != null
    fun navigate(section: Shelf, playlist: String? = null) {
        playlistId = playlist
        shelfName = section.name
        filter = ""
        filtering = false
    }
    LaunchedEffect(ready, active?.id, playlistId) {
        if (ready && playlistId != null && active == null) navigate(Shelf.Playlists)
    }
    val tracks = when {
        active != null -> active.tracks
        shelf == Shelf.Liked -> library.likedTracks
        shelf == Shelf.Recent -> library.recentTracks
        else -> null
    }
    val query = filter.trim()
    val results = remember(tracks, query) {
        tracks?.let { songs ->
            if (query.isBlank()) songs else songs.filter { it.title.matchesFilter(query) ||
                it.artist.matchesFilter(query) || it.album.orEmpty().matchesFilter(query) }
        }
    }
    val liked = remember(library.likedTracks) { library.likedTracks.mapTo(hashSetOf()) { it.id } }
    val duration = remember(results) { results?.let(::paneSummary) }

    BoxWithConstraints(modifier.fillMaxSize().onPreviewKeyEvent { event ->
        when {
            event.type != KeyEventType.KeyDown || event.key != Key.Escape -> false
            filtering -> { filter = ""; filtering = false; true }
            hasDetails -> { navigate(Shelf.Playlists); true }
            else -> false
        }
    }) {
        val compact = maxWidth < 520.dp
        val showTimes = maxWidth >= 360.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (hasDetails) IconButton({ navigate(Shelf.Playlists) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali ke playlist")
                }
                Text(active?.title ?: "Pustaka", Modifier.weight(1f).semantics { heading() },
                    fontWeight = FontWeight.Bold, fontSize = if (compact) 23.sp else 28.sp,
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (ready) {
                    IconButton({ filtering = !filtering; filter = "" }) {
                        if (filtering) Icon(Icons.Default.Close, "Tutup filter")
                        else Icon(Icons.Default.Search, "Cari dalam pustaka")
                    }
                    if (active == null) {
                        PlaylistButton(
                            canCreate = onCreatePlaylist != null,
                            onInput = { input = it }, onGoogle = onImportGoogle
                        )
                    } else PaneMenu("Opsi playlist", listOf(
                        PaneAction("Hapus playlist", destructive = true) { removingId = active.id }
                    ))
                }
            }
            if (!ready) {
                if (!error.isNullOrBlank()) PaneMessage("Pustaka tidak tersedia", error, actionLabel = "Coba lagi", onAction = onRetry)
                else PaneMessage("Memuat pustaka…", loading = true)
                return@Column
            }
            if (!hasDetails) ShelfSelector(shelf, compact) { navigate(it) }
            if (filtering) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text("Cari di ${active?.title ?: shelf.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true)
            }
            if (!results.isNullOrEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(duration.orEmpty(), Modifier.weight(1f), color = colors.onSurfaceVariant,
                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    FilledTonalButton({ onPlay(results, 0) }) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (query.isEmpty()) "Putar semua" else "Putar hasil")
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                key(shelf, playlistId, query) {
                    when {
                        results != null && results.isNotEmpty() -> PaneList(results.size, { i -> "$i:${results[i].id}" }) { i ->
                            val track = results[i]
                            val actions = buildList {
                                if (onQueue != null) add(PaneAction("Tambah ke antrean") { onQueue(track) })
                                if (onLike != null) {
                                    val label = if (track.id in liked) "Hapus dari Disukai" else "Sukai lagu"
                                    add(PaneAction(label) { onLike(track) })
                                }
                                if (onAddToPlaylist != null && library.playlists.isNotEmpty()) {
                                    add(PaneAction("Tambah ke playlist") { adding = track })
                                }
                            }
                            PaneRow(track.title, track.artist, track.thumbnailUrl, actions = actions,
                                trailing = if (showTimes) paneTime(track.durationMs) else "",
                                onSelect = { onPlay(results, i) })
                        }
                        results != null -> ShelfEmpty(shelf, query, hasDetails)
                        shelf == Shelf.Playlists -> {
                            val lists = remember(library.playlists, query) {
                                library.playlists.filter { it.title.matchesFilter(query) || it.subtitle.orEmpty().matchesFilter(query) }
                            }
                            if (lists.isEmpty()) ShelfEmpty(shelf, query)
                            else PaneList(lists.size, { lists[it].id }) { i ->
                                val list = lists[i]
                                val info = remember(list) { (if (list.isPinned) "Disematkan  ·  " else "") + paneSummary(list.tracks) }
                                val actions = buildList {
                                    if (list.tracks.isNotEmpty()) add(PaneAction("Putar semua") { onPlay(list.tracks, 0) })
                                    add(PaneAction("Hapus playlist", destructive = true) { removingId = list.id })
                                }
                                PaneRow(list.title, info, list.thumbnailUrl ?: list.tracks.firstOrNull()?.thumbnailUrl,
                                    actions = actions, actionLabel = "Buka playlist",
                                    onSelect = { navigate(Shelf.Playlists, list.id) })
                            }
                        }
                        shelf == Shelf.Albums -> {
                            val albums = remember(library.savedAlbums, query) {
                                library.savedAlbums.filter { it.title.matchesFilter(query) || it.artist.matchesFilter(query) }
                            }
                            if (albums.isEmpty()) ShelfEmpty(shelf, query)
                            else PaneList(albums.size, { i -> "$i:${albums[i].id}" }) { i ->
                                val album = albums[i]
                                PaneRow(album.title, album.artist, album.thumbnailUrl, trailing = album.year.orEmpty(),
                                    actionLabel = "Buka album", onSelect = onAlbum?.let { open -> { open(album) } })
                            }
                        }
                        shelf == Shelf.Artists -> {
                            val artists = remember(library.likedArtists, query) {
                                library.likedArtists.filter { it.name.matchesFilter(query) }
                            }
                            if (artists.isEmpty()) ShelfEmpty(shelf, query)
                            else PaneList(artists.size, { i -> "$i:${artists[i].id}" }) { i ->
                                val artist = artists[i]
                                PaneRow(artist.name, "Artis", artist.thumbnailUrl, portrait = true,
                                    actionLabel = "Buka artis", onSelect = onArtist?.let { open -> { open(artist) } })
                            }
                        }
                    }
                }
            }
        }
    }

    input?.let { mode ->
        PlaylistInputDialog(mode, onDismiss = { input = null }) { value ->
            input = null
            navigate(Shelf.Playlists)
            if (mode == PlaylistInput.Create) onCreatePlaylist?.invoke(value) else onImportUrl(value)
        }
    }
    library.playlists.firstOrNull { it.id == removingId }?.let { list ->
        AlertDialog(
            onDismissRequest = { removingId = null },
            title = { Text("Hapus playlist?") },
            text = { Text("“${list.title}” akan dihapus dari pustaka di perangkat ini. Tindakan ini tidak bisa dibatalkan.") },
            dismissButton = { TextButton({ removingId = null }) { Text("Batal") } },
            confirmButton = {
                TextButton({ removingId = null; onRemovePlaylist(list.id) }, enabled = ready) {
                    Text("Hapus", color = colors.error)
                }
            }
        )
    }
    adding?.let { track ->
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text("Tambah ke playlist") },
            text = {
                Column {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(library.playlists, key = { it.id }) { list ->
                            val exists = list.tracks.any { it.id == track.id }
                            DropdownMenuItem(
                                text = { Text(list.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingIcon = { if (exists) Text("Sudah ada") },
                                enabled = !exists && ready && onAddToPlaylist != null,
                                onClick = { adding = null; onAddToPlaylist?.invoke(list.id, track) }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton({ adding = null }) { Text("Tutup") } }
        )
    }
}

private fun String.matchesFilter(query: String): Boolean = contains(query, ignoreCase = true)

@Composable
private fun ShelfEmpty(shelf: Shelf, query: String, detail: Boolean = false) {
    when {
        query.isNotBlank() -> PaneMessage("Tidak ada hasil", "Coba kata lain atau tutup filter.")
        detail -> PaneMessage("Playlist masih kosong", "Pilih “Tambah ke playlist” dari menu lagu.")
        else -> PaneMessage(shelf.empty, shelf.hint)
    }
}

@Composable
private fun ShelfSelector(selected: Shelf, compact: Boolean, onSelect: (Shelf) -> Unit) {
    if (compact) {
        var expanded by remember { mutableStateOf(false) }
        Box {
            FilledTonalButton({ expanded = true }) {
                Text(selected.title)
                Icon(Icons.Default.ArrowDropDown, "Pilih kategori")
            }
            DropdownMenu(expanded, { expanded = false }) {
                Shelf.entries.forEach { shelf ->
                    DropdownMenuItem(
                        text = { Text(shelf.title) },
                        onClick = { expanded = false; onSelect(shelf) }
                    )
                }
            }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Shelf.entries.forEach { shelf ->
                FilterChip(selected = shelf == selected, onClick = { onSelect(shelf) }, label = { Text(shelf.title) })
            }
        }
    }
}

@Composable
private fun PlaylistButton(canCreate: Boolean, onInput: (PlaylistInput) -> Unit, onGoogle: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Button({ expanded = true }) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Playlist")
        }
        DropdownMenu(expanded, { expanded = false }) {
            if (canCreate) DropdownMenuItem(text = { Text("Buat playlist") },
                onClick = { expanded = false; onInput(PlaylistInput.Create) })
            DropdownMenuItem(text = { Text("Impor dari tautan") },
                onClick = { expanded = false; onInput(PlaylistInput.Import) })
            DropdownMenuItem(text = { Text("Impor dengan Google") },
                onClick = { expanded = false; onGoogle() })
        }
    }
}

@Composable
private fun PlaylistInputDialog(mode: PlaylistInput, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    val creating = mode == PlaylistInput.Create
    var value by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun submit() {
        if (value.isNotBlank()) onSubmit(value.trim())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (creating) "Buat playlist" else "Impor playlist publik") },
        text = {
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(if (creating) "Nama playlist" else "URL atau ID playlist YouTube") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() })
            )
        },
        dismissButton = { TextButton(onDismiss) { Text("Batal") } },
        confirmButton = {
            Button({ submit() }, enabled = value.isNotBlank()) { Text(if (creating) "Buat" else "Impor") }
        }
    )
}
