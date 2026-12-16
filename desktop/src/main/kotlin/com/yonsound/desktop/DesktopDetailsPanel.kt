/**
 * Right-hand details sidebar (Queue & Synced Lyrics tabs) for [DesktopApp].
 *
 * Role: Manages [DesktopDetailsController], async lyrics loading via [LyricsClient],
 * live line highlight tracking on playback position updates, and tap-to-seek lyrics rows.
 */
package com.yonsound.desktop

import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.Tab
import javafx.scene.control.TabPane
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class DesktopDetailsController(
    private val scope: CoroutineScope,
    private val player: DesktopPlayer,
    private val library: LocalLibraryStore,
    private val uiKit: DesktopUiKit,
    private val onStatus: (String) -> Unit,
    private val onRefreshFavoritesPage: () -> Unit
) {
    private lateinit var tabs: TabPane
    private lateinit var lyricsTab: Tab
    private lateinit var lyricsView: ListView<String>
    private val lyricCredit = Label("LRCLIB").apply { styleClass.add("muted") }

    private var lyrics: TrackLyrics? = null
    private var lyricsTrackId: String? = null
    private var activeLyric = -1
    private var lyricsJob: Job? = null

    fun build(): VBox {
        val queueList = uiKit.trackList(
            player = player,
            library = library,
            onStatus = onStatus,
            onRefreshFavoritesPage = onRefreshFavoritesPage,
            onPlay = player::playAt
        )
        queueList.items = player.queue
        queueList.placeholder = Label("Antrean masih kosong.").apply { styleClass.add("muted") }

        lyricsView = ListView<String>().apply {
            styleClass.add("lyrics-list")
            placeholder = Label("Putar lagu untuk melihat lirik.").apply { styleClass.add("muted") }
            setCellFactory {
                object : ListCell<String>() {
                    override fun updateItem(item: String?, empty: Boolean) {
                        super.updateItem(item, empty)
                        graphic = if (empty || item == null) null else Label(item).apply {
                            isWrapText = true
                            prefWidthProperty().bind(lyricsView.widthProperty().subtract(34))
                        }
                    }
                }
            }
            setOnMouseClicked {
                if (it.button == MouseButton.PRIMARY) seekToSelectedLyric()
            }
            setOnKeyPressed {
                if (it.code == KeyCode.ENTER) seekToSelectedLyric()
            }
        }
        val lyricsPanel = VBox(5.0, lyricsView, lyricCredit)
        VBox.setVgrow(lyricsView, Priority.ALWAYS)
        lyricsTab = Tab("Lirik", lyricsPanel).apply { graphic = uiKit.icon("lyrics") }
        val queueTab = Tab("Antrean", queueList).apply { graphic = uiKit.icon("queue-music") }
        tabs = TabPane(queueTab, lyricsTab).apply {
            tabClosingPolicy = TabPane.TabClosingPolicy.UNAVAILABLE
            selectionModel.selectedItemProperty().addListener { _, _, tab ->
                if (tab == lyricsTab) loadLyrics()
            }
        }
        VBox.setVgrow(tabs, Priority.ALWAYS)
        player.track.addListener { _, _, _ -> if (tabs.selectionModel.selectedItem == lyricsTab) loadLyrics() }
        player.position.addListener { _, _, seconds ->
            if (tabs.selectionModel.selectedItem != lyricsTab) return@addListener
            val active = lyrics?.activeLine((seconds.toDouble() * 1000).toLong()) ?: -1
            if (active == activeLyric) return@addListener
            activeLyric = active
            if (active >= 0) {
                lyricsView.selectionModel.select(active)
                lyricsView.scrollTo((active - 2).coerceAtLeast(0))
            } else {
                lyricsView.selectionModel.clearSelection()
            }
        }
        return VBox(tabs).apply {
            minWidth = 266.0
            prefWidth = 316.0
            styleClass.add("details")
        }
    }

    private fun seekToSelectedLyric() {
        lyrics?.lines?.getOrNull(lyricsView.selectionModel.selectedIndex)?.let {
            player.seek(it.startsAtMs / 1000.0)
        }
    }

    private fun loadLyrics() {
        val track = player.track.get() ?: return
        if (lyricsTrackId == track.id) return
        lyricsTrackId = track.id
        lyricsJob?.cancel()
        lyrics = null
        activeLyric = -1
        lyricsView.items.clear()
        lyricsView.placeholder = Label("Memuat lirik…")
        lyricsJob = scope.launch {
            try {
                val result = LyricsClient.find(track)
                lyrics = result
                lyricsView.items.setAll(
                    when {
                        result == null -> emptyList()
                        result.instrumental -> listOf("Lagu instrumental.")
                        result.lines.isEmpty() -> result.text.lines()
                        else -> result.lines.map { it.text }
                    }
                )
                lyricsView.placeholder = Label("Lirik belum tersedia.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                lyricsTrackId = null
                lyricsView.placeholder = uiKit.action("Coba lagi") { loadLyrics() }
            }
        }
    }
}
