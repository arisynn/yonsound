package com.yonsound.engine.local

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.network.IdentityCallFactory
import com.yonsound.engine.playback.YonsoundSourceBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages background internal offline downloads stored under `filesDir/downloads/`.
 *
 * Supports single-track and bulk (playlist/album/folder) queued downloads with bounded concurrency,
 * Wi-Fi-only enforcement, quality selection, atomic `.part` -> final rename, and instant local lookup.
 */
internal class OfflineDownloadManager(
    private val downloadsDir: File,
    private val streamResolver: suspend (trackId: String, quality: AudioQuality) -> ResolvedStream,
    private val isWifiConnected: () -> Boolean,
    private val callFactory: Call.Factory = IdentityCallFactory(
        YonsoundHttp.defaultClient(),
        YonsoundSourceBridge.identities
    ),
    private val store: OfflineDownloadStore = OfflineDownloadStore(downloadsDir),
    maxConcurrentDownloads: Int = DEFAULT_MAX_CONCURRENT,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val invalidateStream: (AudioQuality, ResolvedStream) -> Unit = { _, _ -> }
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val semaphore = Semaphore(maxConcurrentDownloads.coerceIn(1, 4))
    private val activeJobs = ConcurrentHashMap<String, Job>()

    val state: StateFlow<OfflineDownloadState> = store.state

    fun downloadTrack(track: TrackItem) {
        if (track.id.isBlank()) return
        // Skip tracks that already point to a local device file or already exist offline on disk.
        if (track.isLocal) return
        if (store.findCompleted(track.id) != null) return
        if (activeJobs[track.id]?.isActive == true) return

        val currentState = store.state.value
        val quality = currentState.downloadQuality
        if (currentState.wifiOnly && !isWifiConnected()) {
            store.upsertEntry(
                OfflineDownloadEntry(
                    track = track.copy(localUri = null),
                    status = OfflineDownloadStatus.FAILED,
                    progress = 0f,
                    quality = quality,
                    errorMessage = WIFI_REQUIRED_MESSAGE
                )
            )
            return
        }

        val cleanTrack = track.copy(localUri = null)
        val jobToStart = synchronized(activeJobs) {
            if (store.findCompleted(cleanTrack.id) != null) return
            if (activeJobs[cleanTrack.id]?.isActive == true) return
            store.upsertEntry(
                OfflineDownloadEntry(
                    track = cleanTrack,
                    status = OfflineDownloadStatus.QUEUED,
                    progress = 0f,
                    quality = quality,
                    errorMessage = null
                )
            )
            lateinit var jobRef: Job
            jobRef = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    semaphore.withPermit {
                        executeDownload(cleanTrack)
                    }
                } finally {
                    activeJobs.remove(cleanTrack.id, jobRef)
                }
            }
            activeJobs[cleanTrack.id] = jobRef
            jobRef
        }
        jobToStart.start()
    }

    fun downloadTracks(tracks: List<TrackItem>) {
        tracks.distinctBy { it.id }.forEach { track ->
            downloadTrack(track)
        }
    }

    fun cancelDownload(trackId: String) {
        activeJobs.remove(trackId)?.cancel()
        val existing = store.state.value.entries.firstOrNull { it.track.id == trackId }
        if (existing != null && existing.status != OfflineDownloadStatus.COMPLETED) {
            store.removeEntry(trackId, deleteFile = true)
        }
    }

    fun deleteDownload(trackId: String) {
        activeJobs.remove(trackId)?.cancel()
        store.removeEntry(trackId, deleteFile = true)
    }

    fun deleteAllDownloads() {
        val jobs = activeJobs.values.toList()
        activeJobs.clear()
        jobs.forEach { it.cancel() }
        store.clearAll()
    }

    fun setWifiOnly(enabled: Boolean) {
        store.setWifiOnly(enabled)
    }

    fun setDownloadQuality(quality: AudioQuality) {
        store.setDownloadQuality(quality)
    }

    fun findDownloadedFile(trackId: String): OfflineDownloadEntry? =
        store.findCompleted(trackId)

    fun findDownloadedUri(trackId: String): String? =
        store.findCompleted(trackId)?.filePath?.takeIf { it.isNotBlank() }?.let { path ->
            File(path).toURI().toString()
        }

    fun release() {
        activeJobs.clear()
        scope.cancel()
    }

    private suspend fun executeDownload(track: TrackItem) {
        currentCoroutineContext().ensureActive()
        val snapshot = store.state.value
        val quality = snapshot.downloadQuality

        if (snapshot.wifiOnly && !isWifiConnected()) {
            store.upsertEntry(
                OfflineDownloadEntry(
                    track = track,
                    status = OfflineDownloadStatus.FAILED,
                    progress = 0f,
                    quality = quality,
                    errorMessage = WIFI_REQUIRED_MESSAGE
                )
            )
            return
        }

        store.upsertEntry(
            OfflineDownloadEntry(
                track = track,
                status = OfflineDownloadStatus.DOWNLOADING,
                progress = 0f,
                quality = quality,
                errorMessage = null
            )
        )

        var partFile: File? = null
        var targetFile: File? = null
        try {
            var attempt = 0
            var stream: ResolvedStream
            var resolvedMime = "audio/mp4"
            var totalRead: Long
            var finalTarget: File

            while (true) {
                stream = streamResolver(track.id, quality)
                currentCoroutineContext().ensureActive()

                val resolvedUrl = stream.url.trim()
                if (stream.sabrDescriptor != null || resolvedUrl.isEmpty()) {
                    invalidateStream(quality, stream)
                    if (attempt < 2) {
                        attempt++
                        continue
                    }
                    throw IOException("Stream SABR-only tidak didukung untuk unduhan offline langsung")
                }
                if (resolvedUrl.startsWith("file://") || resolvedUrl.startsWith("content://")) {
                    throw IOException("Sumber audio bukan stream jaringan")
                }

                downloadsDir.mkdirs()
                finalTarget = store.targetFileFor(track.id, stream.mimeType)
                targetFile = finalTarget
                val tmpPart = store.partFileFor(finalTarget)
                partFile = tmpPart
                if (tmpPart.exists()) tmpPart.delete()

                val requestBuilder = Request.Builder().url(resolvedUrl)
                for ((headerName, headerValue) in stream.requestHeaders) {
                    requestBuilder.header(headerName, headerValue)
                }
                stream.identityId?.let { id ->
                    requestBuilder.header(IdentityCallFactory.IDENTITY_HEADER, id)
                }

                val call = callFactory.newCall(requestBuilder.build())
                val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                    if (cause != null) call.cancel()
                }
                totalRead = 0L
                var retryExpired = false
                try {
                    call.execute().use { response ->
                        if ((response.code == 403 || response.code == 410) && attempt == 0) {
                            invalidateStream(quality, stream)
                            retryExpired = true
                            return@use
                        }
                        if (!response.isSuccessful) {
                            throw IOException("HTTP ${response.code} saat mengunduh audio")
                        }
                        val body = response.body ?: throw IOException("Respons audio kosong")
                        resolvedMime = stream.mimeType.ifBlank {
                            body.contentType()?.toString().orEmpty()
                        }.ifBlank { "audio/mp4" }
                        val contentLength = body.contentLength()
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        var lastProgressTimeMs = 0L

                        body.byteStream().use { input ->
                            FileOutputStream(tmpPart).use { output ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    if (read == 0) continue
                                    output.write(buffer, 0, read)
                                    totalRead += read
                                    if (contentLength > 0L) {
                                        val now = System.currentTimeMillis()
                                        if (now - lastProgressTimeMs >= PROGRESS_THROTTLE_MS) {
                                            lastProgressTimeMs = now
                                            val fraction = (totalRead.toFloat() / contentLength.toFloat())
                                                .coerceIn(0f, 0.99f)
                                            store.updateProgress(track.id, fraction)
                                        }
                                    }
                                }
                                output.fd.sync()
                            }
                        }
                        if (totalRead <= 0L || !tmpPart.isFile || tmpPart.length() <= 0L) {
                            throw IOException("Berkas unduhan kosong")
                        }
                    }
                } finally {
                    cancelHandle?.dispose()
                }
                if (retryExpired) {
                    runCatching { tmpPart.delete() }
                    attempt++
                    continue
                }
                break
            }

            val completedTmp = partFile ?: throw IOException("Berkas sementara hilang")
            currentCoroutineContext().ensureActive()
            if (finalTarget.exists()) finalTarget.delete()
            if (!completedTmp.renameTo(finalTarget)) {
                completedTmp.copyTo(finalTarget, overwrite = true)
                completedTmp.delete()
            }
            partFile = null

            currentCoroutineContext().ensureActive()
            val finalSize = finalTarget.length()
            val formatLabel = OfflineDownloadStore.formatLabelForMimeType(resolvedMime)
                ?: track.audioFormat
            val finalBitrate = stream.bitrateKbps.takeIf { it > 0 } ?: track.bitrateKbps
            store.upsertEntry(
                OfflineDownloadEntry(
                    track = track.copy(
                        audioFormat = formatLabel,
                        bitrateKbps = finalBitrate
                    ),
                    status = OfflineDownloadStatus.COMPLETED,
                    progress = 1f,
                    filePath = finalTarget.absolutePath,
                    sizeBytes = finalSize,
                    mimeType = resolvedMime,
                    bitrateKbps = finalBitrate,
                    quality = quality,
                    downloadedAtEpochMs = System.currentTimeMillis(),
                    errorMessage = null
                )
            )
        } catch (cancelled: CancellationException) {
            runCatching { partFile?.delete() }
            if (partFile == null) {
                runCatching { targetFile?.delete() }
            }
            throw cancelled
        } catch (error: Exception) {
            runCatching { partFile?.delete() }
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, error)
            val msg = error.message?.trim()?.takeIf { it.isNotEmpty() } ?: "Unduhan gagal"
            store.upsertEntry(
                OfflineDownloadEntry(
                    track = track,
                    status = OfflineDownloadStatus.FAILED,
                    progress = 0f,
                    quality = quality,
                    errorMessage = msg
                )
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT = 2
        const val WIFI_REQUIRED_MESSAGE = "Menunggu Wi-Fi"
        private const val COPY_BUFFER_BYTES = 16 * 1024
        private const val PROGRESS_THROTTLE_MS = 120L

        fun isWifiNetworkConnected(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
    }
}
