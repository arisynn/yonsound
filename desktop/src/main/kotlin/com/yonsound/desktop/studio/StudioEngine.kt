package com.yonsound.desktop.studio

import com.yonsound.desktop.DesktopApp
import com.yonsound.desktop.DesktopPlayer
import com.yonsound.desktop.GoogleConfig
import com.yonsound.desktop.GooglePlaylists
import com.yonsound.engine.api.*
import com.yonsound.engine.catalog.YonsoundCatalogGateway
import com.yonsound.engine.catalog.catalogMessage
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.library.ListeningHistoryStore
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.lyrics.LyricLine
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import com.yonsound.engine.network.IdentityRotator
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.streaming.YonsoundStreamResolver
import javafx.application.Platform
import javafx.collections.ListChangeListener
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.Properties
import java.util.prefs.Preferences
import kotlin.coroutines.CoroutineContext

internal data class PlayerSnapshot(
    val track: TrackItem? = null, val playing: Boolean = false, val seconds: Double = 0.0,
    val duration: Double = 0.0, val volume: Double = .8, val queue: List<TrackItem> = emptyList(),
    val index: Int = -1, val message: String = ""
)

internal data class StudioSettings(
    val appearance: String = "Terang", val autoplay: Boolean = true, val motion: Boolean = true,
    val mood: RadioMood = RadioMood.MATCH, val speed: Double = 1.0, val repeat: Boolean = false,
    val quality: AudioQuality = AudioQuality.BEST, val sleepMinutes: Int = 0
)

internal data class StudioResults(
    val tracks: List<TrackItem> = emptyList(), val artists: List<ArtistItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList()
)

internal data class GoogleSelection(val token: String, val options: List<GooglePlaylists.Playlist>)

/** UI-facing adapter: Compose never observes JavaFX properties or calls its media thread directly. */
internal class StudioEngine(private val args: Array<String>) {
    private fun argument(name: String) = args.firstOrNull { it.startsWith("--$name=") }?.substringAfter('=')
    val qaAudio = argument("qa-audio")?.let(::File)?.canonicalFile?.takeIf { it.isFile }
    internal val qaArt = argument("qa-art")?.let(::File)?.canonicalFile?.takeIf { it.isFile }
    val qaMode = qaAudio != null
    val qaRender = if (qaMode) argument("qa-render")?.let(::File) else null
    val qaPage = if (qaMode) runCatching { StudioPage.valueOf(argument("qa-page") ?: "VINYL") }
        .getOrDefault(StudioPage.VINYL) else StudioPage.HOME
    private val data = if (qaMode) argument("qa-state")?.let(::File)
        ?: kotlin.io.path.createTempDirectory("yonsound-test-").toFile() else defaultDataDirectory()
    val library = LocalLibraryStore(File(data, "library.json"))
    val history = ListeningHistoryStore(File(data, "rewind_history.json"))
    private val prefs = Preferences.userNodeForPackage(DesktopApp::class.java)
    private val properties = Properties().apply {
        javaClass.getResourceAsStream("/yonsound.properties")?.use { load(it) }
    }
    val version: String get() = properties.getProperty("version", "1.0.0")
    private val identity = IdentityRotator()
    private val source = YonsoundCatalogGateway(
        identities = identity,
        allowsMimeType = { it.equals("audio/mp4", ignoreCase = true) },
        streamResolver = YonsoundStreamResolver(
            cipher = YonsoundPlayerCipher(cacheDir = File(data, "player-cipher")),
            visitorData = VisitorDataStore::get, identities = identity
        )
    )
    private val google = GooglePlaylists()
    private val fxScope by lazy {
        CoroutineScope(SupervisorJob() + object : CoroutineDispatcher() {
            override fun isDispatchNeeded(context: CoroutineContext): Boolean = !Platform.isFxApplicationThread()
            override fun dispatch(context: CoroutineContext, block: Runnable) = Platform.runLater(block)
        })
    }
    private lateinit var audio: DesktopPlayer
    private val snapshot = MutableStateFlow(PlayerSnapshot())
    val player = snapshot.asStateFlow()
    private val settingState = MutableStateFlow(if (qaMode) StudioSettings(appearance = if ("--qa-dark" in args) "Gelap" else "Terang") else loadSettings())
    val settings = settingState.asStateFlow()
    private var sleepJob: Job? = null
    private var closed = false

    init {
        if (!qaMode) VisitorDataStore.attachStorage(
            load = {
                prefs.get("visitorId", null)?.let { it to prefs.getLong("visitorAt", 0L) }
            },
            save = { id, at -> prefs.put("visitorId", id); prefs.putLong("visitorAt", at) }
        )
        if (qaRender != null && qaAudio != null) {
            val fixture = localAudio(qaAudio, qaArt, isPreview = true)
            val duration = runCatching {
                javax.sound.sampled.AudioSystem.getAudioInputStream(qaAudio).use { audio ->
                    audio.frameLength / audio.format.frameRate.toDouble()
                }
            }.getOrDefault(0.0)
            snapshot.value = PlayerSnapshot(fixture, true, minOf(duration, 11.0), duration, .64, listOf(fixture), 0)
            library.recordPlayed(fixture)
        } else Platform.startup {
            Platform.setImplicitExit(false)
            var message = ""
            audio = DesktopPlayer(fxScope, source, library, history) {
                message = it
                snapshot.value = snapshot.value.copy(message = message)
            }
            fun report() {
                snapshot.value = PlayerSnapshot(
                    audio.track.value, audio.playing.value, audio.position.value.toDouble(),
                    audio.duration.value.toDouble(), audio.volume.value.toDouble(),
                    audio.queue.toList(), audio.queueIndex, message
                )
            }
            audio.track.addListener { _, _, _ -> report() }
            audio.playing.addListener { _, _, _ -> report() }
            audio.position.addListener { _, _, _ -> report() }
            audio.duration.addListener { _, _, _ -> report() }
            audio.volume.addListener { _, _, _ -> report() }
            audio.queue.addListener(ListChangeListener { report() })
            audio.volume.set(if (qaMode) .64 else prefs.getDouble("studioVolume", .8).coerceIn(0.0, 1.0))
            applyAudioSettings(settingState.value)
            qaAudio?.let {
                val track = localAudio(it, qaArt, isPreview = true)
                audio.playTracks(listOf(track), 0)
            }
        }
    }

    private fun applyAudioSettings(next: StudioSettings) {
        val autoplayChanged = audio.autoplay != next.autoplay
        audio.autoplay = next.autoplay
        audio.mood = next.mood
        if (autoplayChanged) audio.changeRadio()
        audio.speed = next.speed
        audio.repeatTrack = next.repeat
        audio.quality = next.quality
    }

    fun update(next: StudioSettings) {
        val old = settingState.value
        settingState.value = next
        if (!qaMode) {
            prefs.put("studioAppearance", next.appearance)
            prefs.putBoolean("studioAutoplay", next.autoplay)
            prefs.putBoolean("studioMotion", next.motion)
            prefs.put("studioMood", next.mood.name)
            prefs.putDouble("studioSpeed", next.speed)
            prefs.putBoolean("studioRepeat", next.repeat)
            prefs.put("studioQuality", next.quality.name)
        }
        fx {
            applyAudioSettings(next)
            if (old.sleepMinutes != next.sleepMinutes) {
                sleepJob?.cancel()
                sleepJob = if (next.sleepMinutes > 0) fxScope.launch {
                    delay(next.sleepMinutes * 60_000L)
                    if (audio.playing.value) audio.toggle()
                    settingState.value = settingState.value.copy(sleepMinutes = 0)
                } else null
            }
        }
    }

    private fun loadSettings() = StudioSettings(
        appearance = prefs.get("studioAppearance", "Terang"),
        autoplay = prefs.getBoolean("studioAutoplay", true),
        motion = prefs.getBoolean("studioMotion", true),
        mood = runCatching { RadioMood.valueOf(prefs.get("studioMood", "MATCH")) }.getOrDefault(RadioMood.MATCH),
        speed = prefs.getDouble("studioSpeed", 1.0).coerceIn(.5, 2.0),
        repeat = prefs.getBoolean("studioRepeat", false),
        quality = runCatching { AudioQuality.valueOf(prefs.get("studioQuality", "BEST")) }.getOrDefault(AudioQuality.BEST)
    )

    private fun fx(action: () -> Unit) { if (!closed && qaRender == null) Platform.runLater(action) }
    fun play(tracks: List<TrackItem>, index: Int) = fx { audio.playTracks(tracks, index) }
    fun toggle() = fx { audio.toggle() }
    fun next() = fx { audio.next() }
    fun previous() = fx { audio.previous() }
    fun seek(seconds: Double) = fx { audio.seek(seconds) }
    fun jump(index: Int) = fx { audio.playAt(index) }
    fun add(track: TrackItem) = fx { audio.add(track) }
    fun move(from: Int, to: Int) = fx { audio.move(from, to) }
    fun remove(at: Int) = fx { audio.remove(at) }
    fun volume(value: Double) = fx {
        val volume = value.coerceIn(0.0, 1.0)
        audio.volume.set(volume)
        if (!qaMode) prefs.putDouble("studioVolume", volume)
    }

    fun openAudio(files: List<File>) {
        val tracks = files.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in setOf("wav", "mp3", "m4a", "aac", "aiff", "aif", "mp4") }
            .map { localAudio(it) }
        if (tracks.isNotEmpty()) play(tracks, 0)
    }

    private fun localAudio(file: File, art: File? = null, isPreview: Boolean = false): TrackItem {
        val url = file.toURI().toASCIIString()
        return TrackItem(
            id = url, title = if (isPreview) "Biru Senja" else file.nameWithoutExtension,
            artist = if (isPreview) "Karisyono Studio" else "Audio lokal",
            album = if (isPreview) "Studio Sessions · 01" else null, durationMs = 0L,
            thumbnailUrl = art?.toURI()?.toASCIIString(), localUri = url
        )
    }

    suspend fun search(query: String): StudioResults = supervisorScope {
        val local = (library.state.value.recentTracks + library.state.value.likedTracks +
            library.state.value.playlists.flatMap { it.tracks }).distinctBy { it.id }.filter {
            it.isLocal && (it.title.contains(query, true) || it.artist.contains(query, true))
        }
        if (qaMode) return@supervisorScope StudioResults(local)
        val tracks = async(Dispatchers.IO) {
            if (local.isEmpty()) source.searchTracks(query, 32)
            else optional { source.searchTracks(query, 32) } ?: emptyList()
        }
        val artists = async(Dispatchers.IO) { optional { source.searchArtists(query, 12) } ?: emptyList() }
        val albums = async(Dispatchers.IO) { optional { source.searchAlbums(query, 12) } ?: emptyList() }
        StudioResults(local + tracks.await(), artists.await(), albums.await())
    }
    suspend fun recommendations(): List<TrackItem> =
        if (qaMode) emptyList() else withContext(Dispatchers.IO) { source.getHomeQuickPicks(12) }
    suspend fun artist(artist: ArtistItem) = withContext(Dispatchers.IO) { source.getArtistProfile(artist, 25) }
    suspend fun album(album: AlbumItem) = withContext(Dispatchers.IO) { source.getAlbumTracks(album, 50) }

    suspend fun lyrics(track: TrackItem): TrackLyrics? =
        if (track.isLocal) withContext(Dispatchers.IO) {
            val file = File(URI(requireNotNull(track.localUri)))
            val sidecar = File(file.parentFile, "${file.nameWithoutExtension}.lrc")
            if (sidecar.isFile && sidecar.length() in 1..262144) parseLrc(sidecar.readText()) else null
        } else withContext(Dispatchers.IO) { LyricsClient.find(track) }

    suspend fun importUrl(url: String): Int = withContext(Dispatchers.IO) {
        val canonical = YonsoundCatalogGateway.normalizePlaylistUrl(url)
        require(canonical.startsWith("https://music.youtube.com/playlist?list=") &&
            canonical.substringAfter("?list=").matches(Regex("[A-Za-z0-9_-]{8,64}"))) {
            "Masukkan URL atau ID playlist publik yang valid."
        }
        val (title, tracks) = source.fetchPublicPlaylist(canonical)
        library.createPlaylist(title, tracks, PlaylistSource.IMPORTED)
        tracks.size
    }

    fun googleConfig() = if (qaMode) GoogleConfig("", "") else GoogleConfig(
        prefs.get("supabaseUrl", properties.getProperty("supabaseUrl", "")),
        prefs.get("supabasePublishableKey", properties.getProperty("supabasePublishableKey", ""))
    )
    fun saveGoogle(config: GoogleConfig): Boolean {
        if (!config.usable || qaMode) return false
        prefs.put("supabaseUrl", config.url)
        prefs.put("supabasePublishableKey", config.key)
        return true
    }
    suspend fun googleAuthorize(): GoogleSelection = withContext(Dispatchers.IO) {
        require(!qaMode)
        val config = googleConfig()
        check(config.usable) { "Atur Google di Pengaturan sebelum mengimpor." }
        val token = google.authorize(config) { link -> Desktop.getDesktop().browse(URI(link)) }
        GoogleSelection(token, google.list(token))
    }
    suspend fun googleImport(selection: GoogleSelection, option: GooglePlaylists.Playlist): Int =
        withContext(Dispatchers.IO) {
            val playlist = google.importPlaylist(selection.token, option)
            val existing = library.state.value.playlists.filter {
                it.source == PlaylistSource.YOUTUBE_MUSIC && it.id != playlist.id
            }
            library.replaceRemotePlaylists(existing + playlist)
            playlist.tracks.size
        }
    fun formatError(error: Throwable, fallback: String) = catalogMessage(error, fallback)
    fun closeAndFlush() {
        closed = true
        if (qaRender != null) return
        val done = java.util.concurrent.CountDownLatch(1)
        Platform.runLater {
            try {
                if (::audio.isInitialized) audio.close()
                fxScope.cancel()
                Platform.exit()
            } finally { done.countDown() }
        }
        done.await(1, java.util.concurrent.TimeUnit.SECONDS)
    }

    companion object {
        private fun defaultDataDirectory(): File {
            val os = System.getProperty("os.name").lowercase(Locale.ROOT)
            val home = File(System.getProperty("user.home"))
            val old = File(System.getenv("XDG_DATA_HOME")?.takeUnless(String::isBlank)?.let(::File) ?: File(home, ".local/share"), "YonSound")
            return when {
                os.startsWith("windows") -> File(System.getenv("LOCALAPPDATA")?.let(::File) ?: home, "YonSound")
                os.startsWith("mac") && !old.isDirectory -> File(home, "Library/Application Support/YonSound")
                else -> old
            }
        }
        private val timeTag = Regex("""\[(\d{1,4}):(\d{2})(?:[.:](\d{1,3}))?]""")
        internal fun parseLrc(raw: String): TrackLyrics? {
            val lines = raw.lineSequence().flatMap { line ->
                val times = timeTag.findAll(line).toList()
                val body = timeTag.replace(line, "").trim()
                if (body.isEmpty()) emptySequence() else times.asSequence().map { match ->
                    val (minute, second, fraction) = match.destructured
                    LyricLine(minute.toLong() * 60_000 + second.toLong() * 1000 +
                        fraction.padEnd(3, '0').toLong(), body)
                }
            }.sortedBy { it.startsAtMs }.distinctBy { it.startsAtMs }.toList()
            return lines.takeUnless { it.isEmpty() }?.let { TrackLyrics(it.joinToString("\n", transform = LyricLine::text), it) }
        }
        private suspend fun <T> optional(block: suspend () -> T): T? = try { block() }
        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
    }
}
