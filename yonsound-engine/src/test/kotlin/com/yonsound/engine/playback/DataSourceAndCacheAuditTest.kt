package com.yonsound.engine.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import com.yonsound.engine.CatalogSingleFlight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

@OptIn(UnstableApi::class)
class DataSourceAndCacheAuditTest {

    @Test
    fun `ECC-1 CatalogSingleFlight decouples shared fetch from individual caller cancellation`() = runBlocking {
        val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val flight = CatalogSingleFlight<String, String>(coordinatorScope)
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val executions = AtomicInteger(0)

            val callerA = async(Dispatchers.Default) {
                flight.run("ID") {
                    executions.incrementAndGet()
                    started.complete(Unit)
                    gate.await()
                    "discover-payload"
                }
            }
            started.await()

            val callerB = async(Dispatchers.Default) {
                flight.run("ID") {
                    executions.incrementAndGet()
                    "should-not-run"
                }
            }

            // Cancelling Caller A must propagate CancellationException to Caller A WITHOUT aborting Caller B
            callerA.cancel()
            val callerAResult = runCatching { callerA.await() }
            assertTrue(callerAResult.exceptionOrNull() is CancellationException)

            gate.complete(Unit)
            assertEquals("discover-payload", callerB.await())
            assertEquals("Shared fetch must execute exactly once", 1, executions.get())
        } finally {
            coordinatorScope.cancel()
        }
    }

    @Test
    fun `CACHE-01 AdaptiveLruCacheEvictor preserves size accounting for locked spans and retries on removal`() {
        var maxBytes = 100L
        val evictor = YonsoundAudioCache.AdaptiveLruCacheEvictor { maxBytes }
        val lockedKeys = mutableSetOf("locked-key")
        val removedKeys = mutableListOf<String>()
        lateinit var cacheProxy: Cache
        cacheProxy = Proxy.newProxyInstance(
            Cache::class.java.classLoader,
            arrayOf(Cache::class.java)
        ) { _, method, args ->
            if (method.name == "removeSpan") {
                val span = args[0] as CacheSpan
                if (span.key !in lockedKeys) {
                    removedKeys += span.key
                    evictor.onSpanRemoved(cacheProxy, span)
                }
            }
            null
        } as Cache

        val spanLocked = CacheSpan("locked-key", 0L, 60L, 100L, File("locked"))
        val spanEvictable = CacheSpan("normal-key", 0L, 60L, 200L, File("normal"))
        val spanThird = CacheSpan("third-key", 0L, 30L, 300L, File("third"))

        // Add locked span (60B) + normal span (60B) = 120B > 100B limit:
        // locked-key cannot be removed yet -> evicts normal-key (60B), leaving locked-key still accurately counted at 60B!
        evictor.onSpanAdded(cacheProxy, spanLocked)
        evictor.onSpanAdded(cacheProxy, spanEvictable)
        assertEquals(listOf("normal-key"), removedKeys)
        assertEquals(60L, evictor.trackedSizeBytes())
        assertEquals(1, evictor.lockedSpanCount())

        // Add third-key (30B) -> total 90B <= 100B; now shrink limit to 50B and unlock locked-key
        evictor.onSpanAdded(cacheProxy, spanThird)
        assertEquals(90L, evictor.trackedSizeBytes())

        maxBytes = 50L
        lockedKeys.clear()
        // When another span is removed, evictor re-queues previously locked spans and retries eviction!
        evictor.onSpanRemoved(cacheProxy, spanThird)
        assertTrue("locked-key must be evicted once unlocked and retried", "locked-key" in removedKeys)
        assertEquals(0L, evictor.trackedSizeBytes())
        assertEquals(0, evictor.lockedSpanCount())
    }

    @Test
    fun `PO_TOKEN_403 signal classifies byte-0 and mid-stream HTTP 403 distinctly from HTTP 410`() {
        assertTrue(YonsoundDataSource.isPoToken403Signal(httpStatus = 403, bytesRead = 0L))
        assertTrue(YonsoundDataSource.isPoToken403Signal(httpStatus = 403, bytesRead = 1_200_000L))
        assertFalse(YonsoundDataSource.isPoToken403Signal(httpStatus = 410, bytesRead = 0L))
        assertFalse(YonsoundDataSource.isPoToken403Signal(httpStatus = 410, bytesRead = 1_200_000L))
        assertFalse(YonsoundDataSource.isPoToken403Signal(httpStatus = 404, bytesRead = 0L))
        assertFalse(YonsoundDataSource.isPoToken403Signal(httpStatus = null, bytesRead = 0L))
    }
}
