package com.yonsound.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngineProvider
import com.yonsound.engine.playback.YonsoundDataSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class EngineIntegrationTest {
    @Test
    fun controllerInitializesConcurrentlyAndCanBeReopened() {
        runBlocking {
            withTimeout(15_000) {
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                val original = YonsoundEngineProvider.get(context)
                try {
                    List(4) { async { original.initialize() } }.awaitAll()
                    assertTrue(original.flags.value.isInitialized)
                    original.setSkipSilence(true)
                    while (!original.flags.value.skipSilence) delay(25)
                } finally {
                    original.release()
                }

                val reopened = YonsoundEngineProvider.get(context)
                try {
                    assertNotSame(original, reopened)
                    reopened.initialize()
                    assertTrue(reopened.flags.value.isInitialized)
                    reopened.setSkipSilence(false)
                    while (reopened.flags.value.skipSilence) delay(25)
                } finally {
                    reopened.release()
                }
            }
        }
    }

    @Test
    fun searchKeepsManualCopiesAndEditsOnlyTheAddressedOccurrence() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = java.io.File.createTempFile("queue-test", ".wav", context.cacheDir)
        fixture.writeBytes(threeSecondWave())
        val tracks = List(50) { i ->
            TrackItem("local_fixture$i", "Song $i", "Artist", durationMs = 3000L, localUri = Uri.fromFile(fixture).toString())
        }
        val engine = YonsoundEngineProvider.get(context)
        try {
            runBlocking {
                withTimeout(20_000L) {
                    engine.initialize()
                    withContext(Dispatchers.Main) {
                        engine.setAutoplayEnabled(false)
                        engine.playTrack(tracks[0], tracks.take(2))
                        engine.pause()
                        engine.addTracksToQueue(listOf(tracks[2], tracks[3], tracks[2], tracks[3]))
                        val before = engine.playbackState.value.queueOccurrenceIds.map { requireNotNull(it) }
                        assertEquals(6, before.distinct().size)
                        engine.playTrack(tracks[3], tracks, PlaybackContextType.SEARCH)
                        engine.pause()
                        val after = engine.playbackState.value
                        assertEquals(listOf(3, 2, 2, 3).map { tracks[it].id }, after.queue.map { it.id })
                        val retained = listOf(before[2], before[4], before[5])
                        assertEquals(retained, after.queueOccurrenceIds.drop(1))
                        engine.moveQueueItem(before[4], before[2])
                        engine.removeFromQueue(before[2])
                        engine.removeFromQueue(before[2])
                        assertEquals(listOf(before[4], before[5]), engine.playbackState.value.queueOccurrenceIds.drop(1))
                        engine.restoreQueueItem(before[2])
                        assertEquals(listOf(before[4], before[2], before[5]), engine.playbackState.value.queueOccurrenceIds.drop(1))
                        engine.playQueueItem(before[4])
                        engine.pause()
                        assertEquals(1, engine.playbackState.value.currentIndex)
                        engine.playPlaylistQueue(tracks.take(5))
                        engine.pause()
                        assertEquals(tracks.take(5).map { it.id }, engine.playbackState.value.queue.map { it.id })
                        engine.stop()
                    }
                }
            }
        } finally {
            engine.release()
            fixture.delete()
        }
    }

    @Test
    fun signedStreamRecoveryKeepsBytePositionAndRetriesOnce() {
        val payload = byteArrayOf(10, 20, 30, 40, 50)
        val fixture = ByteArrayDataSource(payload)
        val opened = mutableListOf<DataSpec>()
        val upstream = object : DataSource by fixture {
            override fun open(dataSpec: DataSpec): Long {
                opened += dataSpec
                if (opened.size == 1) {
                    throw HttpDataSource.InvalidResponseCodeException(
                        403, "expired", null, emptyMap(), dataSpec, byteArrayOf()
                    )
                }
                return fixture.open(dataSpec)
            }
        }
        var resolves = 0
        var invalidations = 0
        val source = YonsoundDataSource(
            upstream,
            resolveStream = { id, _ ->
                ResolvedStream(id, "https://audio.example.test/" + ++resolves, "audio/wav", 128, Long.MAX_VALUE)
            },
            invalidateStream = { _, _ -> invalidations++ }
        )
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse("yonsound://track/fixture123")).setPosition(2).build())
            val buffer = ByteArray(3)
            assertEquals(3, source.read(buffer, 0, 3))
            assertArrayEquals(byteArrayOf(30, 40, 50), buffer)
            assertEquals(listOf(2L, 2L), opened.map { it.position })
            assertEquals(listOf("1", "2"), opened.map { it.uri.lastPathSegment })
            assertEquals(1, invalidations)
        } finally {
            source.close()
        }
    }

    @Test
    fun playerCanPlaySeekPauseAndSkipUsingOfflineAudio() {
        runBlocking {
            withContext(Dispatchers.Main) {
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                val wav = threeSecondWave()
                val factory = DataSource.Factory {
                    YonsoundDataSource(
                        upstream = ByteArrayDataSource(wav),
                        resolveStream = { trackId, _ ->
                            ResolvedStream(trackId, "https://fixture.example.test/test.wav", "audio/wav", 128, Long.MAX_VALUE)
                        }
                    )
                }
                val player = ExoPlayer.Builder(context)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
                    .build()
                try {
                    withTimeout(15_000) {
                        player.setMediaItems(
                            listOf(
                                MediaItem.fromUri("yonsound://track/fixture001"),
                                MediaItem.fromUri("yonsound://track/fixture002")
                            )
                        )
                        player.prepare()
                        player.play()
                        while (!player.isPlaying) {
                            player.playerError?.let { throw it }
                            delay(25)
                        }
                        player.pause()
                        player.seekTo(800)
                        while (player.playbackState != Player.STATE_READY) delay(25)
                        assertEquals(800L, player.currentPosition)
                        player.seekToNextMediaItem()
                        while (player.currentMediaItemIndex != 1) delay(25)
                        assertEquals(2, player.mediaItemCount)
                    }
                } finally {
                    player.release()
                }
            }
        }
    }

    private fun threeSecondWave(): ByteArray {
        val rate = 8_000
        val samples = rate * 3
        val dataSize = samples * 2
        return ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(rate)
            putInt(rate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataSize)
            repeat(samples) { index -> putShort((sin(2 * PI * 330 * index / rate) * 400).toInt().toShort()) }
        }.array()
    }
}
