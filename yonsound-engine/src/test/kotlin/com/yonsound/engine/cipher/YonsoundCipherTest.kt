package com.yonsound.engine.cipher

import org.junit.Assert.assertEquals
import com.yonsound.engine.core.PlayerScriptException
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class YonsoundCipherTest {

    private val samplePlayerJs = """
        var _yt_player = {};
        var config = {signatureTimestamp:20123};
        var ab = {
            r1: function(a) { a.reverse(); },
            s2: function(a, b) { a.splice(0, b); }
        };
        decSig = function(a) {
            a = a.split("");
            ab.s2(a, 1);
            ab.r1(a);
            return a.join("");
        };
        var nArr = [nTransform];
        function nTransform(a) {
            var b = a.split("");
            b.reverse();
            return b.join("");
        }
        var c = (b=a.get("n"))&&(b=nArr[0](b));
    """.trimIndent()

    private val alternativePatternPlayerJs = """
        var _yt_player = {};
        var meta = {"signatureTimestamp":20456};
        var helperObj = {
            flip: function(x) { x.reverse(); },
            cut: function(x, n) { x.splice(0, n); }
        };
        function sigDeclared(a) {
            a = a.split("");
            helperObj.cut(a, 2);
            helperObj.flip(a);
            return a.join("");
        }
        var nList = [nAlt];
        nAlt = function(a) {
            let arr = a.split("");
            arr.reverse();
            return arr.join("");
        };
        url.set("n", nList[0](valN));
    """.trimIndent()

    @Test
    fun `parser extracts signatureTimestamp, signature decipher, and throttling function`() {
        assertEquals(20123, YonsoundScriptParser.signatureTimestamp(samplePlayerJs))

        val sig = YonsoundScriptParser.extractSignature(samplePlayerJs)
        val sigMod = RhinoJsRuntime.load(sig.source)
        assertEquals("dcba", sigMod.call(sig.entry, "xabcd"))

        val n = YonsoundScriptParser.extractThrottling(samplePlayerJs)
        val nMod = RhinoJsRuntime.load(n.source)
        assertEquals("4321", nMod.call(n.entry, "1234"))
    }

    @Test
    fun `parser supports alternative signature and throttling obfuscation patterns`() {
        assertEquals(20456, YonsoundScriptParser.signatureTimestamp(alternativePatternPlayerJs))

        val sig = YonsoundScriptParser.extractSignature(alternativePatternPlayerJs)
        val sigMod = RhinoJsRuntime.load(sig.source)
        assertEquals("dcb", sigMod.call(sig.entry, "xybcd"))

        val n = YonsoundScriptParser.extractThrottling(alternativePatternPlayerJs)
        val nMod = RhinoJsRuntime.load(n.source)
        assertEquals("zyxw", nMod.call(n.entry, "wxyz"))
    }

    @Test
    fun `cipher discovers player, deobfuscates signature and n param, and persists disk cache`() {
        val tempDir = Files.createTempDirectory("yonsound-cipher-test").toFile()
        try {
            var baseJsFetches = 0
            val fetcher = YonsoundScriptTextFetcher { url, _ ->
                when {
                    url.contains("iframe_api") -> """var s = "https://www.youtube.com/s/player/a1b2c3d4/www-widgetapi.vflset/www-widgetapi.js";"""
                    url.contains("base.js") -> {
                        baseJsFetches++
                        samplePlayerJs
                    }
                    else -> error("Unexpected URL: $url")
                }
            }

            val cipher1 = YonsoundPlayerCipher(fetcher = fetcher, cacheDir = tempDir)
            assertEquals(20123, cipher1.signatureTimestamp("dQw4w9WgXcQ"))
            assertEquals("dcba", cipher1.deobfuscateSignature("dQw4w9WgXcQ", "xabcd"))
            assertEquals(
                "https://rr1.googlevideo.com/videoplayback?expire=2000&n=4321&itag=251",
                cipher1.throttlingSafeUrl("dQw4w9WgXcQ", "https://rr1.googlevideo.com/videoplayback?expire=2000&n=1234&itag=251")
            )
            assertEquals(1, baseJsFetches)

            // Cold-start instance reads from disk cache without downloading base.js again.
            val cipher2 = YonsoundPlayerCipher(fetcher = fetcher, cacheDir = tempDir)
            assertEquals(20123, cipher2.signatureTimestamp("dQw4w9WgXcQ"))
            assertEquals("dcba", cipher2.deobfuscateSignature("dQw4w9WgXcQ", "xabcd"))
            assertEquals(1, baseJsFetches)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `cipher falls back to last-known-good snapshot when network and disk cache both fail`() {
        val snapshot = YonsoundPlayerCipher.Snapshot(
            id = "deadbeef",
            signatureTimestamp = 20123,
            signature = YonsoundScriptParser.extractSignature(samplePlayerJs),
            throttling = YonsoundScriptParser.extractThrottling(samplePlayerJs)
        )
        val offlineFetcher = YonsoundScriptTextFetcher { _, _ -> throw IOException("offline") }
        val cipher = YonsoundPlayerCipher(
            fetcher = offlineFetcher,
            cacheDir = null,
            lastKnownGood = snapshot
        )

        assertEquals(20123, cipher.signatureTimestamp("dQw4w9WgXcQ"))
        assertEquals("dcba", cipher.deobfuscateSignature("dQw4w9WgXcQ", "xabcd"))
        assertEquals(
            "https://rr1.googlevideo.com/videoplayback?n=4321",
            cipher.throttlingSafeUrl("dQw4w9WgXcQ", "https://rr1.googlevideo.com/videoplayback?n=1234")
        )
    }

    @Test
    fun `version change rejects incompatible fallback and observes cooldown before recovering`() {
        var now = 0L
        var version = "a1b2c3d4"
        var body = samplePlayerJs
        var downloads = 0
        val fixture = YonsoundScriptTextFetcher { url, _ ->
            if (url.contains("iframe_api")) "/s/player/$version/" else {
                downloads++
                body
            }
        }
        val cache = YonsoundPlayerCipher(fetcher = fixture, clockMs = { now })
        cache.prefetch()
        cache.prefetch()
        assertEquals(1, downloads)

        now += 31 * 60_000L
        version = "b1a2c3d4"
        body = "invalid fixture"
        assertThrows(PlayerScriptException::class.java) { cache.prefetch() }
        assertThrows(PlayerScriptException::class.java) { cache.prefetch() }
        assertEquals(2, downloads)
        now += 31_000L
        body = alternativePatternPlayerJs
        cache.prefetch()
        cache.prefetch()
        assertEquals(3, downloads)
    }

    @Test
    fun `known incompatible version cannot borrow old data on timeout or subsequent offline retry`() {
        var now = 0L
        var calls = 0
        val cache = YonsoundPlayerCipher(
            fetcher = YonsoundScriptTextFetcher { url, _ ->
                calls++
                when {
                    now > 2_000_000L -> throw IOException("offline")
                    url.contains("iframe_api") -> if (now == 0L) "/s/player/11223344/" else "/s/player/55667788/"
                    now == 0L -> samplePlayerJs
                    else -> throw java.net.SocketTimeoutException("fixture timeout")
                }
            },
            clockMs = { now }
        )
        cache.prefetch()
        now = 1_900_000L
        assertThrows(IOException::class.java) { cache.prefetch() }
        val failedCalls = calls
        assertThrows(IOException::class.java) { cache.prefetch() }
        assertEquals(failedCalls, calls)
        now = 2_100_000L
        assertThrows(IOException::class.java) { cache.prefetch() }
    }

    @Test
    fun `rhino safe scope blocks access to Java classes`() {
        var failed = false
        try {
            val mod = RhinoJsRuntime.load("function probe(x) { return java.lang.System.getProperty('user.name'); }")
            mod.call("probe", "test")
        } catch (_: JsRuntimeException) {
            failed = true
        }
        assertTrue("Safe scope must prevent Java reflection access", failed)
    }
}
