/**
 * Bottom playback transport bar for [DesktopApp].
 *
 * Role: Renders [buildDesktopPlayerBar] with active track artwork/metadata, play/pause/skip/like buttons,
 * interactive seek slider, volume slider, and status text line.
 */
package com.yonsound.desktop

import com.yonsound.engine.library.LocalLibraryStore
import javafx.geometry.Pos
import javafx.scene.control.Label
import javafx.scene.control.Slider
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox

internal fun buildDesktopPlayerBar(
    player: DesktopPlayer,
    library: LocalLibraryStore,
    uiKit: DesktopUiKit,
    status: Label,
    onRefreshFavoritesPage: () -> Unit
): VBox {
    val cover = StackPane(uiKit.artwork(null, 58.0))
    val title = Label("Belum ada lagu").apply { styleClass.add("track-title") }
    val artist = Label().apply { styleClass.add("muted") }
    val trackInfo = HBox(10.0, cover, VBox(4.0, title, artist)).apply {
        minWidth = 150.0
        prefWidth = 265.0
        alignment = Pos.CENTER_LEFT
    }
    val play = uiKit.transport("Putar", "play", primary = true, onClick = player::toggle)
    val like = uiKit.transport("Suka", "favorite-outline") {
        player.track.get()?.let { track ->
            status.text = if (library.toggleLike(track)) "Ditambahkan ke Disukai." else "Dihapus dari Disukai."
            onRefreshFavoritesPage()
        }
    }
    play.disableProperty().bind(player.track.isNull())
    like.disableProperty().bind(player.track.isNull())
    player.track.addListener { _, _, track ->
        cover.children.setAll(uiKit.artwork(track, 58.0))
        title.text = track?.title ?: "Belum ada lagu"
        artist.text = track?.artist.orEmpty()
    }
    player.playing.addListener { _, _, playing ->
        val label = if (playing) "Jeda" else "Putar"
        play.accessibleText = label
        play.tooltip.text = label
        play.graphic = uiKit.icon(if (playing) "pause" else "play", 22.0, darkInk = true)
    }
    val elapsed = Label("0:00").apply { styleClass.add("muted") }
    val seek = Slider(0.0, 1.0, 0.0).apply {
        maxProperty().bind(player.duration)
        disableProperty().bind(player.track.isNull())
        setOnMouseReleased { player.seek(value) }
        setOnKeyReleased { player.seek(value) }
    }
    player.position.addListener { _, _, position ->
        val seconds = position.toLong().coerceAtLeast(0)
        elapsed.text = "%d:%02d".format(seconds / 60, seconds % 60)
        if (!seek.isValueChanging) seek.value = position.toDouble()
    }
    HBox.setHgrow(seek, Priority.ALWAYS)
    val buttons = HBox(
        8.0,
        uiKit.transport("Sebelumnya", "skip-previous", onClick = player::previous),
        play,
        uiKit.transport("Berikutnya", "skip-next", onClick = player::next),
        like
    )
    buttons.alignment = Pos.CENTER
    val playback = VBox(6.0, buttons, HBox(6.0, elapsed, seek))
    HBox.setHgrow(playback, Priority.ALWAYS)
    val volume = Slider(0.0, 1.0, 0.8).apply {
        maxWidth = 90.0
        player.volume.bind(valueProperty())
    }
    val row = HBox(16.0, trackInfo, playback, VBox(4.0, Label("Volume"), volume)).apply {
        alignment = Pos.CENTER
    }
    return VBox(4.0, status, row).apply { styleClass.add("player") }
}
