package com.yonsound.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.playback.YonsoundSourceBridge
import com.yonsound.engine.core.YonsoundHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveCatalogTest {
    @Test
    fun searchesForATrackAndReadsItsAudioStream() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveCatalog") == "true")
        runBlocking {
            val source = YonsoundSourceBridge.provider
            val tracks = source.searchTracks("Kevin MacLeod Monkeys Spinning Monkeys", 10)
            assertTrue("No results from the live catalog", tracks.isNotEmpty())
            val track = tracks.firstOrNull { it.artist.contains("Kevin MacLeod", ignoreCase = true) } ?: tracks.first()
            val audio = source.resolveStream(track.id, AudioQuality.MEDIUM)
            val request = Request.Builder()
                .url(audio.url)
                .header("Range", "bytes=0-31")
                .build()
            YonsoundHttp.defaultClient().newCall(request).execute().use { response ->
                assertTrue("Audio endpoint returned HTTP " + response.code, response.isSuccessful)
                assertTrue("Audio endpoint returned no content", response.body?.byteStream()?.read()?.let { it >= 0 } == true)
            }
        }
    }
}
