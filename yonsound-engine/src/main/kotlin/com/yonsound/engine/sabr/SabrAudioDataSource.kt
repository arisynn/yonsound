/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.yonsound.engine.sabr

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.yonsound.engine.api.NoOpPoTokenProvider
import com.yonsound.engine.api.PoTokenProvider
import com.yonsound.engine.api.SabrStreamDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import kotlin.math.min

/**
 * Media3 [BaseDataSource] that streams audio-only SABR UMP payloads sequentially to ExoPlayer.
 *
 * Designed to sit behind `SimpleCache` (`cacheKey = "$trackId:${quality.name}"`).
 * Fetches the initial SABR chunk inside [open] so `sps == 3` ([SabrProtectionException])
 * and protocol failures surface immediately at byte 0 for clean upstream fallback.
 */
@OptIn(UnstableApi::class)
internal class SabrAudioDataSource(
    private val descriptor: SabrStreamDescriptor,
    private val okHttpClient: OkHttpClient,
    private val poTokenProvider: () -> PoTokenProvider = { NoOpPoTokenProvider },
    private val visitorDataProvider: () -> String? = { null },
    private val onProtectionStatus: (Int) -> Unit = {},
    private val onSabrError: (Throwable) -> Unit = {}
) : BaseDataSource(/* isNetwork = */ true) {

    private var session: SabrAudioSession? = null
    private var currentUri: Uri? = null
    private var opened: Boolean = false
    private var cachedPoTokenBytes: ByteArray? = null

    private var pendingBuffer: ByteArray = EMPTY_BYTES
    private var pendingOffset: Int = 0
    private var bytesRemainingToDeliver: Long = C.LENGTH_UNSET.toLong()

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        currentUri = dataSpec.uri
        pendingBuffer = EMPTY_BYTES
        pendingOffset = 0
        bytesRemainingToDeliver = dataSpec.length

        val visitorData = visitorDataProvider()
        cachedPoTokenBytes = resolvePoTokenBytes(visitorData)

        val newSession = try {
            SabrAudioSession(
                descriptor = descriptor,
                okHttpClient = okHttpClient,
                visitorData = visitorData,
                onProtectionStatus = onProtectionStatus
            )
        } catch (t: Throwable) {
            onSabrError(t)
            throw asIOException(t)
        }
        session = newSession

        if (dataSpec.position > 0L) {
            newSession.seekToByteOffset(dataSpec.position)
        }

        // Prime the first chunk during open() so sps == 3 or SABR errors trigger immediate fallback.
        try {
            val firstChunk = newSession.fetchNextChunk(poTokenBytes = cachedPoTokenBytes)
            if (firstChunk.audioBytes.isNotEmpty()) {
                pendingBuffer = firstChunk.audioBytes
                pendingOffset = 0
            }
        } catch (t: Throwable) {
            if (t is SabrProtectionException && cachedPoTokenBytes != null) {
                runCatching { poTokenProvider().invalidate() }
            }
            runCatching { newSession.close() }
            session = null
            onSabrError(t)
            throw asIOException(t)
        }

        opened = true
        transferStarted(dataSpec)
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            C.LENGTH_UNSET.toLong()
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemainingToDeliver == 0L) return C.RESULT_END_OF_INPUT

        val activeSession = session ?: return C.RESULT_END_OF_INPUT

        while (pendingOffset >= pendingBuffer.size) {
            if (activeSession.isComplete) {
                return C.RESULT_END_OF_INPUT
            }
            val nextChunk = try {
                activeSession.fetchNextChunk(poTokenBytes = cachedPoTokenBytes)
            } catch (t: Throwable) {
                if (t is SabrProtectionException && cachedPoTokenBytes != null) {
                    runCatching { poTokenProvider().invalidate() }
                }
                onSabrError(t)
                throw asIOException(t)
            }
            if (nextChunk.audioBytes.isNotEmpty()) {
                pendingBuffer = nextChunk.audioBytes
                pendingOffset = 0
                break
            }
            if (nextChunk.isComplete) {
                return C.RESULT_END_OF_INPUT
            }
        }

        val available = pendingBuffer.size - pendingOffset
        val maxToRead = if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
            min(length.toLong(), bytesRemainingToDeliver).toInt()
        } else {
            length
        }
        val toCopy = min(available, maxToRead)
        if (toCopy <= 0) return C.RESULT_END_OF_INPUT

        System.arraycopy(pendingBuffer, pendingOffset, buffer, offset, toCopy)
        pendingOffset += toCopy
        if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
            bytesRemainingToDeliver -= toCopy.toLong()
        }
        bytesTransferred(toCopy)
        return toCopy
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        try {
            session?.close()
        } finally {
            session = null
            pendingBuffer = EMPTY_BYTES
            pendingOffset = 0
            bytesRemainingToDeliver = C.LENGTH_UNSET.toLong()
            cachedPoTokenBytes = null
            currentUri = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private fun resolvePoTokenBytes(visitorData: String?): ByteArray? {
        val provider = poTokenProvider()
        if (provider === NoOpPoTokenProvider) return null
        val tokenResult = runCatching {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(PO_TOKEN_TIMEOUT_MS) {
                    provider.getToken(descriptor.trackId, visitorData)
                }
            }
        }.getOrNull() ?: return null

        val rawToken = tokenResult.gvsPoToken?.takeIf { it.isNotBlank() }
            ?: tokenResult.playerPoToken?.takeIf { it.isNotBlank() }
            ?: return null

        return runCatching { SabrAudioSession.decodeBase64Flexible(rawToken) }
            .getOrElse { rawToken.toByteArray(Charsets.UTF_8) }
    }

    private fun asIOException(t: Throwable): IOException =
        t as? IOException ?: IOException("SABR audio stream error: ${t.message}", t)

    companion object {
        private val EMPTY_BYTES = ByteArray(0)
        private const val PO_TOKEN_TIMEOUT_MS = 4_000L
    }
}
