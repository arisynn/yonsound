package com.yonsound.desktop

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.catalogMessage
import com.yonsound.engine.library.ListeningHistoryStore
import com.yonsound.engine.library.ListeningSessionTracker
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.radio.YonsoundQueueAdapter
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueTrack
import com.yonsound.engine.radio.YonsoundQueueAdapter.toTrackItem
import com.yonsound.queue.QueueContext
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleDoubleProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.collections.FXCollections
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.util.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class DesktopPlayer(
    private val scope: CoroutineScope,
    private val source: MusicSourceProvider,
    private val library: LocalLibraryStore,
    private val historyStore: ListeningHistoryStore = ListeningHistoryStore(),
    private val showMessage: (String) -> Unit
) {
    val track = SimpleObjectProperty<TrackItem?>()
    val playing = SimpleBooleanProperty(false)
    val position = SimpleDoubleProperty(0.0)
    val duration = SimpleDoubleProperty(0.0)
    val volume = SimpleDoubleProperty(0.8)
    val queue = FXCollections.observableArrayList<TrackItem>()

    private var activePlayer: MediaPlayer? = null
    private var resolveJob: Job? = null
    private var autoplayJob: Job? = null
    private var autoplaySeed: TrackItem? = null
    private var autoplayContinuation: String? = null
    private var autoplayAutomixId: String? = null
    private val autoplayIds = mutableSetOf<String>()
    private val queueEngine by lazy { YonsoundQueueAdapter.createQueueEngine(sourceProvider = source) }
    private var ended = false
    private var index = -1
    private val sessionTracker = ListeningSessionTracker { event -> historyStore.recordOrUpdate(event) }

    fun playTracks(tracks: List<TrackItem>, start: Int) {
        if (start !in tracks.indices) return
        resetAutoplay()
        queue.setAll(tracks)
        playAt(start)
    }

    fun playAt(start: Int) {
        val current = queue.getOrNull(start) ?: return
        if (start != index) autoplayJob?.cancel()
        index = start
        ended = false
        resolveJob?.cancel()
        releaseMedia()
        track.set(current)
        position.set(0.0)
        duration.set(current.durationMs / 1000.0)
        showMessage("Menyiapkan audio…")
        resolveJob = scope.launch {
            try {
                val stream = source.resolveStream(current.id, AudioQuality.BEST)
                val media = Media(stream.url)
                val player = MediaPlayer(media)
                activePlayer = player
                player.volumeProperty().bind(volume)
                player.currentTimeProperty().addListener { _, _, time ->
                    position.set(time.toSeconds())
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, playing.get())
                }
                player.setOnReady {
                    val total = player.totalDuration.toSeconds()
                    if (total.isFinite() && total > 0) duration.set(total)
                    showMessage("")
                }
                player.setOnPlaying {
                    playing.set(true)
                    library.recordPlayed(current)
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, true)
                    extendQueue(current, start)
                }
                player.setOnPaused {
                    playing.set(false)
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, false)
                }
                player.setOnEndOfMedia {
                    playing.set(false)
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, false)
                    sessionTracker.flush()
                    if (index + 1 < queue.size) {
                        next()
                    } else {
                        ended = true
                        position.set(duration.get())
                    }
                }
                player.setOnError {
                    playing.set(false)
                    source.invalidateStream(AudioQuality.BEST, stream)
                    showMessage("Audio gagal diputar. Pilih lagu atau coba putar lagi.")
                }
                player.play()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMessage(catalogMessage(error, "Audio tidak dapat diputar di desktop."))
            }
        }
    }

    fun next() = playAt(index + 1)

    fun previous() {
        if (position.get() > 3) seek(0.0) else playAt(index - 1)
    }

    fun toggle() {
        val player = activePlayer
        if (player != null && ended) ended = false
        when {
            player == null && resolveJob?.isActive != true -> playAt(index)
            player == null -> Unit
            playing.get() -> player.pause()
            else -> {
                if (position.get() >= duration.get() && duration.get() > 0) player.seek(Duration.ZERO)
                player.play()
            }
        }
    }

    fun seek(seconds: Double) {
        activePlayer?.seek(Duration.seconds(seconds.coerceIn(0.0, duration.get())))
    }

    fun add(track: TrackItem) {
        val automatic = (index + 1 until queue.size).firstOrNull { queue[it].id in autoplayIds }
        if (automatic != null) queue.remove(automatic, queue.size)
        resetAutoplay()
        queue.add(track)
    }

    private fun extendQueue(current: TrackItem, at: Int) {
        if ((queue.size - 1 - at) > 3 || autoplayJob?.isActive == true) return
        val seed = autoplaySeed?.takeIf { current.id in autoplayIds } ?: current
        autoplaySeed = seed
        val lib = library.state.value
        val tasteProfile = YonsoundQueueAdapter.buildTasteProfile(lib, historyStore.events.value)
        val context = QueueContext(
            seedTrack = seed.toQueueTrack(),
            currentTrack = current.toQueueTrack(),
            sessionHistory = lib.recentTracks.take(20).map { it.toQueueTrack() },
            currentQueue = queue.toList().map { it.toQueueTrack() },
            continuationToken = autoplayContinuation,
            automixPlaylistId = autoplayAutomixId,
            tasteProfile = tasteProfile,
            desiredCount = 8
        )
        autoplayJob = scope.launch {
            val batch = queueEngine.nextBatch(context)
            autoplayContinuation = batch.continuationToken
            batch.automixPlaylistId?.let { autoplayAutomixId = it }
            val existingIds = queue.mapTo(HashSet()) { it.id }
            val recommendations = batch.tracks.map { it.toTrackItem() }.filter { it.id !in existingIds }
            if (recommendations.isEmpty() || index != at || track.get()?.id != current.id) {
                return@launch
            }
            queue.addAll(recommendations)
            autoplayIds.addAll(recommendations.map { it.id })
            if (ended) next()
        }
    }

    private fun resetAutoplay() {
        autoplayJob?.cancel()
        autoplayJob = null
        autoplaySeed = null
        autoplayContinuation = null
        autoplayAutomixId = null
        autoplayIds.clear()
        queueEngine.resetSession()
    }

    fun close() {
        sessionTracker.flush()
        resolveJob?.cancel()
        resetAutoplay()
        releaseMedia()
    }

    private fun releaseMedia() {
        sessionTracker.flush()
        activePlayer?.let {
            it.volumeProperty().unbind()
            it.dispose()
        }
        activePlayer = null
        playing.set(false)
    }
}
