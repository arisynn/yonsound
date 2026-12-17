package com.yonsound.desktop

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.RadioMood
import java.io.File
import java.net.URI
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
import com.yonsound.queue.QueueDecision
import com.yonsound.queue.QueueFeedbackEvent
import com.yonsound.queue.QueueOrigin
import com.yonsound.queue.QueueMoodMode
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleDoubleProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.collections.FXCollections
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.util.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val queueIndex get() = index
    var autoplay = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                autoplayJob?.cancel()
                autoplayJob = null
                autoplaySeed = null
                autoplayContinuation = null
                autoplayAutomixId = null
                queueEngine.resetSession()
            }
        }
    var mood = RadioMood.MATCH
        set(value) { if (field != value) { field = value; changeRadio() } }
    var speed = 1.0
        set(value) { field = value.coerceIn(0.5, 2.0); activePlayer?.rate = field }
    var repeatTrack = false
    var quality = AudioQuality.BEST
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
                val selectedQuality = quality
                val local = current.localUri?.let { raw ->
                    val uri = URI(raw)
                    require(uri.scheme == "file" && File(uri).isFile) { "Berkas audio tidak tersedia." }
                    uri.toASCIIString()
                }
                val stream = if (local == null) source.resolveStream(current.id, selectedQuality) else null
                val media = Media(local ?: requireNotNull(stream).url)
                val player = MediaPlayer(media)
                activePlayer = player
                player.rate = speed
                var recorded = false
                player.volumeProperty().bind(volume)
                player.currentTimeProperty().addListener { _, _, time ->
                    if (activePlayer !== player) return@addListener
                    position.set(time.toSeconds())
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, playing.get())
                }
                player.setOnReady {
                    if (activePlayer !== player) return@setOnReady
                    val total = player.totalDuration.toSeconds()
                    if (total.isFinite() && total > 0) duration.set(total)
                    showMessage("")
                }
                player.setOnPlaying {
                    if (activePlayer !== player) return@setOnPlaying
                    playing.set(true)
                    if (!recorded) {
                        library.recordPlayed(current)
                        recorded = true
                    }
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, true)
                    extendQueue(current, index)
                }
                player.setOnPaused {
                    if (activePlayer !== player) return@setOnPaused
                    playing.set(false)
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, false)
                }
                player.setOnEndOfMedia {
                    if (activePlayer !== player) return@setOnEndOfMedia
                    playing.set(false)
                    val durMs = (duration.get() * 1000.0).toLong().coerceAtLeast(current.durationMs)
                    sessionTracker.onPlaybackProgress(current, durMs, false)
                    if (!repeatTrack) recordFeedback(current, durMs, player, explicitNext = false)
                    sessionTracker.flush()
                    if (repeatTrack) {
                        player.seek(Duration.ZERO)
                        player.play()
                    } else if (index + 1 < queue.size) {
                        playAt(index + 1)
                    } else {
                        ended = true
                        position.set(duration.get())
                        // One last chance if the earlier refill ended during an outage.
                        extendQueue(current, index)
                    }
                }
                player.setOnError {
                    if (activePlayer !== player) return@setOnError
                    playing.set(false)
                    if (stream != null) source.invalidateStream(selectedQuality, stream)
                    showMessage("Audio gagal diputar. Pilih lagu atau coba putar lagi.")
                }
                media.setOnError {
                    if (activePlayer !== player) return@setOnError
                    playing.set(false)
                    showMessage("Format atau perangkat audio tidak tersedia.")
                }
                player.play()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMessage(catalogMessage(error, "Audio tidak dapat diputar di desktop."))
            }
        }
    }

    private fun recordFeedback(current: TrackItem, durationMs: Long, player: MediaPlayer, explicitNext: Boolean) {
        if (!autoplay || current.isLocal) return
        val listened = sessionTracker.listenedMs(current.id)
        val origin = if (current.id in autoplayIds) QueueOrigin.AUTOPLAY else QueueOrigin.MANUAL
        when (QueueDecision.feedback(
            origin, listened, durationMs, explicitNext, naturalEnd = !explicitNext,
            enabled = autoplay, failed = player.error != null || player.media.error != null
        )) {
            QueueFeedbackEvent.COMPLETED -> queueEngine.recordCompletion(current.toQueueTrack(), listened, durationMs)
            QueueFeedbackEvent.SKIPPED_FAST -> {
                queueEngine.recordSkip(current.toQueueTrack(), listened)
                if (queueEngine.consumeSkipRefreshSignal()) {
                    autoplayContinuation = null
                    autoplayAutomixId = null
                }
            }
            else -> queueEngine.breakSkipStreak()
        }
    }

    fun next() {
        if (index + 1 !in queue.indices) return
        val current = track.get()
        val player = activePlayer
        if (current != null && player != null && !ended) {
            recordFeedback(current, (duration.get() * 1000.0).toLong(), player, explicitNext = true)
        }
        playAt(index + 1)
    }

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
        val manual = queue.take(index + 1) + queue.drop(index + 1).filterNot { it.id in autoplayIds }
        resetAutoplay()
        queue.setAll(manual + track)
        this.track.value?.let { extendQueue(it, index) }
    }

    fun move(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        autoplayJob?.cancel()
        val updated = queue.toMutableList()
        autoplayIds.remove(queue[from].id)
        updated.add(to, updated.removeAt(from))
        index = queueIndexAfterMove(index, from, to)
        queue.setAll(updated)
        track.value?.let { extendQueue(it, index) }
    }

    fun remove(at: Int) {
        if (at !in queue.indices || at == index) return
        autoplayJob?.cancel()
        autoplayIds.remove(queue[at].id)
        if (at > index) queueEngine.recordDismiss(queue[at].toQueueTrack())
        if (at < index) index--
        queue.removeAt(at)
        track.value?.let { extendQueue(it, index) }
    }

    fun changeRadio() {
        val pending = queue.drop(index + 1).filterNot { it.id in autoplayIds }
        val keep = queue.take(index + 1)
        resetAutoplay()
        queue.setAll(keep + pending)
        track.value?.let { extendQueue(it, index) }
    }

    private fun extendQueue(current: TrackItem, at: Int) {
        if (!autoplay || current.isLocal) return
        if ((queue.size - 1 - at) > 3 || autoplayJob?.isActive == true) return
        val seed = autoplaySeed?.takeIf { current.id in autoplayIds } ?: current
        autoplaySeed = seed
        val lib = library.state.value
        val history = historyStore.events.value
        val timeline = queue.toList()
        val mode = QueueMoodMode.valueOf(mood.name)
        val cursor = autoplayContinuation
        val mixId = autoplayAutomixId
        autoplayJob = scope.launch {
            // Keep JavaFX mutations on its application thread, and scoring off it.
            val batch = withContext(Dispatchers.Default) {
                val recent = lib.recentTracks.take(20)
                val anchors = setOf(seed.id, current.id) + recent.take(3).map { it.id }
                queueEngine.nextBatch(QueueContext(
                    seedTrack = seed.toQueueTrack(),
                    currentTrack = current.toQueueTrack(),
                    sessionHistory = recent.asReversed().map { it.toQueueTrack() },
                    currentQueue = timeline.map { it.toQueueTrack() },
                    activeMoodMode = mode,
                    continuationToken = cursor,
                    automixPlaylistId = mixId,
                    tasteProfile = YonsoundQueueAdapter.buildTasteProfile(lib, history, anchors = anchors),
                    desiredCount = 8
                ))
            }
            if (!autoplay || index != at || track.get()?.id != current.id) return@launch
            autoplayContinuation = batch.continuationToken
            autoplayAutomixId = batch.automixPlaylistId
            val existingIds = queue.mapTo(HashSet()) { it.id }
            val recommendations = batch.tracks.map { it.toTrackItem() }.filter { existingIds.add(it.id) }
            if (recommendations.isEmpty()) return@launch
            queue.addAll(recommendations)
            autoplayIds.addAll(recommendations.map { it.id })
            if (ended) playAt(index + 1)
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
        val previousPlayer = activePlayer
        activePlayer = null
        previousPlayer?.let {
            it.volumeProperty().unbind()
            it.dispose()
        }
        playing.set(false)
    }
}
