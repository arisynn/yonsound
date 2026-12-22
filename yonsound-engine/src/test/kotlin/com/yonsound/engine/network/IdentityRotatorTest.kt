package com.yonsound.engine.network

import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.IdentityMode
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.ProxyEndpoint
import com.yonsound.engine.api.ProxyType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.Random

class IdentityRotatorTest {

    private val base = OkHttpClient()
    private var now = 1_000_000L
    private var visitorCounter = 0
    private var idRotations = 0

    private fun proxy(n: Int) = ProxyEndpoint("proxy$n.example.test", 8000 + n)

    private fun rotator(
        config: IdentityConfig = IdentityConfig(),
        rotateDirectId: () -> Boolean = { true },
        fetcher: (OkHttpClient) -> String? = { "visitor-${++visitorCounter}" },
        rotationEnabled: Boolean = true
    ) = IdentityRotator(
        baseClient = base,
        clockMs = { now },
        random = Random(42),
        visitorFetcher = fetcher,
        directIdRotator = {
            idRotations++
            rotateDirectId()
        },
        rotationEnabled = rotationEnabled
    ).also { it.configure(config) }

    /** Satu kali kena verifikasi pada jalur yang sedang aktif. */
    private fun hit(r: IdentityRotator): Boolean = r.escalate(r.currentRoute())

    @Test
    fun `default route is stable id and real ip`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        val route = r.currentRoute()
        assertEquals(IdentityStage.DEFAULT, route.stage)
        assertNull(route.identity)
        assertEquals(0, idRotations)
        assertEquals(0, visitorCounter)
    }

    @Test
    fun `rotation is enabled by default on verification and can be disabled via flag`() {
        val defaultRotator = IdentityRotator(
            baseClient = base,
            clockMs = { now },
            random = Random(42),
            visitorFetcher = { "visitor-${++visitorCounter}" },
            directIdRotator = {
                idRotations++
                true
            }
        ).also { it.configure(IdentityConfig(proxies = listOf(proxy(1)))) }

        assertTrue(defaultRotator.isRotationEnabled())
        assertTrue(hit(defaultRotator))
        assertEquals(IdentityStage.NEW_ID, defaultRotator.currentRoute().stage)
        assertEquals(1, idRotations)

        // When explicitly disabled via kill-switch flag, further escalation stops.
        defaultRotator.setRotationEnabled(false)
        assertFalse(defaultRotator.isRotationEnabled())
        assertFalse(hit(defaultRotator))
        assertEquals(IdentityStage.NEW_ID, defaultRotator.currentRoute().stage)
        assertNull(defaultRotator.currentRoute().identity)
        assertEquals(0, visitorCounter)
    }

    @Test
    fun `first verification only replaces the visitor id`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        assertTrue(hit(r))
        val route = r.currentRoute()
        assertEquals(IdentityStage.NEW_ID, route.stage)
        assertNull(route.identity)
        assertEquals(1, idRotations)
        assertEquals(0, visitorCounter)
    }

    @Test
    fun `second verification falls back to a proxy`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        assertTrue(hit(r))
        assertTrue(hit(r))
        val route = r.currentRoute()
        assertEquals(IdentityStage.PROXY, route.stage)
        assertEquals(proxy(1), route.identity!!.proxy)
        assertEquals("visitor-1", route.identity!!.visitorData)
        assertEquals(1, idRotations)
    }

    @Test
    fun `without proxies only the id changes and retry stops after that`() {
        val r = rotator(IdentityConfig())
        assertTrue(hit(r))
        assertFalse(hit(r))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
        assertEquals(1, idRotations)
    }

    @Test
    fun `failed id rotation jumps straight to the proxy`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))), rotateDirectId = { false })
        assertTrue(hit(r))
        assertEquals(IdentityStage.PROXY, r.currentRoute().stage)
    }

    @Test
    fun `failed id rotation without proxies changes nothing`() {
        val r = rotator(IdentityConfig(), rotateDirectId = { false })
        assertFalse(hit(r))
        assertEquals(IdentityStage.DEFAULT, r.currentRoute().stage)
    }

    @Test
    fun `id rotation that throws is treated as failed`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))), rotateDirectId = { throw IOException("down") })
        assertTrue(hit(r))
        assertEquals(IdentityStage.PROXY, r.currentRoute().stage)
    }

    @Test
    fun `stale failure does not escalate twice`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        val first = r.currentRoute()
        assertTrue(r.escalate(first))
        // Resolve lain yang berangkat dari jalur lama dan baru gagal: cukup coba ulang di jalur baru.
        assertTrue(r.escalate(first))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
        assertEquals(1, idRotations)
    }

    @Test
    fun `stable mode never changes anything`() {
        val r = rotator(IdentityConfig(mode = IdentityMode.STABLE, proxies = listOf(proxy(1))))
        assertFalse(hit(r))
        assertEquals(IdentityStage.DEFAULT, r.currentRoute().stage)
        assertEquals(0, idRotations)
        assertEquals(0, visitorCounter)
    }

    @Test
    fun `visitor id is requested through the fallback proxy`() {
        val seenProxies = mutableListOf<Proxy?>()
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))), fetcher = { client ->
            seenProxies += client.proxy
            "v"
        })
        hit(r)
        hit(r)
        assertEquals(1, seenProxies.size)
        val expected = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy1.example.test", 8001))
        assertEquals(expected, seenProxies.single())
    }

    @Test
    fun `proxy that fails while active is replaced by another one`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1), proxy(2), proxy(3))))
        hit(r)
        hit(r)
        val used = mutableListOf(r.currentRoute().identity!!.proxy)
        repeat(2) {
            assertTrue(hit(r))
            used += r.currentRoute().identity!!.proxy
        }
        assertEquals(3, used.toSet().size)
    }

    @Test
    fun `all proxies failing returns to the real ip`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        hit(r)
        hit(r)
        assertEquals(IdentityStage.PROXY, r.currentRoute().stage)
        assertFalse(hit(r))
        val route = r.currentRoute()
        assertEquals(IdentityStage.NEW_ID, route.stage)
        assertNull(route.identity)
    }

    @Test
    fun `proxy visitor fetch failure skips and rests that proxy`() {
        val bad = proxy(1)
        val good = proxy(2)
        val r = rotator(IdentityConfig(proxies = listOf(bad, good)), fetcher = { client ->
            if (client.proxy?.address().toString().contains("proxy1")) throw IOException("proxy down")
            "v"
        })
        hit(r)
        hit(r)
        assertEquals(good, r.currentRoute().identity!!.proxy)
    }

    @Test
    fun `gives up after repeated proxy fetch failures`() {
        val r = rotator(
            IdentityConfig(proxies = listOf(proxy(1), proxy(2), proxy(3), proxy(4))),
            fetcher = { throw IOException("down") }
        )
        assertTrue(hit(r))
        assertFalse(hit(r))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
    }

    @Test
    fun `reported proxy is not used during cooldown`() {
        val a = proxy(1)
        val b = proxy(2)
        val r = rotator(IdentityConfig(proxies = listOf(a, b)))
        r.reportProxyFailure(a)
        hit(r)
        hit(r)
        assertEquals(b, r.currentRoute().identity!!.proxy)
    }

    @Test
    fun `cooldown ends after the rest period`() {
        val a = proxy(1)
        val r = rotator(IdentityConfig(proxies = listOf(a)))
        r.reportProxyFailure(a)
        hit(r)
        assertFalse(hit(r))
        now += IdentityRotator.PROXY_COOLDOWN_MS + 1
        assertTrue(hit(r))
        assertEquals(a, r.currentRoute().identity!!.proxy)
    }

    @Test
    fun `proxy is held for the configured time then real ip returns`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1)), proxyHoldMinutes = 30))
        hit(r)
        hit(r)
        now += 30L * 60_000L - 1
        assertEquals(IdentityStage.PROXY, r.currentRoute().stage)
        now += 2
        val route = r.currentRoute()
        assertEquals(IdentityStage.NEW_ID, route.stage)
        assertNull(route.identity)
    }

    @Test
    fun `verification after returning to real ip goes to proxy without a second id change`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1)), proxyHoldMinutes = 30))
        hit(r)
        hit(r)
        now += 31L * 60_000L
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
        assertTrue(hit(r))
        assertEquals(IdentityStage.PROXY, r.currentRoute().stage)
        assertEquals(1, idRotations)
    }

    @Test
    fun `long quiet period starts over from replacing the id`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        hit(r)
        assertEquals(1, idRotations)
        now += IdentityRotator.STAGE_RESET_MS + 1
        assertTrue(hit(r))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
        assertEquals(2, idRotations)
    }

    @Test
    fun `reconfigure dropping the active proxy returns to real ip`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        hit(r)
        hit(r)
        r.configure(IdentityConfig(proxies = listOf(proxy(2))))
        val route = r.currentRoute()
        assertEquals(IdentityStage.NEW_ID, route.stage)
        assertNull(route.identity)
    }

    @Test
    fun `switching to stable mode leaves the proxy`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        hit(r)
        hit(r)
        r.configure(IdentityConfig(mode = IdentityMode.STABLE, proxies = listOf(proxy(1))))
        assertNull(r.currentRoute().identity)
    }

    @Test
    fun `reconfigure keeping the active proxy keeps the route`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        hit(r)
        hit(r)
        val before = r.currentRoute()
        r.configure(IdentityConfig(proxies = listOf(proxy(1), proxy(2))))
        assertSame(before, r.currentRoute())
    }

    @Test
    fun `editing a proxy password retires the old route and clears its cooldown for the new credentials`() {
        val old = proxy(1).copy(username = "user", password = "old")
        val updated = old.copy(password = "updated")
        val r = rotator(IdentityConfig(proxies = listOf(old)))
        hit(r)
        hit(r)
        val previousIdentity = r.currentRoute().identity!!
        r.reportProxyFailure(old)

        r.configure(IdentityConfig(proxies = listOf(updated)))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
        assertTrue(hit(r))
        assertEquals(updated, r.currentRoute().identity?.proxy)
        assertNotEquals(r.clientForId(previousIdentity.id), r.clientFor(updated))
    }

    @Test
    fun `client lookup by id uses the proxy of that identity and survives route changes`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        hit(r)
        hit(r)
        val identity = r.currentRoute().identity!!
        assertEquals(identity.proxy.port, (r.clientForId(identity.id)!!.proxy!!.address() as InetSocketAddress).port)
        assertNull(r.clientForId("nope"))
        r.configure(IdentityConfig(proxies = listOf(proxy(2))))
        assertNotNull(r.clientForId(identity.id))
    }

    @Test
    fun `direct client is the base client`() {
        val r = rotator()
        assertSame(base, r.clientFor(null))
    }

    @Test
    fun `scope exposes the identity client only inside the block`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))))
        hit(r)
        hit(r)
        val identity = r.currentRoute().identity!!
        assertNull(r.scopedClient())
        r.withScope(identity) {
            assertNotNull(r.scopedClient()!!.proxy)
        }
        assertNull(r.scopedClient())
        r.withScope(null) { assertNull(r.scopedClient()) }
    }

    @Test
    fun `proxy visitor fetch returning null still yields an identity`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1))), fetcher = { null })
        hit(r)
        hit(r)
        val identity = r.currentRoute().identity!!
        assertNull(identity.visitorData)
        assertEquals(proxy(1), identity.proxy)
    }

    @Test
    fun `listener reports each route change`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1)), proxyHoldMinutes = 30))
        val seen = mutableListOf<IdentityStage>()
        r.onRouteChanged = { stage, _ -> seen += stage }
        hit(r)
        hit(r)
        now += 31L * 60_000L
        r.currentRoute()
        assertEquals(listOf(IdentityStage.NEW_ID, IdentityStage.PROXY, IdentityStage.NEW_ID), seen)
    }

    @Test
    fun `listener failure does not break escalation`() {
        val r = rotator(IdentityConfig())
        r.onRouteChanged = { _, _ -> throw IllegalStateException("ui crashed") }
        assertTrue(hit(r))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
    }

    @Test
    fun `identity ids are distinct across proxy changes`() {
        val r = rotator(IdentityConfig(proxies = listOf(proxy(1), proxy(2))))
        hit(r)
        hit(r)
        val first = r.currentRoute().identity!!
        hit(r)
        val second = r.currentRoute().identity!!
        assertNotEquals(first.id, second.id)
        assertNotEquals(first.visitorData, second.visitorData)
    }

    @Test
    fun `proxy endpoint validates input and hides password`() {
        assertThrows(IllegalArgumentException::class.java) { ProxyEndpoint("", 80) }
        assertThrows(IllegalArgumentException::class.java) { ProxyEndpoint("h", 0) }
        assertThrows(IllegalArgumentException::class.java) { ProxyEndpoint("h", 80, username = "u") }
        assertThrows(IllegalArgumentException::class.java) {
            ProxyEndpoint("h", 1080, ProxyType.SOCKS5, "u", "p")
        }
        val p = ProxyEndpoint("h", 80, ProxyType.HTTP, "user", "secret")
        assertTrue("secret" !in p.toString())
        assertEquals("h:80", p.label)
    }

    @Test
    fun `config validates hold time`() {
        assertThrows(IllegalArgumentException::class.java) { IdentityConfig(proxyHoldMinutes = 0) }
        assertEquals(IdentityMode.ON_VERIFICATION, IdentityConfig().mode)
    }

    @Test
    fun `failed escalation without proxies does not starve stage reset window`() {
        val r = rotator(IdentityConfig())
        // First escalation rotates visitorId -> NEW_ID
        assertTrue(hit(r))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)

        // Repeated blocked attempts without proxies every 40 min must not reset the 1h stage timer
        now += 40L * 60_000L
        assertFalse(hit(r))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)

        now += 25L * 60_000L // 65 min since initial NEW_ID transition -> stage resets to DEFAULT
        assertEquals(IdentityStage.DEFAULT, r.currentRoute().stage)
        assertTrue(hit(r))
        assertEquals(IdentityStage.NEW_ID, r.currentRoute().stage)
    }
}
