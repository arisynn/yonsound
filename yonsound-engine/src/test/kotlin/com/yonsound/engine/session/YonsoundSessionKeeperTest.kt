package com.yonsound.engine.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YonsoundSessionKeeperTest {

    private class FakeStorage(var session: YonsoundSession?) : SessionStorage {
        var persists = 0
        var remembers = 0
        override fun load(): YonsoundSession? = session
        override fun remember(session: YonsoundSession) {
            remembers++
            this.session = session
        }
        override fun persist(session: YonsoundSession) {
            persists++
            this.session = session
        }
    }

    private class FakeProbe(var answers: MutableList<Boolean?>) : AccountProbe {
        var calls = 0
        override fun check(session: YonsoundSession): Boolean? {
            calls++
            return if (answers.size > 1) answers.removeAt(0) else answers.first()
        }
    }

    private class Clock(var now: Long = 1_000_000L)

    private fun session(cookie: String = "SAPISID=abc; __Secure-1PSIDTS=old") = YonsoundSession(
        cookieHeader = cookie,
        sapisid = "abc"
    )

    private fun keeper(
        storage: FakeStorage,
        probe: FakeProbe,
        clock: Clock,
        onExpired: () -> Unit = {}
    ) = YonsoundSessionKeeper(
        storage = storage,
        probe = probe,
        onExpired = onExpired,
        clockMs = { clock.now },
        persistIntervalMs = 10_000L,
        probeIntervalMs = 15_000L
    )

    @Test
    fun `absorb rotates stored cookie and first change persists immediately`() {
        val storage = FakeStorage(session())
        val clock = Clock()
        val k = keeper(storage, FakeProbe(mutableListOf(true)), clock)

        k.absorbSetCookie(listOf("__Secure-1PSIDTS=new; Domain=.youtube.com"))

        assertEquals("SAPISID=abc; __Secure-1PSIDTS=new", storage.session!!.cookieHeader)
        assertEquals(1, storage.persists)
        assertEquals(0, storage.remembers)
    }

    @Test
    fun `changes inside the persist interval stay in memory until flush`() {
        val storage = FakeStorage(session())
        val clock = Clock()
        val k = keeper(storage, FakeProbe(mutableListOf(true)), clock)

        k.absorbSetCookie(listOf("__Secure-1PSIDTS=a"))
        clock.now += 1_000L
        k.absorbSetCookie(listOf("__Secure-1PSIDTS=b"))

        assertEquals(1, storage.persists)
        assertEquals(1, storage.remembers)
        assertEquals("SAPISID=abc; __Secure-1PSIDTS=b", storage.session!!.cookieHeader)

        k.flush()
        assertEquals(2, storage.persists)
        k.flush()
        assertEquals("flush without changes does nothing", 2, storage.persists)
    }

    @Test
    fun `sapisid follows the cookie header when SAPISID rotates`() {
        val storage = FakeStorage(session("SAPISID=old; __Secure-1PSIDTS=x"))
        val k = keeper(storage, FakeProbe(mutableListOf(true)), Clock())

        k.absorbSetCookie(listOf("SAPISID=new; Domain=.youtube.com"))

        assertEquals("new", storage.session!!.sapisid)
    }

    @Test
    fun `absorb without a stored session or without change does nothing`() {
        val empty = FakeStorage(null)
        keeper(empty, FakeProbe(mutableListOf(true)), Clock()).absorbSetCookie(listOf("SID=1"))
        assertEquals(0, empty.persists + empty.remembers)

        val storage = FakeStorage(session())
        keeper(storage, FakeProbe(mutableListOf(true)), Clock()).absorbSetCookie(listOf("__Secure-1PSIDTS=old"))
        assertEquals(0, storage.persists + storage.remembers)
    }

    @Test
    fun `rejected session is marked expired once`() {
        val storage = FakeStorage(session())
        val probe = FakeProbe(mutableListOf(false))
        var expiredCalls = 0
        val clock = Clock()
        val k = keeper(storage, probe, clock) { expiredCalls++ }

        k.onAccountRejected()
        assertTrue(k.isExpired)
        assertEquals(1, expiredCalls)

        clock.now += 60_000L
        k.onAccountRejected()
        assertEquals("no second probe while already expired", 1, probe.calls)
        assertEquals(1, expiredCalls)
    }

    @Test
    fun `accepted or inconclusive probe keeps session alive`() {
        val storage = FakeStorage(session())
        val probe = FakeProbe(mutableListOf(true, null))
        val clock = Clock()
        val k = keeper(storage, probe, clock)

        k.onAccountRejected()
        clock.now += 20_000L
        k.onAccountRejected()

        assertFalse(k.isExpired)
        assertEquals(2, probe.calls)
    }

    @Test
    fun `probe is rate limited`() {
        val storage = FakeStorage(session())
        val probe = FakeProbe(mutableListOf(true))
        val clock = Clock()
        val k = keeper(storage, probe, clock)

        k.onAccountRejected()
        clock.now += 5_000L
        k.onAccountRejected()
        assertEquals(1, probe.calls)
    }

    @Test
    fun `reset after re-login clears expired state and allows a new probe`() {
        val storage = FakeStorage(session())
        val probe = FakeProbe(mutableListOf(false))
        val clock = Clock()
        val k = keeper(storage, probe, clock)

        k.onAccountRejected()
        assertTrue(k.isExpired)

        k.onSessionReset()
        assertFalse(k.isExpired)
        k.onAccountRejected()
        assertEquals(2, probe.calls)
    }

    @Test
    fun `rejection without stored session never probes`() {
        val probe = FakeProbe(mutableListOf(false))
        keeper(FakeStorage(null), probe, Clock()).onAccountRejected()
        assertEquals(0, probe.calls)
    }

    @Test
    fun `keepAlive probes a stale session and stamps the check time`() {
        val storage = FakeStorage(session())
        val probe = FakeProbe(mutableListOf(true))
        val clock = Clock()
        val k = YonsoundSessionKeeper(storage, probe, clockMs = { clock.now }, keepAliveIntervalMs = 100_000L)

        k.keepAlive()

        assertEquals(1, probe.calls)
        assertEquals(clock.now, storage.session!!.lastCheckedAtEpochMs)
        assertFalse(k.isExpired)
    }

    @Test
    fun `keepAlive skips a recently confirmed session`() {
        val clock = Clock()
        val storage = FakeStorage(session().copy(lastCheckedAtEpochMs = clock.now - 1_000L))
        val probe = FakeProbe(mutableListOf(false))
        val k = YonsoundSessionKeeper(storage, probe, clockMs = { clock.now }, keepAliveIntervalMs = 100_000L)

        k.keepAlive()

        assertEquals(0, probe.calls)
        assertFalse(k.isExpired)
    }

    @Test
    fun `keepAlive marks a rejected session expired and does not stamp it`() {
        val storage = FakeStorage(session())
        var expired = 0
        val k = YonsoundSessionKeeper(storage, FakeProbe(mutableListOf(false)), onExpired = { expired++ })

        k.keepAlive()

        assertTrue(k.isExpired)
        assertEquals(1, expired)
        assertEquals(null, storage.session!!.lastCheckedAtEpochMs)
    }

    @Test
    fun `keepAlive with inconclusive probe leaves the session unstamped`() {
        val storage = FakeStorage(session())
        val k = YonsoundSessionKeeper(storage, FakeProbe(mutableListOf(null)))

        k.keepAlive()

        assertFalse(k.isExpired)
        assertEquals(null, storage.session!!.lastCheckedAtEpochMs)
    }

    @Test
    fun `keepAlive stamp keeps cookies absorbed while the probe was running`() {
        val storage = FakeStorage(session())
        lateinit var k: YonsoundSessionKeeper
        val probe = AccountProbe {
            k.absorbSetCookie(listOf("__Secure-1PSIDTS=fresh"))
            true
        }
        k = YonsoundSessionKeeper(storage, probe)

        k.keepAlive()

        assertTrue(storage.session!!.cookieHeader.contains("__Secure-1PSIDTS=fresh"))
        assertTrue(storage.session!!.lastCheckedAtEpochMs != null)
    }

    @Test
    fun `keepAlive does nothing without a stored session or when expired`() {
        val probe = FakeProbe(mutableListOf(true))
        YonsoundSessionKeeper(FakeStorage(null), probe).keepAlive()
        assertEquals(0, probe.calls)
    }

    @Test
    fun `web refresh without changed session cookies checks the account once`() {
        val storage = FakeStorage(session())
        val probe = FakeProbe(mutableListOf(null, false))
        val clock = Clock()
        val k = keeper(storage, probe, clock)
        val ticket = checkNotNull(k.beginWebRefresh())

        k.completeWebRefresh(ticket, "SAPISID=abc; __Secure-1PSIDTS=old; PREF=changed")
        k.completeWebRefresh(ticket, null)
        assertFalse(k.isExpired)
        assertEquals(1, probe.calls)

        clock.now += 16_000L
        k.completeWebRefresh(ticket, null)
        assertTrue(k.isExpired)
        assertEquals(2, probe.calls)
    }

    @Test
    fun `web refresh adopts rotated cookies and discards a result from before sign in`() {
        val storage = FakeStorage(session())
        val probe = FakeProbe(mutableListOf(false))
        val k = keeper(storage, probe, Clock())
        val ticket = checkNotNull(k.beginWebRefresh())
        k.completeWebRefresh(ticket, "SAPISID=abc; __Secure-1PSIDTS=new")
        assertEquals("SAPISID=abc; __Secure-1PSIDTS=new", storage.session?.cookieHeader)
        assertEquals(0, probe.calls)

        val newSession = session("SAPISID=another").copy(sapisid = "another")
        k.onSessionReset { storage.persist(newSession) }
        k.completeWebRefresh(ticket, "SAPISID=abc; __Secure-1PSIDTS=stale")
        k.absorbSetCookie(listOf("SAPISID=old-response"), requestSession = session())
        assertEquals(newSession, storage.session)
        assertEquals(0, probe.calls)
    }

    @Test
    fun `rejection from an outstanding probe does not expire the replacement session`() {
        val storage = FakeStorage(session())
        val newSession = session("SAPISID=new").copy(sapisid = "new")
        lateinit var k: YonsoundSessionKeeper
        k = YonsoundSessionKeeper(storage, AccountProbe {
            k.onSessionReset { storage.persist(newSession) }
            false
        })

        k.keepAlive()

        assertFalse(k.isExpired)
        assertEquals(newSession, storage.session)
    }
}
