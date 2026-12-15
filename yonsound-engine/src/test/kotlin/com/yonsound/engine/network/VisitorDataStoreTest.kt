package com.yonsound.engine.network

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class VisitorDataStoreTest {

    @After
    fun tearDown() {
        VisitorDataStore.resetForTests()
    }

    @Test
    fun `50 parallel calls while network is offline produce only 1 request per backoff window`() {
        val now = AtomicLong(100_000L)
        val fetchCount = AtomicInteger(0)
        val fetchStarted = CountDownLatch(1)
        val releaseFetch = CountDownLatch(1)

        VisitorDataStore.resetForTests(
            customClock = { now.get() },
            customFetcher = {
                fetchCount.incrementAndGet()
                fetchStarted.countDown()
                releaseFetch.await()
                throw IOException("network unreachable")
            }
        )

        val pool = Executors.newFixedThreadPool(50)
        try {
            val startGate = CountDownLatch(1)
            val tasks = (1..50).map {
                pool.submit(Callable {
                    startGate.await()
                    VisitorDataStore.get()
                })
            }
            startGate.countDown()
            fetchStarted.await()
            releaseFetch.countDown()

            val results = tasks.map { it.get() }
            assertTrueAllNull(results)
            assertEquals("Only 1 single-flight request should execute", 1, fetchCount.get())

            // Additional calls inside the backoff window must NOT hit the network.
            now.addAndGet(10_000L)
            repeat(10) { assertNull(VisitorDataStore.get()) }
            assertEquals(1, fetchCount.get())

            // Advance past backoff window -> next call tries once and succeeds.
            now.addAndGet(VisitorDataStore.FAILURE_BACKOFF_MS)
            VisitorDataStore.fetcher = {
                fetchCount.incrementAndGet()
                "visitor-recovered-1"
            }
            assertEquals("visitor-recovered-1", VisitorDataStore.get())
            assertEquals("visitor-recovered-1", VisitorDataStore.get())
            assertEquals(2, fetchCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    private fun assertTrueAllNull(results: List<String?>) {
        results.forEach { assertNull(it) }
    }
}
