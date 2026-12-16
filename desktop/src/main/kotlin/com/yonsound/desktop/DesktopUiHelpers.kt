/**
 * Reusable JavaFX widget factories, icon/artwork loaders, and track ListView builder for YonSound Desktop.
 *
 * Role: Provides [DesktopUiKit], [DESKTOP_SUPPORT_EMAIL], and [DESKTOP_PRIVACY_URL] used across
 * [DesktopApp], [DesktopDetailsController], and [buildDesktopPlayerBar].
 */
package com.yonsound.desktop

import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.LocalLibraryStore
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ContentDisplay
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.MenuItem
import javafx.scene.control.Tooltip
import javafx.scene.effect.Blend
import javafx.scene.effect.BlendMode
import javafx.scene.effect.ColorInput
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.scene.paint.Color

internal const val DESKTOP_SUPPORT_EMAIL = "yondev.official@outlook.com"
internal const val DESKTOP_PRIVACY_URL = "https://github.com/arisynn/yonsound/blob/main/desktop/PRIVACY.md"

internal class DesktopUiKit(
    private val resourceOwner: Class<*>
) {
    private val iconImages = mutableMapOf<String, Image>()

    fun wordmark(width: Double): ImageView = ImageView(image("/brand/wordmark.png")).apply {
        fitWidth = width
        isPreserveRatio = true
        accessibleText = "YonSound"
    }

    fun artwork(track: TrackItem?, size: Double): Node {
        val picture = ImageView().apply {
            fitWidth = size
            fitHeight = size
            isSmooth = true
            image = iconImage("vinyl-badge")
        }
        track?.thumbnailUrl?.takeIf { it.startsWith("https://") }?.let { url ->
            val loaded = Image(url, size * 2, size * 2, true, true, true)
            fun display() {
                if (!loaded.isError && loaded.progress == 1.0) picture.image = loaded
            }
            loaded.progressProperty().addListener { _, _, _ -> display() }
            display()
        }
        return picture
    }

    fun image(name: String): Image =
        Image(requireNotNull(resourceOwner.getResourceAsStream(name)))

    fun iconImage(name: String): Image =
        iconImages.getOrPut(name) { image("/icons/$name.png") }

    fun icon(name: String, size: Double = 18.0, darkInk: Boolean = false): ImageView =
        ImageView(iconImage(name)).apply {
            fitWidth = size
            fitHeight = size
            isPreserveRatio = true
            isSmooth = true
            isMouseTransparent = true
            if (darkInk) {
                effect = Blend(BlendMode.SRC_ATOP, null, ColorInput(0.0, 0.0, size, size, Color.web("#0d151f")))
            }
        }

    fun action(text: String, iconName: String? = null, onClick: () -> Unit): Button =
        Button(text).apply {
            iconName?.let { graphic = icon(it) }
            setOnAction { onClick() }
        }

    fun primary(text: String, iconName: String? = null, onClick: () -> Unit): Button =
        action(text, onClick = onClick).apply {
            iconName?.let { graphic = icon(it, darkInk = true) }
            styleClass.add("primary")
        }

    fun transport(
        label: String,
        iconName: String,
        primary: Boolean = false,
        onClick: () -> Unit
    ): Button = action("", onClick = onClick).apply {
        graphic = icon(iconName, 22.0, darkInk = primary)
        contentDisplay = ContentDisplay.GRAPHIC_ONLY
        accessibleText = label
        tooltip = Tooltip(label)
        styleClass.add("transport")
        if (primary) styleClass.add("primary")
    }

    fun trackList(
        player: DesktopPlayer,
        library: LocalLibraryStore,
        onStatus: (String) -> Unit,
        onRefreshFavoritesPage: () -> Unit,
        onPlay: (Int) -> Unit
    ): ListView<TrackItem> = ListView<TrackItem>().apply {
        setCellFactory {
            object : ListCell<TrackItem>() {
                override fun updateItem(item: TrackItem?, empty: Boolean) {
                    super.updateItem(item, empty)
                    graphic = null
                    text = null
                    contextMenu = null
                    if (empty || item == null) return
                    val title = Label(item.title).apply { styleClass.add("track-title") }
                    val artist = Label(item.artist).apply { styleClass.add("muted") }
                    val meta = VBox(4.0, title, artist)
                    HBox.setHgrow(meta, Priority.ALWAYS)
                    graphic = HBox(10.0, artwork(item, 42.0), meta).apply { alignment = Pos.CENTER_LEFT }
                    contextMenu = ContextMenu(
                        MenuItem("Putar", icon("play")).apply { setOnAction { onPlay(index) } },
                        MenuItem("Tambah ke antrean", icon("queue-music")).apply { setOnAction { player.add(item) } },
                        MenuItem("Suka / batal suka", icon("favorite-outline")).apply {
                            setOnAction {
                                val liked = library.toggleLike(item)
                                onStatus(if (liked) "Ditambahkan ke Disukai." else "Dihapus dari Disukai.")
                                onRefreshFavoritesPage()
                            }
                        }
                    )
                }
            }
        }
        setOnMouseClicked {
            if (it.button == MouseButton.PRIMARY && it.clickCount == 2 && selectionModel.selectedIndex >= 0) {
                onPlay(selectionModel.selectedIndex)
            }
        }
        setOnKeyPressed {
            if (it.code == KeyCode.ENTER && selectionModel.selectedIndex >= 0) onPlay(selectionModel.selectedIndex)
        }
    }
}
