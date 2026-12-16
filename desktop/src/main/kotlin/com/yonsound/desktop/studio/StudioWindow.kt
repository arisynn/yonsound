package com.yonsound.desktop.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.yonsound.desktop.GoogleConfig
import com.yonsound.engine.api.*
import com.yonsound.engine.lyrics.TrackLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

internal enum class StudioPage(val label: String, val icon: String) {
    HOME("Beranda", "home"), SEARCH("Cari", "search"), LIBRARY("Pustaka", "library"),
    VINYL("Vinyl", "disc"), CHARTS("Tangga lagu", "charts"), REWIND("Rewind", "rewind"),
    SETTINGS("Pengaturan", "settings"), DETAIL("Detail", "disc")
}

internal fun launchStudio(args: Array<String>) {
    val engine = StudioEngine(args)
    permittedQaArtwork = engine.qaArt?.toURI()?.toASCIIString()
    engine.qaRender?.let { return renderStudioForQa(engine, it) }
    application {
        val state = rememberWindowState(width = 1380.dp, height = 860.dp)
        var mini by remember { mutableStateOf(false) }
        val close = { engine.closeAndFlush(); exitApplication() }
        Window(onCloseRequest = close, title = "YonSound Studio", state = state) {
            val frame = window
            LaunchedEffect(mini) {
                frame.minimumSize = if (mini) Dimension(356, 245) else Dimension(760, 545)
                if (mini) frame.setSize(390, 260)
                else if (frame.width < 760) frame.setSize(1240, 800)
            }
            val settings by engine.settings.collectAsState()
            val typography = remember { studioTypography() }
            MaterialTheme(colorScheme = if (settings.appearance == "Gelap") darkMist else lightMist, typography = typography) {
                StudioShell(engine, mini, { mini = !mini }) {
                    FileDialog(frame as Frame, "Buka audio lokal", FileDialog.LOAD).apply {
                        isMultipleMode = true
                        setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in setOf("wav","mp3","m4a","aac","aiff","aif","mp4") }
                        isVisible = true
                    }.let { dialog -> try { engine.openAudio(dialog.files.toList()) } finally { dialog.dispose() } }
                }
            }
        }
    }
}

private data class DetailPane(val title: String, val subtitle: String, val thumbnail: String?, val tracks: List<TrackItem>, val albums: List<AlbumItem> = emptyList())
private enum class Inspector(val label: String, val glyph: String) { LYRICS("Lirik", "lyrics"), QUEUE("Antrean", "queue") }

@Composable
internal fun StudioShell(engine: StudioEngine, mini: Boolean, toggleMini: () -> Unit, openFile: () -> Unit) {
    val player by engine.player.collectAsState()
    val settings by engine.settings.collectAsState()
    val library by engine.library.state.collectAsState()
    val history by engine.history.events.collectAsState()
    var page by remember { mutableStateOf(engine.qaPage) }
    var inspector by remember {
        mutableStateOf<Inspector?>(if (engine.qaPage == StudioPage.VINYL) Inspector.LYRICS else null)
    }
    var narrowInspector by remember { mutableStateOf(false) }
    var panelWidth by remember { mutableStateOf(322.dp) }
    var query by remember { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    val studioFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { studioFocus.requestFocus() }
    var results by remember { mutableStateOf(StudioResults()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchBusy by remember { mutableStateOf(false) }
    var searchRan by remember { mutableStateOf(false) }
    var submittedQuery by remember { mutableStateOf("") }
    var recommendations by remember { mutableStateOf(emptyList<TrackItem>()) }
    var recommendationsError by remember { mutableStateOf<String?>(null) }
    var homeLoaded by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<DetailPane?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    var lyric by remember { mutableStateOf<TrackLyrics?>(null) }
    var lyricError by remember { mutableStateOf(false) }
    var lyricBusy by remember { mutableStateOf(false) }
    var lyricReload by remember { mutableIntStateOf(0) }
    var googleSelection by remember { mutableStateOf<GoogleSelection?>(null) }
    var googleBusy by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var detailJob by remember { mutableStateOf<Job?>(null) }
    var homeJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    fun showVinyl() {
        if (page != StudioPage.VINYL && inspector == null) inspector = Inspector.LYRICS
        page = StudioPage.VINYL
        narrowInspector = false
    }

    fun showSearch() { if (mini) toggleMini(); page = StudioPage.SEARCH; scope.launch { withFrameNanos { }; searchFocus.requestFocus() } }
    fun play(tracks: List<TrackItem>, index: Int) { engine.play(tracks, index); notice = "" }
    fun search() {
        val text = query.trim()
        if (text.isEmpty()) { showSearch(); return }
        page = StudioPage.SEARCH
        searchJob?.cancel()
        searchRan = true
        submittedQuery = text
        searchBusy = true
        searchError = null
        results = StudioResults()
        searchJob = scope.launch {
            try { results = engine.search(text) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { searchError = engine.formatError(e, "Pencarian belum berhasil. Coba lagi.") }
            finally { if (isActive) searchBusy = false }
        }
    }
    fun refreshHome() {
        if (engine.qaMode) { homeLoaded = true; return }
        homeJob?.cancel()
        homeLoaded = false
        recommendationsError = null
        homeJob = scope.launch {
            try { recommendations = engine.recommendations() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { recommendationsError = engine.formatError(e, "Rekomendasi tidak tersedia.") }
            finally { if (isActive) homeLoaded = true }
        }
    }
    fun openAlbum(album: AlbumItem) {
        detailJob?.cancel(); page = StudioPage.DETAIL; details = null; detailError = null
        detailJob = scope.launch {
            try { details = DetailPane(album.title, album.artist, album.thumbnailUrl, engine.album(album)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { detailError = engine.formatError(e, "Album tidak dapat dibuka.") }
        }
    }
    fun openArtist(artist: ArtistItem) {
        detailJob?.cancel(); page = StudioPage.DETAIL; details = null; detailError = null
        detailJob = scope.launch {
            try {
                val info = engine.artist(artist)
                details = DetailPane(info.artist.name, info.monthlyListeners ?: "Artis", info.bannerUrl ?: artist.thumbnailUrl,
                    info.popularTracks, info.albums + info.singlesAndEps)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { detailError = engine.formatError(e, "Halaman artis tidak dapat dibuka.") }
        }
    }

    LaunchedEffect(Unit) { refreshHome() }
    LaunchedEffect(player.track?.id, lyricReload) {
        lyric = null
        lyricError = false
        val track = player.track ?: return@LaunchedEffect
        lyricBusy = true
        try { lyric = engine.lyrics(track) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { lyricError = true }
        finally { if (isActive) lyricBusy = false }
    }

    CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(colors.background).onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) false
                else when {
                    (it.isCtrlPressed || it.isMetaPressed) && it.key == Key.K -> { showSearch(); true }
                    (it.isCtrlPressed || it.isMetaPressed) && it.key == Key.O -> { openFile(); true }
                    (it.isCtrlPressed || it.isMetaPressed) && it.key == Key.Spacebar -> { engine.toggle(); true }
                    (it.isCtrlPressed || it.isMetaPressed) && it.key == Key.DirectionRight -> { engine.seek(player.seconds + 5.0); true }
                    (it.isCtrlPressed || it.isMetaPressed) && it.key == Key.DirectionLeft -> { engine.seek(player.seconds - 5.0); true }
                    else -> false
                }
            }.focusRequester(studioFocus).focusable()
        ) {
            if (mini) {
                MiniStudio(player, engine, toggleMini)
                return@BoxWithConstraints
            }
            val compact = maxWidth < 900.dp
            val wide = maxWidth >= 1110.dp
            val showInspector = inspector != null && wide
            Row(Modifier.fillMaxSize()) {
                StudioSidebar(page, compact, { if (it == StudioPage.VINYL) showVinyl() else page = it }, openFile)
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    TopBar(query, { query = it }, ::search, ::showSearch, searchFocus, toggleMini, engine.qaMode)
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = if (compact) 21.dp else 28.dp)) {
                            if (!showInspector && narrowInspector && inspector != null && page == StudioPage.VINYL) {
                                Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { narrowInspector = false }) { Text("Vinyl") }
                                }
                                if (inspector == Inspector.QUEUE)
                                    StudioQueue(player.queue, player.index, engine::jump, engine::move, engine::remove, Modifier.fillMaxSize())
                                else StudioLyrics(player, lyric, lyricBusy, lyricError, { lyricReload++ }, engine::seek)
                            } else when (page) {
                                StudioPage.HOME -> StudioHome(player, library.recentTracks, recommendations, homeLoaded,
                                    recommendationsError, ::refreshHome, ::showVinyl,
                                    ::showSearch, openFile, ::play, engine::add, engine::toggle)
                                StudioPage.SEARCH -> StudioSearch(submittedQuery, results, searchRan, searchBusy, searchError, ::search,
                                    ::play, engine::add, { engine.library.toggleLike(it) }, ::openArtist, ::openAlbum)
                                StudioPage.LIBRARY -> StudioLibrary(library, ::play, { url ->
                                    scope.launch {
                                        try { notice = "${engine.importUrl(url)} lagu diimpor." }
                                        catch (e: CancellationException) { throw e }
                                        catch (e: Exception) { notice = engine.formatError(e, "Impor URL gagal.") }
                                    }
                                }, {
                                    if (!googleBusy) {
                                        googleBusy = true
                                        scope.launch {
                                            try {
                                                val info = engine.googleAuthorize()
                                                if (info.options.isEmpty()) notice = "Akun ini tidak memiliki playlist YouTube."
                                                else googleSelection = info
                                            } catch (e: CancellationException) { throw e }
                                            catch (e: Exception) { notice = if (!engine.googleConfig().usable) "Atur koneksi Google di Pengaturan." else "Impor Google belum berhasil." }
                                            finally { googleBusy = false }
                                        }
                                    }
                                }, { engine.library.deletePlaylist(it) }, Modifier.fillMaxSize(),
                                    onLike = { engine.library.toggleLike(it) }, onQueue = engine::add,
                                    onCreatePlaylist = { engine.library.createPlaylist(it) },
                                    onAddToPlaylist = { id, song -> engine.library.addTrackToPlaylist(id, song) },
                                    onArtist = ::openArtist, onAlbum = ::openAlbum)
                                StudioPage.VINYL -> VinylStage(player, settings, ::showSearch)
                                StudioPage.CHARTS -> StudioCharts(engine.qaMode) { track -> query = "${track.title} ${track.artist}"; search() }
                                StudioPage.REWIND -> StudioRewind(history)
                                StudioPage.SETTINGS -> StudioProperties(settings, engine, { notice = it })
                                StudioPage.DETAIL -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 20.dp)) {
                                    item { TextButton(onClick = { showSearch() }) { Text("← Cari") } }
                                    if (detailError != null) item { PaneEmpty(detailError ?: "", "Coba pilih hasil lain.") }
                                    else if (details == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                                    else details?.let { detail ->
                                        item {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                                StudioCover(detail.thumbnail, Modifier.size(108.dp))
                                                Column(Modifier.weight(1f)) { Text(detail.title, style = MaterialTheme.typography.headlineLarge); Text(detail.subtitle, color = colors.onSurfaceVariant) }
                                            }
                                        }
                                        if (detail.albums.isNotEmpty()) item {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { detail.albums.take(3).forEach { a -> AssistChip(onClick = { openAlbum(a) }, label = { Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, modifier = Modifier.weight(1f)) } }
                                        }
                                        items(detail.tracks.size) { index ->
                                            StudioSong(detail.tracks[index], index, { play(detail.tracks, index) }, { engine.add(detail.tracks[index]) })
                                        }
                                    }
                                }
                            }
                        }
                        if (showInspector) {
                            Box(Modifier.fillMaxHeight().width(8.dp).pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
                                .pointerInput(Unit) { detectDragGestures { change, delta -> change.consume(); panelWidth = (panelWidth - delta.x.toDp()).coerceIn(272.dp, 390.dp) } }) {
                                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outlineVariant).align(Alignment.Center))
                            }
                            Column(Modifier.width(panelWidth).fillMaxHeight().background(colors.surface).padding(horizontal = 16.dp)) {
                                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Inspector.entries.forEach { mode ->
                                        val chosen = mode == inspector
                                        FilterChip(chosen, { inspector = mode }, label = { Text(mode.label) },
                                            leadingIcon = { StudioGlyph(mode.glyph, colors.primary, size = 14) },
                                            modifier = Modifier.padding(end = 5.dp))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { inspector = null }, modifier = Modifier.semantics { contentDescription = "Tutup panel" }) { Text("×", fontSize = 23.sp) }
                                }
                                if (inspector == Inspector.QUEUE)
                                    StudioQueue(player.queue, player.index, engine::jump, engine::move, engine::remove, Modifier.fillMaxSize(), showTitle = false)
                                else StudioLyrics(player, lyric, lyricBusy, lyricError, { lyricReload++ }, engine::seek)
                            }
                        }
                    }
                    AnimatedVisibility(notice.isNotBlank() || player.message.isNotBlank()) {
                        Row(Modifier.fillMaxWidth().background(colors.secondaryContainer).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(notice.ifBlank { player.message }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            if (notice.isNotBlank()) TextButton(onClick = { notice = "" }) { Text("Tutup") }
                            else Spacer(Modifier.height(26.dp))
                        }
                    }
                    PlayerDock(player, player.track?.let { t -> library.likedTracks.any { it.id == t.id } } == true,
                        engine, ::showVinyl,
                        { mode ->
                            if (wide) inspector = if (inspector == mode) null else mode
                            else {
                                narrowInspector = !narrowInspector || inspector != mode || page != StudioPage.VINYL
                                inspector = mode
                                page = StudioPage.VINYL
                            }
                        },
                        { it == inspector }, compact, showTrack = page != StudioPage.VINYL)
                }
            }
        }
    }
    googleSelection?.let { options ->
        AlertDialog(onDismissRequest = { googleSelection = null }, title = { Text("Impor playlist Google") }, text = {
            LazyColumn(Modifier.heightIn(max = 330.dp)) {
                items(options.options, key = { it.id }) { option ->
                    TextButton(onClick = {
                        googleSelection = null
                        scope.launch {
                            try { notice = "${engine.googleImport(options, option)} lagu diimpor." }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { notice = "Playlist belum berhasil diimpor." }
                        }
                    }) { Text(option.title) }
                }
            }
        }, confirmButton = { TextButton(onClick = { googleSelection = null }) { Text("Batal") } })
    }
}

@Composable
private fun StudioSidebar(page: StudioPage, compact: Boolean, select: (StudioPage) -> Unit, openFile: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(if (compact) 67.dp else 200.dp).fillMaxHeight().background(colors.surface)
        .padding(horizontal = if (compact) 9.dp else 15.dp, vertical = 18.dp)) {
        Row(Modifier.padding(start = 4.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Surface(color = colors.primary, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(36.dp)) {
                Box(contentAlignment = Alignment.Center) { StudioGlyph("disc", colors.onPrimary, size = 22) }
            }
            if (!compact) Text("YonSound", style = MaterialTheme.typography.titleLarge, letterSpacing = (-.6).sp)
        }
        val pages = listOf(StudioPage.HOME, StudioPage.SEARCH, StudioPage.LIBRARY, StudioPage.VINYL, StudioPage.CHARTS, StudioPage.REWIND)
        pages.forEach { entry ->
            if (compact) StudioHint(entry.label) { NavigationRow(entry, compact, page == entry, select) }
            else NavigationRow(entry, compact, page == entry, select)
        }
        Spacer(Modifier.weight(1f))
        if (compact) StudioHint("Pengaturan") { NavigationRow(StudioPage.SETTINGS, compact, page == StudioPage.SETTINGS, select) }
        else NavigationRow(StudioPage.SETTINGS, compact, page == StudioPage.SETTINGS, select)
        Row(Modifier.fillMaxWidth().height(42.dp).clickable(onClick = openFile).semantics { contentDescription = "Buka file audio (Ctrl+O)" }
            .padding(horizontal = if (compact) 14.dp else 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioGlyph("file", colors.onSurfaceVariant, size = 18)
            if (!compact) Text("Buka audio", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun NavigationRow(entry: StudioPage, compact: Boolean, selected: Boolean, select: (StudioPage) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(11.dp), color = if (selected) colors.primaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).height(41.dp).semantics { contentDescription = entry.label }) {
        Row(Modifier.clickable { select(entry) }.padding(horizontal = if (compact) 14.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioGlyph(entry.icon, if (selected) colors.primary else colors.onSurfaceVariant, size = 18)
            if (!compact) Text(entry.label, color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun TopBar(query: String, change: (String) -> Unit, search: () -> Unit, onSearchPage: () -> Unit,
                   focus: FocusRequester, mini: () -> Unit, qa: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(query, change, Modifier.weight(1f, fill = false).widthIn(max = 490.dp).heightIn(min = 43.dp).focusRequester(focus)
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) { search(); true } else false },
            singleLine = true, shape = CircleShape, textStyle = MaterialTheme.typography.bodyMedium,
            leadingIcon = {
                StudioHint("Cari") {
                    IconButton(
                        onClick = if (query.isBlank()) onSearchPage else search,
                        modifier = Modifier.semantics { contentDescription = "Cari" }
                    ) { StudioGlyph("search", colors.primary, size = 18) }
                }
            },
            placeholder = { Text("Cari", style = MaterialTheme.typography.bodyMedium) },
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = colors.surface, unfocusedBorderColor = colors.outlineVariant))
        Spacer(Modifier.weight(1f))
        if (qa) SmallTag("DEMO LOKAL")
        StudioHint("Mini player") {
            IconButton(onClick = mini, modifier = Modifier.semantics { contentDescription = "Mini player" }) {
                StudioGlyph("mini", colors.onSurfaceVariant, size = 20)
            }
        }
    }
}

@Composable
private fun StudioLyrics(player: PlayerSnapshot, lyrics: TrackLyrics?, loading: Boolean, error: Boolean, retry: () -> Unit, seek: (Double) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val active = lyrics?.activeLine((player.seconds * 1000).toLong()) ?: -1
    val listState = rememberLazyListState()
    LaunchedEffect(active) { if (active >= 0) listState.animateScrollToItem((active - 1).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().padding(top = 7.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            error -> OutlinedButton(onClick = retry) { Text("Coba lagi") }
            lyrics == null -> Text(if (player.track?.isLocal == true) "Berkas .lrc tidak ditemukan." else "Lirik belum tersedia.", color = colors.onSurfaceVariant)
            lyrics.instrumental -> Text("Lagu instrumental.", color = colors.onSurfaceVariant)
            lyrics.lines.isEmpty() -> LazyColumn(Modifier.weight(1f)) {
                items(lyrics.text.lines()) { Text(it, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyLarge) }
            }
            else -> LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(lyrics.lines.size) { i ->
                    val line = lyrics.lines[i]
                    val selected = i == active
                    Surface(color = if (selected) colors.primaryContainer else Color.Transparent,
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable { seek(line.startsAtMs / 1000.0) }) {
                        Column(Modifier.padding(horizontal = 11.dp, vertical = 10.dp)) {
                            if (selected) Text(clock(line.startsAtMs / 1000.0), color = colors.primary,
                                style = MaterialTheme.typography.labelSmall)
                            Text(line.text, color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                style = if (selected) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
        if (lyrics != null && player.track != null)
            Text(if (player.track.isLocal) "LRC lokal" else "LRCLIB", color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PlayerDock(player: PlayerSnapshot, liked: Boolean, engine: StudioEngine, vinyl: () -> Unit,
                       select: (Inspector) -> Unit, active: (Inspector) -> Boolean, compact: Boolean, showTrack: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    var seeking by remember(player.track?.id) { mutableStateOf<Double?>(null) }
    Surface(color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 9.dp else 19.dp, vertical = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (!showTrack) Spacer(Modifier.weight(1f))
                else Row(Modifier.weight(1f).clickable(onClick = vinyl),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    StudioCover(player.track?.thumbnailUrl, Modifier.size(46.dp))
                    Column(Modifier.weight(1f)) {
                        Text(player.track?.title ?: "Belum ada lagu", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall)
                        Text(player.track?.artist ?: "Pilih lagu untuk mulai", color = colors.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
                StudioHint("Sebelumnya") {
                    IconButton(onClick = engine::previous, enabled = player.track != null, modifier = Modifier.semantics { contentDescription = "Sebelumnya" }) {
                        StudioGlyph("previous", if (player.track == null) colors.outline else colors.onSurface, size = 19)
                    }
                }
                val action = if (player.playing) "Jeda" else "Putar"
                StudioHint(action) {
                    FilledIconButton(onClick = engine::toggle, enabled = player.track != null,
                        modifier = Modifier.size(43.dp).semantics { contentDescription = action }) {
                        StudioGlyph(if (player.playing) "pause" else "play", colors.onPrimary, size = 23)
                    }
                }
                StudioHint("Berikutnya") {
                    IconButton(onClick = engine::next, enabled = player.index + 1 in player.queue.indices,
                        modifier = Modifier.semantics { contentDescription = "Berikutnya" }) {
                        StudioGlyph("next", if (player.index + 1 !in player.queue.indices) colors.outline else colors.onSurface, size = 19)
                    }
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (!compact) IconButton(onClick = { player.track?.let { engine.library.toggleLike(it) } },
                        enabled = player.track != null, modifier = Modifier.semantics { contentDescription = if (liked) "Hapus suka" else "Suka" }) {
                        Text(if (liked) "♥" else "♡", color = colors.primary, fontSize = 23.sp)
                    }
                    Inspector.entries.forEach { mode ->
                        StudioHint(mode.label) {
                            IconButton(onClick = { select(mode) }, modifier = Modifier.semantics { contentDescription = mode.label }) {
                                StudioGlyph(mode.glyph, if (active(mode)) colors.primary else colors.onSurfaceVariant, size = 18)
                            }
                        }
                    }
                    if (!compact) {
                        StudioGlyph("volume", colors.onSurfaceVariant, size = 16)
                        Slider(player.volume.toFloat(), { engine.volume(it.toDouble()) }, Modifier.width(70.dp).semantics { contentDescription = "Volume" })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(clock(seeking ?: player.seconds), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Slider((seeking ?: player.seconds).toFloat().coerceIn(0f, maxOf(1f, player.duration.toFloat())), { seeking = it.toDouble() },
                    Modifier.weight(1f).height(26.dp).semantics { contentDescription = "Posisi lagu" },
                    valueRange = 0f..maxOf(1f, player.duration.toFloat()),
                    onValueChangeFinished = { seeking?.let(engine::seek); seeking = null }, enabled = player.duration > 0)
                Text(clock(player.duration), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MiniStudio(player: PlayerSnapshot, engine: StudioEngine, restore: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = restore) { Text("Perbesar") }
        }
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioCover(player.track?.thumbnailUrl, Modifier.size(51.dp))
            Column(Modifier.weight(1f)) {
                Text(player.track?.title ?: "Belum ada lagu", style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(player.track?.artist ?: "Kembali ke Studio untuk mencari lagu", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = engine::previous, enabled = player.track != null,
                modifier = Modifier.semantics { contentDescription = "Sebelumnya" }) {
                StudioGlyph("previous", colors.onSurface, size = 19)
            }
            FilledIconButton(onClick = engine::toggle, enabled = player.track != null,
                modifier = Modifier.semantics { contentDescription = if (player.playing) "Jeda" else "Putar" }) {
                StudioGlyph(if (player.playing) "pause" else "play", colors.onPrimary, size = 22)
            }
            IconButton(onClick = engine::next, enabled = player.index + 1 in player.queue.indices,
                modifier = Modifier.semantics { contentDescription = "Berikutnya" }) {
                StudioGlyph("next", if (player.index + 1 in player.queue.indices) colors.onSurface else colors.outline, size = 19)
            }
        }
        var target by remember(player.track?.id) { mutableStateOf<Double?>(null) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(clock(target ?: player.seconds), style = MaterialTheme.typography.labelSmall)
            Slider((target ?: player.seconds).toFloat().coerceIn(0f, maxOf(1f, player.duration.toFloat())), { target = it.toDouble() },
                Modifier.weight(1f).height(26.dp).semantics { contentDescription = "Posisi lagu" }, enabled = player.duration > 0,
                valueRange = 0f..maxOf(1f, player.duration.toFloat()),
                onValueChangeFinished = { target?.let(engine::seek); target = null })
            Text(clock(player.duration), style = MaterialTheme.typography.labelSmall)
        }
    }
}
