/**
 * Main JavaFX Application and entry launcher for YonSound Desktop.
 *
 * Role: Hosts [DesktopLauncher] and [DesktopApp], managing catalog/library stores,
 * navigation sidebar, Explore/Favorites/Playlists/About workspace pages, Google/public
 * playlist import flows, and composing [DesktopDetailsController] + [buildDesktopPlayerBar].
 *
 * Invariant: Keeps `com.yonsound.desktop.DesktopLauncher` and `dataDir` (`YonSound/library.json`,
 * `rewind_history.json`, `player-cipher`, Java `Preferences`) unchanged.
 */
package com.yonsound.desktop

import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.YonsoundCatalogGateway
import com.yonsound.engine.catalog.catalogMessage
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.library.ListeningHistoryStore
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.network.IdentityRotator
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.streaming.YonsoundStreamResolver
import javafx.animation.FadeTransition
import javafx.application.Application
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.ChoiceDialog
import javafx.scene.control.ContentDisplay
import javafx.scene.control.Hyperlink
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.control.TextField
import javafx.scene.control.TextInputDialog
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.scene.text.Font
import javafx.stage.Screen
import javafx.stage.Stage
import javafx.util.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.javafx.JavaFx
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Properties
import java.util.prefs.Preferences

object DesktopLauncher {
    @JvmStatic
    fun main(args: Array<String>) {
        if ("--classic" in args) Application.launch(DesktopApp::class.java, *args)
        else com.yonsound.desktop.studio.launchStudio(args)
    }
}

class DesktopApp : Application() {
    private val isWindows = System.getProperty("os.name").orEmpty().contains("Windows", ignoreCase = true)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.JavaFx)
    private val dataDir = run {
        val baseDir = if (isWindows) {
            System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
        } else {
            System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), ".local/share").absolutePath
        }
        File(baseDir, "YonSound")
    }
    private val identities = IdentityRotator()
    private val playerCipher = YonsoundPlayerCipher(cacheDir = File(dataDir, "player-cipher"))
    private val source = YonsoundCatalogGateway(
        identities = identities,
        allowsMimeType = { it.equals("audio/mp4", ignoreCase = true) },
        streamResolver = YonsoundStreamResolver(
            cipher = playerCipher,
            visitorData = VisitorDataStore::get,
            identities = identities
        )
    )
    private val library = LocalLibraryStore(File(dataDir, "library.json"))
    private val historyStore = ListeningHistoryStore(File(dataDir, "rewind_history.json"))
    private val properties = Properties().apply {
        DesktopApp::class.java.getResourceAsStream("/yonsound.properties")?.use { load(it) }
    }
    private val preferences = Preferences.userNodeForPackage(DesktopApp::class.java)
    private val google = GooglePlaylists()
    private val uiKit = DesktopUiKit(DesktopApp::class.java)

    private lateinit var window: Stage
    private lateinit var player: DesktopPlayer
    private lateinit var center: VBox
    private lateinit var heading: Label
    private lateinit var searchBox: TextField
    private lateinit var status: Label
    private lateinit var detailsController: DesktopDetailsController

    private var searchJob: Job? = null
    private var oauthJob: Job? = null
    private var page = "Jelajah"
    private var queryTitle = ""
    private var searchResult = emptyList<TrackItem>()

    override fun start(stage: Stage) {
        window = stage
        VisitorDataStore.attachStorage(
            load = {
                val id = preferences.get("visitorId", null)
                if (id != null) id to preferences.getLong("visitorAt", 0L) else null
            },
            save = { id, at ->
                preferences.put("visitorId", id)
                preferences.putLong("visitorAt", at)
            }
        )
        status = Label().apply { styleClass.add("muted") }
        player = DesktopPlayer(scope, source, library, historyStore) { status.text = it }
        heading = Label("Jelajah").apply { styleClass.add("heading") }
        searchBox = TextField().apply {
            promptText = "Cari lagu atau artis"
            setOnAction { search() }
        }
        center = VBox(16.0).apply { styleClass.add("workspace") }
        detailsController = DesktopDetailsController(
            scope = scope,
            player = player,
            library = library,
            uiKit = uiKit,
            onStatus = { status.text = it },
            onRefreshFavoritesPage = { if (page == "Disukai") showPage(page) }
        )
        val layout = BorderPane().apply {
            left = sidebar()
            center = this@DesktopApp.center
            right = detailsController.build()
            bottom = buildDesktopPlayerBar(
                player = player,
                library = library,
                uiKit = uiKit,
                status = status,
                onRefreshFavoritesPage = { if (page == "Disukai") renderPage() }
            )
        }
        val splash = StackPane(uiKit.wordmark(262.0)).apply {
            styleClass.add("splash")
            isMouseTransparent = true
        }
        val root = StackPane(layout, splash)
        listOf(
            "/fonts/YonSoundSans-Regular.otf",
            "/fonts/YonSoundSans-Medium.otf",
            "/fonts/YonSoundSans-SemiBold.otf",
            "/fonts/YonSoundSans-Bold.otf"
        ).forEach { path ->
            javaClass.getResourceAsStream(path)?.use { Font.loadFont(it, 14.0) }
        }
        val bounds = Screen.getPrimary().visualBounds
        val initialWidth = minOf(1160.0, (bounds.width - 16.0).coerceAtLeast(860.0))
        val initialHeight = minOf(725.0, (bounds.height - 40.0).coerceAtLeast(560.0))
        val scene = Scene(root, initialWidth, initialHeight)
        scene.stylesheets += requireNotNull(javaClass.getResource("/yonsound.css")).toExternalForm()
        stage.title = "YonSound ${properties.getProperty("version")}"
        stage.icons += uiKit.image("/app-icon.png")
        stage.scene = scene
        stage.minWidth = 860.0
        stage.minHeight = 560.0
        renderPage()
        stage.show()
        FadeTransition(Duration.millis(480.0), splash).apply {
            delay = Duration.millis(200.0)
            fromValue = 1.0
            toValue = 0.0
            setOnFinished { root.children.remove(splash) }
            play()
        }
    }

    override fun stop() {
        player.close()
        scope.cancel()
    }

    private fun sidebar(): VBox = VBox(9.0).apply {
        styleClass.add("sidebar")
        val navigation = listOf(
            "Jelajah" to "explore",
            "Disukai" to "favorite-outline",
            "Playlist" to "library",
            "Tentang" to "person"
        )
        val buttons = navigation.map { (name, icon) ->
            uiKit.action(name, icon) { showPage(name) }.apply {
                maxWidth = Double.MAX_VALUE
                alignment = Pos.CENTER_LEFT
                styleClass.add("navigation")
                if (name == page) styleClass.add("selected")
            }
        }
        buttons.forEachIndexed { index, button ->
            button.setOnAction {
                buttons.forEach { it.styleClass.remove("selected") }
                button.styleClass.add("selected")
                showPage(navigation[index].first)
            }
        }
        children.addAll(uiKit.wordmark(135.0), VBox(4.0, *buttons.toTypedArray()))
    }

    private fun showPage(name: String) {
        page = name
        renderPage()
    }

    private fun renderPage() {
        heading.text = page
        center.children.setAll(heading)
        when (page) {
            "Jelajah" -> {
                val searchBar = HBox(9.0, searchBox, uiKit.primary("Cari", "search") { search() })
                HBox.setHgrow(searchBox, Priority.ALWAYS)
                center.children.add(searchBar)
                val tracks = if (queryTitle.isEmpty()) library.state.value.recentTracks else searchResult
                center.children.add(Label(if (queryTitle.isEmpty()) "Terakhir diputar" else queryTitle).apply {
                    styleClass.add("section")
                })
                showTracks(tracks, if (queryTitle.isEmpty()) "Cari lagu untuk mulai memutar." else "Belum ada hasil.")
            }
            "Disukai" -> showTracks(library.state.value.likedTracks, "Lagu yang disukai akan muncul di sini.")
            "Playlist" -> showPlaylists()
            else -> showAbout()
        }
    }

    private fun showTracks(tracks: List<TrackItem>, empty: String) {
        val list = uiKit.trackList(
            player = player,
            library = library,
            onStatus = { status.text = it },
            onRefreshFavoritesPage = { if (page == "Disukai") showPage(page) }
        ) { row ->
            if (page == "Jelajah") player.playTracks(listOf(tracks[row]), 0)
            else player.playTracks(tracks, row)
        }
        list.items.setAll(tracks)
        list.placeholder = Label(empty).apply { styleClass.add("muted") }
        VBox.setVgrow(list, Priority.ALWAYS)
        center.children.add(list)
    }

    private fun search() {
        val query = searchBox.text.trim()
        queryTitle = query
        searchResult = emptyList()
        searchJob?.cancel()
        renderPage()
        if (query.isEmpty()) return
        status.text = "Mencari…"
        searchJob = scope.launch {
            try {
                searchResult = source.searchTracks(query)
                if (page == "Jelajah") renderPage()
                status.text = ""
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status.text = catalogMessage(error, "Pencarian gagal. Coba lagi.")
            }
        }
    }

    private fun showPlaylists() {
        center.children.add(
            HBox(
                8.0,
                uiKit.primary("Impor dengan Google") { importGoogle() },
                uiKit.action("Impor URL", "link") { importPublic() },
                Hyperlink("Privasi").apply { setOnAction { hostServices.showDocument(DESKTOP_PRIVACY_URL) } }
            ).apply { alignment = Pos.CENTER_LEFT }
        )
        val playlists = ListView<String>().apply {
            items.setAll(library.state.value.playlists.map { "${it.title}  ·  ${it.tracks.size} lagu" })
            placeholder = Label("Belum ada playlist.", uiKit.icon("library-empty", 88.0)).apply {
                contentDisplay = ContentDisplay.TOP
                graphicTextGap = 9.0
                styleClass.add("muted")
            }
            setOnMouseClicked {
                if (it.button == MouseButton.PRIMARY && it.clickCount == 2) {
                    openPlaylist(selectionModel.selectedIndex)
                }
            }
            setOnKeyPressed { if (it.code == KeyCode.ENTER) openPlaylist(selectionModel.selectedIndex) }
        }
        VBox.setVgrow(playlists, Priority.ALWAYS)
        center.children.addAll(playlists, uiKit.action("Buka playlist") { openPlaylist(playlists.selectionModel.selectedIndex) })
    }

    private fun openPlaylist(index: Int) {
        val playlist = library.state.value.playlists.getOrNull(index) ?: return
        heading.text = playlist.title
        center.children.setAll(heading, uiKit.action("Kembali ke playlist") { renderPage() })
        showTracks(playlist.tracks, "Playlist ini kosong.")
    }

    private fun importPublic() {
        val dialog = TextInputDialog().apply {
            initOwner(window)
            title = "Impor playlist"
            headerText = "Masukkan URL playlist publik"
        }
        val url = dialog.showAndWait().orElse("").trim()
        if (url.isEmpty()) return
        val listId = runCatching { YonsoundCatalogGateway.normalizePlaylistUrl(url) }.getOrNull()
        if (listId == null || !listId.startsWith("https://music.youtube.com/playlist?list=") ||
            !listId.substringAfter("?list=").matches(Regex("[A-Za-z0-9_-]{8,64}"))
        ) {
            status.text = "URL atau ID playlist YouTube tidak valid."
            return
        }
        scope.launch {
            status.text = "Mengimpor playlist…"
            try {
                val (title, tracks) = source.fetchPublicPlaylist(listId)
                library.createPlaylist(title, tracks, PlaylistSource.IMPORTED)
                if (page == "Playlist") renderPage()
                status.text = "Playlist diimpor."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status.text = catalogMessage(error, "Playlist gagal diimpor.")
            }
        }
    }

    private fun importGoogle() {
        if (oauthJob?.isActive == true) return
        val config = loadGoogleConfig()
        if (!config.usable) {
            editGoogleConfig()
            return
        }
        oauthJob = scope.launch {
            try {
                status.text = "Selesaikan izin Google di browser."
                val token = google.authorize(config, hostServices::showDocument)
                val playlists = google.list(token)
                if (playlists.isEmpty()) {
                    status.text = "Akun ini belum memiliki playlist YouTube."
                    return@launch
                }
                val selected = ChoiceDialog(playlists.first(), playlists).apply {
                    initOwner(window)
                    title = "Impor dengan Google"
                    headerText = "Pilih playlist YouTube"
                }.showAndWait().orElse(null)
                if (selected == null) {
                    status.text = ""
                    return@launch
                }
                status.text = "Mengimpor playlist…"
                val playlist = google.importPlaylist(token, selected)
                val others = library.state.value.playlists.filter {
                    it.source == PlaylistSource.YOUTUBE_MUSIC && it.id != playlist.id
                }
                library.replaceRemotePlaylists(others + playlist)
                if (page == "Playlist") renderPage()
                status.text = "Playlist diimpor (${playlist.tracks.size} lagu)."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IllegalStateException) {
                status.text = error.message ?: "Impor Google gagal."
            } catch (_: Exception) {
                status.text = "Koneksi Google gagal. Periksa pengaturan atau coba lagi."
            }
        }
    }

    private fun loadGoogleConfig() = GoogleConfig(
        preferences.get("supabaseUrl", properties.getProperty("supabaseUrl", "")),
        preferences.get("supabasePublishableKey", properties.getProperty("supabasePublishableKey", ""))
    )

    private fun editGoogleConfig() {
        val existing = loadGoogleConfig()
        fun ask(label: String, current: String): String? = TextInputDialog(current).apply {
            initOwner(window)
            title = "Pengaturan koneksi Google"
            headerText = label
        }.showAndWait().orElse(null)?.trim()
        val url = ask("Project URL Supabase", existing.url) ?: return
        val key = ask("Publishable key Supabase", existing.key) ?: return
        val config = GoogleConfig(url, key)
        if (config.usable) {
            preferences.put("supabaseUrl", config.url)
            preferences.put("supabasePublishableKey", config.key)
            status.text = "Pengaturan tersimpan. Pilih Impor dengan Google."
        } else {
            status.text = "Gunakan Project URL supabase.co dan key yang diawali sb_publishable_."
        }
    }

    private fun showAbout() {
        val platformLabel = if (isWindows) "Windows" else "Linux"
        val hero = VBox(
            8.0,
            uiKit.wordmark(180.0),
            Label("Versi ${properties.getProperty("version")} · $platformLabel").apply { styleClass.add("muted") },
            Label("Crafted by Karisyono")
        ).apply { styleClass.add("about-card") }
        val support = VBox(
            10.0,
            Label("Kontak dan masukan").apply { styleClass.add("section") },
            uiKit.action(DESKTOP_SUPPORT_EMAIL) { contact("Kontak") },
            HBox(
                8.0,
                uiKit.primary("Laporkan bug", "bug-report") { contact("Laporan bug") },
                uiKit.action("Usulkan fitur", "lightbulb") { contact("Usulan fitur") },
                uiKit.action("Salin email", "copy") { copySupportEmail() }
            )
        ).apply { styleClass.add("about-card") }
        center.children.addAll(
            hero,
            support,
            HBox(
                8.0,
                uiKit.action("Situs Resmi") { hostServices.showDocument("https://yonsound.my.id") },
                uiKit.action("Rilis GitHub") { hostServices.showDocument("https://github.com/arisynn/yonsound/releases/latest") }
            ),
            uiKit.action("Kebijakan privasi") { hostServices.showDocument(DESKTOP_PRIVACY_URL) },
            uiKit.action("Pengaturan koneksi Google", "settings") { editGoogleConfig() }
        )
    }

    private fun contact(reason: String) {
        val subject = "YonSound ${properties.getProperty("version")} — $reason"
        val encoded = URLEncoder.encode(subject, StandardCharsets.UTF_8).replace("+", "%20")
        val mailtoUri = "mailto:$DESKTOP_SUPPORT_EMAIL?subject=$encoded"
        try {
            val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
            if (desktop != null && desktop.isSupported(Desktop.Action.MAIL)) {
                desktop.mail(URI.create(mailtoUri))
            } else if (!isWindows) {
                hostServices.showDocument(mailtoUri)
            } else {
                copySupportEmail()
            }
        } catch (_: Exception) {
            copySupportEmail()
        }
    }

    private fun copySupportEmail() {
        Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString(DESKTOP_SUPPORT_EMAIL) })
        status.text = "Alamat email disalin."
    }
}
