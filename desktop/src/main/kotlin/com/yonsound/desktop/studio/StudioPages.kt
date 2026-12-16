package com.yonsound.desktop.studio

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.desktop.GoogleConfig
import com.yonsound.engine.api.*
import com.yonsound.engine.charts.ExternalChartClient
import com.yonsound.engine.library.RewindAggregator
import kotlinx.coroutines.CancellationException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun VinylStage(player: PlayerSnapshot, settings: StudioSettings, toggle: () -> Unit, search: () -> Unit, openAudio: () -> Unit) {
    if (player.track == null) {
        Column(Modifier.fillMaxSize().padding(vertical = 24.dp)) {
            Microlabel("YONSOUND · VINYL STUDIO")
            Spacer(Modifier.height(8.dp))
            HeroStage(null, settings.motion, false, Modifier.fillMaxWidth().heightIn(min = 385.dp).weight(1f), search, openAudio)
            Spacer(Modifier.height(18.dp))
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Microlabel("VINYL STUDIO   /   SEKARANG DIPUTAR")
            Spacer(Modifier.weight(1f))
            SmallTag(if (player.track.isLocal) "AUDIO LOKAL" else "STREAMING")
        }
        HeroStage(player.track, settings.motion, player.playing, Modifier.fillMaxWidth().weight(1f), search, openAudio)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(player.track.title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(player.track.artist, player.track.album).joinToString("  ·  "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(onClick = toggle) {
                StudioGlyph(if (player.playing) "pause" else "play", MaterialTheme.colorScheme.onSecondaryContainer, size = 15)
                Spacer(Modifier.width(7.dp))
                Text(if (player.playing) "Jeda" else "Putar")
            }
        }
    }
}

@Composable
private fun HeroStage(track: TrackItem?, motion: Boolean, playing: Boolean, modifier: Modifier, search: () -> Unit, openAudio: () -> Unit) {
    BoxWithConstraints(modifier.clip(cardShape), contentAlignment = Alignment.Center) {
        val stageWidth = maxWidth
        val stageHeight = maxHeight
        val hasSpace = stageWidth >= 530.dp
        val shortStage = stageHeight < 240.dp
        val disc = minOf(stageHeight * .78f, stageWidth * (if (hasSpace) .51f else .76f), 372.dp)
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(listOf(Color(0xFF0D202F), Color(0xFF203E53), Color(0xFF506C7A)),
                start = Offset(0f, size.height), end = Offset(size.width, 0f)))
            drawCircle(Brush.radialGradient(listOf(Color(0xFF87BAC9).copy(.28f), Color.Transparent),
                center = Offset(size.width * .67f, size.height * .53f), radius = size.width * .50f),
                radius = size.width * .51f, center = Offset(size.width * .67f, size.height * .53f))
            val grid = Color(0xFFBDD9E4).copy(.08f)
            for (i in 1..19) {
                val x = size.width / 19 * i
                drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            }
            for (i in 1..11) {
                val y = size.height / 11 * i
                drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            val center = Offset(size.width * .72f, size.height * .5f)
            for (i in 0..5) drawCircle(Color(0xFFA8CDD9).copy(.12f), size.height * (.22f + i * .065f), center,
                style = Stroke(width = 1f))
            val tick = 12f
            listOf(Offset(18f, 18f), Offset(size.width - 18f, 18f), Offset(18f, size.height - 18f),
                Offset(size.width - 18f, size.height - 18f)).forEach { a ->
                drawLine(Color.White.copy(.33f), a - Offset(tick, 0f), a + Offset(tick, 0f))
                drawLine(Color.White.copy(.33f), a - Offset(0f, tick), a + Offset(0f, tick))
            }
        }
        if (hasSpace) {
            Column(Modifier.align(Alignment.CenterStart).padding(start = 24.dp, end = 8.dp).width(stageWidth * .35f),
                verticalArrangement = Arrangement.spacedBy(if (shortStage) 8.dp else 13.dp)) {
                Microlabel("01     /     RUANG DENGAR", Color(0xFFAAD2E6))
                Text(if (track != null) "Di atas\npiringan." else "Musik punya\nruangnya sendiri.", color = Color(0xFFF3F9FC),
                    fontWeight = FontWeight.Bold, fontSize = if (shortStage) 34.sp else if (stageWidth > 690.dp) 54.sp else 40.sp,
                    letterSpacing = (-1.7).sp, lineHeight = if (shortStage) 36.sp else if (stageWidth > 690.dp) 55.sp else 42.sp)
                Spacer(Modifier.width(43.dp).height(2.dp).background(peach))
                Text(if (track != null) "Bunyi, putaran, dan lirik.\nSemuanya ada di sini."
                    else "Cari musik yang kamu suka,\natau buka koleksi audio sendiri.", color = pale,
                    style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
                if (track != null) SmallTag(if (playing) "●   SEDANG BERPUTAR" else "MUSIK DIJEDA", dark = true)
                else {
                    Button(onClick = search) { Text("Cari musik") }
                    TextButton(onClick = openAudio) { Text("Buka audio lokal", color = pale) }
                }
            }
            Box(Modifier.align(Alignment.CenterEnd).padding(end = stageWidth * .055f).size(disc * 1.09f),
                contentAlignment = Alignment.CenterStart) { TurntableDisc(track, motion, playing, disc) }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TurntableDisc(track, motion, playing, disc.coerceAtMost(stageHeight * .64f))
                if (track == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = search) { Text("Cari musik") }
                    TextButton(onClick = openAudio) { Text("Buka audio", color = pale) }
                } else SmallTag(if (playing) "●   SEDANG BERPUTAR" else "MUSIK DIJEDA", dark = true)
            }
        }
        if (stageHeight > 310.dp) Box(Modifier.align(Alignment.BottomEnd).padding(24.dp)) {
            Microlabel("BLUE MIST     •     VOL. 01", Color(0xFFB2D1DF))
        }
    }
}

@Composable
private fun TurntableDisc(track: TrackItem?, motion: Boolean, playing: Boolean, disc: androidx.compose.ui.unit.Dp) {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(motion, playing) {
        if (playing && motion) {
            var last = 0L
            while (true) withInfiniteAnimationFrameMillis { now ->
                if (last > 0) angle = (angle + (now - last).coerceIn(0, 50) * .063f) % 360f
                last = now
            }
        }
    }
    Box(Modifier.size(disc * 1.1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(disc).rotate(angle)) {
            val rad = size.minDimension / 2
            drawCircle(Color.Black.copy(.55f), rad * .99f, center + Offset(3.dp.toPx(), 7.dp.toPx()))
            drawCircle(Brush.sweepGradient(listOf(Color(0xFF10191F), Color(0xFF273F4B), Color(0xFF121D25),
                Color(0xFF3C535E), Color(0xFF111920)), center), rad * .98f)
            drawCircle(Color(0xFFA4C1CB).copy(.59f), rad * .974f, style = Stroke(1.dp.toPx()))
            for (i in 0..72) {
                val groove = rad * (.429f + i * .0074f)
                drawCircle(if (i % 9 == 0) Color(0xFF9BAFB5).copy(.26f) else Color.Black.copy(if (i % 2 == 0) .29f else .19f),
                    groove, style = Stroke(if (i % 9 == 0) 1.1.dp.toPx() else .65.dp.toPx()))
            }
            for (i in 0..1) {
                val shift = i * 180f
                drawArc(Color(0xFF9CC9D5).copy(.14f), 24f + shift, 36f, false,
                    topLeft = Offset(rad * .2f, rad * .2f), size = Size(rad * 1.6f, rad * 1.6f),
                    style = Stroke(rad * .28f))
            }
            drawCircle(Color(0xFFB0D3DD), rad * .405f, style = Stroke(1.dp.toPx()))
        }
        Box(Modifier.size(disc * .399f).rotate(angle).clip(CircleShape), contentAlignment = Alignment.Center) {
            StudioCover(track?.thumbnailUrl, Modifier.fillMaxSize())
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF0D202F)))
        }
        Canvas(Modifier.fillMaxSize()) {
            val armBase = Offset(this.size.width * .94f, this.size.height * .13f)
            val first = Offset(this.size.width * .90f, this.size.height * .49f)
            val tip = Offset(this.size.width * (if (playing) .71f else .86f), this.size.height * .69f)
            drawCircle(Color(0xFF101E27), 14.dp.toPx(), armBase)
            drawCircle(Color(0xFF7897A5), 9.dp.toPx(), armBase)
            drawCircle(Color(0xFFD2E5EA), 4.dp.toPx(), armBase)
            val arm = Path().apply { moveTo(armBase.x, armBase.y); lineTo(first.x, first.y); lineTo(tip.x, tip.y) }
            drawPath(arm, Color(0xFF1C323E), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
            drawPath(arm, Color(0xFFB3C8CE), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            drawLine(Color(0xFF314958), tip, tip + Offset(-10.dp.toPx(), 10.dp.toPx()), 9.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(peach, 2.dp.toPx(), tip + Offset(-13.dp.toPx(), 13.dp.toPx()))
            val r = this.size.width * .46f
            for (i in 0..3) {
                val a = (PI * (.87 + i * .04))
                val b = center + Offset((r * cos(a)).toFloat(), (r * sin(a)).toFloat())
                drawCircle(Color(0xFFABC8CD).copy(.6f), 1.8.dp.toPx(), b)
            }
        }
    }
}

@Composable
internal fun StudioHome(player: PlayerSnapshot, recent: List<TrackItem>, recommendations: List<TrackItem>,
                        loaded: Boolean, error: String?, refresh: () -> Unit, vinyl: () -> Unit, search: () -> Unit,
                        local: () -> Unit, play: (List<TrackItem>, Int) -> Unit, queue: (TrackItem) -> Unit, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 20.dp)) {
        item {
            Microlabel("01   /   BERANDA")
            Spacer(Modifier.height(5.dp))
            Text("Ruang dengarmu.", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(14.dp))
            val current = player.track ?: recent.firstOrNull()
            val heroHeight = if (compact && current != null) 212.dp else if (current == null) 304.dp else 265.dp
            HeroStage(current, false, player.playing,
                Modifier.fillMaxWidth().height(heroHeight), search, local)
            if (player.track != null || recent.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(onClick = {
                    if (player.track == null) play(recent, 0)
                    vinyl()
                }) {
                    StudioGlyph("disc", colors.onSecondaryContainer, size = 16)
                    Spacer(Modifier.width(7.dp))
                    Text(if (player.track != null) "Buka pemutar Vinyl" else "Lanjutkan mendengar")
                }
            }
            Spacer(Modifier.height(17.dp))
        }
        if (recent.isNotEmpty()) {
            item { Text("Terakhir didengar", style = MaterialTheme.typography.headlineSmall) }
            items(recent.take(5).size) { i -> StudioSong(recent[i], i, { play(recent, i) }, { queue(recent[i]) }) }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Untuk kamu", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = refresh) { Text("Segarkan") }
            }
            if (!loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (error != null) Text(error, color = colors.onSurfaceVariant)
            else if (recommendations.isEmpty()) Text("Belum ada rekomendasi. Mulai dari pencarian atau koleksi lokal.", color = colors.onSurfaceVariant)
        }
        items(recommendations.size) { i ->
            StudioSong(recommendations[i], i, { play(recommendations, i) }, { queue(recommendations[i]) })
        }
    }
}

@Composable
internal fun StudioSearch(query: String, result: StudioResults, ran: Boolean, busy: Boolean, error: String?,
                          retry: () -> Unit, play: (List<TrackItem>, Int) -> Unit, queue: (TrackItem) -> Unit,
                          like: (TrackItem) -> Unit, artist: (ArtistItem) -> Unit, album: (AlbumItem) -> Unit) {
    var filter by remember(query) { mutableStateOf("Semua") }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 22.dp)) {
        item {
            Microlabel("02   /   CARI")
            Text(if (ran && query.isNotBlank()) "Hasil pencarian" else "Temukan musikmu.", style = MaterialTheme.typography.headlineLarge)
            if (ran && query.isNotBlank()) Text("“$query”", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Semua", "Lagu", "Artis", "Album").forEach { t ->
                    FilterChip(filter == t, onClick = { filter = t }, label = { Text(t) })
                }
            }
        }
        when {
            busy -> item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Mencari di katalog…") }
            error != null -> item { PaneEmpty(error, "Periksa koneksi atau coba kata kunci lain."); OutlinedButton(onClick = retry) { Text("Coba lagi") } }
            !ran -> item { PaneEmpty("Apa yang ingin kamu dengar?", "Ketik lagu, artis, atau album di kotak pencarian. Tekan Enter.") }
            else -> {
                val tracks = if (filter == "Semua") result.tracks.take(8) else result.tracks
                if (filter in listOf("Semua", "Lagu") && tracks.isNotEmpty()) {
                    item { Text("Lagu", style = MaterialTheme.typography.titleLarge) }
                    items(tracks.size) { i -> StudioSong(tracks[i], i, { play(result.tracks, i) }, { queue(tracks[i]) }, { like(tracks[i]) }) }
                }
                if (filter in listOf("Semua", "Artis") && result.artists.isNotEmpty()) {
                    item { Text("Artis", style = MaterialTheme.typography.titleLarge) }
                    items(result.artists.chunked(3)) { group ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            group.forEach { a -> CatalogCard(a.name, "Artis", a.thumbnailUrl, Modifier.weight(1f)) { artist(a) } }
                            repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (filter in listOf("Semua", "Album") && result.albums.isNotEmpty()) {
                    item { Text("Album", style = MaterialTheme.typography.titleLarge) }
                    items(result.albums.chunked(3)) { group ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            group.forEach { a -> CatalogCard(a.title, a.artist, a.thumbnailUrl, Modifier.weight(1f)) { album(a) } }
                            repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if ((filter == "Lagu" && result.tracks.isEmpty()) || (filter == "Artis" && result.artists.isEmpty()) ||
                    (filter == "Album" && result.albums.isEmpty()) || (filter == "Semua" && result == StudioResults()))
                    item { PaneEmpty("Belum ada hasil.", "Ganti kata kunci atau coba kategori lain.") }
            }
        }
    }
}

@Composable
private fun CatalogCard(title: String, subtitle: String, photo: String?, modifier: Modifier, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.clickable(onClick = open), shape = RoundedCornerShape(13.dp), color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            StudioCover(photo, Modifier.fillMaxWidth().aspectRatio(1.45f))
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun StudioSong(track: TrackItem, index: Int, play: () -> Unit, queue: () -> Unit, like: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, colors.outlineVariant), modifier = Modifier.fillMaxWidth().clickable(onClick = play)
            .semantics { contentDescription = "Putar ${track.title}" }) {
        Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("%02d".format(index + 1), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            StudioCover(track.thumbnailUrl, Modifier.size(37.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (track.durationMs > 0L) Text(clock(track.durationMs / 1000.0), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
            if (like != null) IconButton(onClick = like, modifier = Modifier.semantics { contentDescription = "Suka ${track.title}" }) { Text("♡", fontSize = 21.sp) }
            IconButton(onClick = queue, modifier = Modifier.semantics { contentDescription = "Tambah ${track.title} ke antrean" }) { Text("+", fontSize = 21.sp) }
        }
    }
}

@Composable
internal fun PaneEmpty(title: String, subtitle: String) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = cardShape, color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun StudioCharts(offline: Boolean, search: (TrackItem) -> Unit) {
    val catalog = remember { ExternalChartClient() }
    var results by remember { mutableStateOf(emptyList<TrackItem>()) }
    var chart by remember { mutableStateOf("Apple Music") }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(chart, retry) {
        results = emptyList(); failed = false
        if (offline) { loading = false; return@LaunchedEffect }
        loading = true
        try { results = if (chart == "Apple Music") catalog.fetchAppleMusicTopSongs("id", 25) else catalog.fetchDeezerChartTracks(0, 25) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Microlabel("05   /   TANGGA LAGU")
            Text("Sedang ramai.", style = MaterialTheme.typography.headlineLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Apple Music", "Deezer").forEach { t -> FilterChip(chart == t, onClick = { chart = t }, label = { Text(t) }) }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) OutlinedButton(onClick = { retry++ }) { Text("Coba lagi") }
            if (!loading && results.isEmpty()) PaneEmpty("Tidak ada data tangga lagu.", "Sumber: $chart. Perlu koneksi untuk memuat.")
            else if (!loading) Text(if (chart == "Apple Music") "Indonesia · Top 25" else "Global · Top 25")
        }
        // External chart IDs are metadata, not playback IDs. Resolve through the normal search surface.
        items(results.size) { i ->
            val t = results[i]
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("%02d".format(i + 1))
                StudioCover(t.thumbnailUrl, Modifier.size(43.dp))
                Column(Modifier.weight(1f)) { Text(t.title, style = MaterialTheme.typography.titleMedium); Text(t.artist, style = MaterialTheme.typography.bodySmall) }; TextButton(onClick = { search(t) }) { Text("Cari lagu") }
            }
        }
    }
}

@Composable
internal fun StudioRewind(history: List<ListeningEvent>) {
    var period by remember { mutableStateOf(RewindPeriod.entries.first()) }
    val summary = remember(history, period) { RewindAggregator.summarize(history, period) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Microlabel("06   /   REWIND")
            Text("Jejak dengarmu.", style = MaterialTheme.typography.headlineLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                RewindPeriod.entries.forEach { p -> FilterChip(period == p, onClick = { period = p }, label = { Text(p.label) }) }
            }
            Text("${summary.totalPlays} putaran berkesan  ·  ${summary.totalListenedMs / 60_000} menit", style = MaterialTheme.typography.titleLarge)
            if (summary.isEmpty) PaneEmpty("Belum ada statistik.", "Lagu yang cukup lama kamu dengarkan akan muncul di sini.")
        }
        items(summary.topArtists) { stat ->
            PaneEmpty(stat.artist, "${stat.playCount} putaran · ${stat.totalListenedMs / 60_000} menit")
        }
    }
}

@Composable
internal fun StudioProperties(settings: StudioSettings, engine: StudioEngine, show: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val initial = remember { engine.googleConfig() }
    var url by remember { mutableStateOf(initial.url) }
    var key by remember { mutableStateOf(initial.key) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 21.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Microlabel("PREFERENSI   /   YONSOUND STUDIO")
            Text("Pengaturan.", style = MaterialTheme.typography.headlineLarge)
        }
        item {
            Surface(shape = cardShape, color = colors.surface, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Tampilan & gerak", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Terang", "Gelap").forEach { t -> FilterChip(settings.appearance == t,
                            onClick = { engine.update(settings.copy(appearance = t)) }, label = { Text(t) }) }
                    }
                    SettingSwitch("Animasi piringan", settings.motion) { engine.update(settings.copy(motion = it)) }
                }
            }
        }
        item {
            Surface(shape = cardShape, color = colors.surface, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Pemutaran & radio", style = MaterialTheme.typography.titleLarge)
                    SettingSwitch("Lanjutkan dengan radio", settings.autoplay) { engine.update(settings.copy(autoplay = it)) }
                    SettingSwitch("Ulangi lagu aktif", settings.repeat) { engine.update(settings.copy(repeat = it)) }
                    Text("Mood radio", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        RadioMood.entries.forEach { mood -> FilterChip(settings.mood == mood,
                            onClick = { engine.update(settings.copy(mood = mood)) }, label = { Text(mood.label, maxLines = 1) }) }
                    }
                    Text("Kualitas stream · berlaku saat ganti lagu", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        AudioQuality.entries.forEach { q -> FilterChip(settings.quality == q,
                            onClick = { engine.update(settings.copy(quality = q)) }, label = { Text(q.name) }) }
                    }
                    Text("Kecepatan", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(.75, 1.0, 1.25, 1.5, 2.0).forEach { x -> FilterChip(settings.speed == x,
                            onClick = { engine.update(settings.copy(speed = x)) }, label = { Text("${x}×") }) }
                    }
                    Text("Timer tidur", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(0, 15, 30, 60).forEach { m -> FilterChip(settings.sleepMinutes == m,
                            onClick = { engine.update(settings.copy(sleepMinutes = m)) }, label = { Text(if (m == 0) "Mati" else "$m menit") }) }
                    }
                }
            }
        }
        item {
            Surface(shape = cardShape, color = colors.surface, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Impor Google", style = MaterialTheme.typography.titleLarge)
                    Text("Pakai Project URL Supabase dan kunci publishable. Jangan masukkan kunci privat.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Project URL") })
                    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Publishable key") })
                    OutlinedButton(enabled = !engine.qaMode, onClick = {
                        show(if (engine.saveGoogle(GoogleConfig(url.trim(), key.trim()))) "Pengaturan Google tersimpan." else "Periksa URL Supabase dan publishable key.")
                    }) { Text("Simpan koneksi") }
                }
            }
        }
        item {
            PaneEmpty("Keyboard", "Ctrl/Cmd+K: Cari  ·  Ctrl/Cmd+O: Buka audio  ·  Ctrl/Cmd+Spasi: Putar/jeda  ·  Ctrl/Cmd+←/→: Lompat 5 detik")
        }
    }
}

@Composable
private fun SettingSwitch(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(value, change, modifier = Modifier.semantics { contentDescription = label })
    }
}
