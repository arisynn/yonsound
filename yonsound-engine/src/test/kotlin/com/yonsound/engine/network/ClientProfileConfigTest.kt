package com.yonsound.engine.network

import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.streaming.YonsoundStreamClient
import com.yonsound.engine.streaming.YonsoundStreamResolver
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.catalog.YonsoundCatalogGateway
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ClientProfileConfigTest {
    @Test
    fun `rejects configuration that could break headers or change destinations`() {
        assertThrows(IllegalArgumentException::class.java) {
            YouTubeClientConfig.fromJson("""{"IOS":{"userAgent":"test\r\nOther-Header: invalid"}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            YouTubeClientConfig.fromJson("""{"TV_AUTH":{"endpointHost":"https://example.test"}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            YouTubeClientConfig.fromJson("""{"WEB":{"clientVersion":42}}""")
        }
    }

    @Test
    fun `runtime override reaches player payload and audio headers without reusing old streams`() = runBlocking {
        val requests = CopyOnWriteArrayList<ClientRequest>()
        val http = recordingClient(
            requests,
            """
                {"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[
                    {"mimeType":"audio/mp4","url":"https://cdn.example.test/audio","bitrate":128000}
                ]}}
            """.trimIndent()
        )
        val resolver = YonsoundStreamResolver(cipher = YonsoundPlayerCipher.shared, client = http)
        val source = YonsoundCatalogGateway(streamResolver = resolver)
        val previous = ClientProfileConfigs.current
        try {
            ClientProfileConfigs.set(
                YouTubeClientConfig.fromJson("""{"VISIONOS":{"clientVersion":"2.30","userAgent":"Custom Player/2.30"}}""")
            )
            val first = source.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
            assertEquals("Custom Player/2.30", first.requestHeaders["User-Agent"])
            assertEquals(
                ClientRequest("VISIONOS", "2.30", "Custom Player/2.30", "2.30", "Custom Player/2.30"),
                requests.single()
            )

            source.invalidate(AudioQuality.HIGH, first)
            ClientProfileConfigs.set(
                YouTubeClientConfig.fromJson("""{"VISIONOS":{"clientVersion":"2.31"}}""")
            )
            val second = source.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
            val defaultUserAgent = YonsoundStreamClient.VISIONOS.userAgent
            assertEquals(defaultUserAgent, second.requestHeaders["User-Agent"])
            assertEquals(ClientRequest("VISIONOS", "2.31", defaultUserAgent, "2.31", defaultUserAgent), requests[1])

            ClientProfileConfigs.set(YouTubeClientConfig())
            source.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
            assertEquals(3, requests.size)
            assertEquals(YonsoundStreamClient.VISIONOS.clientVersion, requests.last().version)
        } finally {
            ClientProfileConfigs.set(previous)
        }
    }

    @Test
    fun `account and visitor use their own overrides`() {
        val requests = CopyOnWriteArrayList<ClientRequest>()
        val http = recordingClient(requests, """{"responseContext":{"visitorData":"new-visitor"}}""")
        val previous = ClientProfileConfigs.current
        try {
            ClientProfileConfigs.set(YouTubeClientConfig.fromJson("""
                {
                    "WEB": {"clientVersion":"2.40","userAgent":"Visitor/2.40"},
                    "WEB_REMIX": {"clientVersion":"1.50","userAgent":"Account/1.50"}
                }
            """.trimIndent()))
            assertEquals("new-visitor", VisitorDataStore.fetchFresh(http))
            val profile = YonsoundCatalogClient(client = http).probeAccount(YonsoundSession("SAPISID=test", "test"))
            assertNull(profile.name)
            assertEquals(
                listOf(
                    ClientRequest("WEB", "2.40", "Visitor/2.40"),
                    ClientRequest("WEB_REMIX", "1.50", "Account/1.50")
                ),
                requests.toList()
            )
        } finally {
            ClientProfileConfigs.set(previous)
        }
    }

    @Test
    fun `parses kill-switches, secondary sources, rotation flag, and single-source versions`() {
        val cfg = YouTubeClientConfig.fromJson(
            """
            {
                "primarySourceEnabled": false,
                "rotationEnabled": false,
                "enableSabrFallback": true,
                "disabledClients": ["TV_AUTH"],
                "secondarySourceUrls": ["https://piped.example.test/"],
                "IOS": {"enabled": false}
            }
            """.trimIndent()
        )
        assertFalse(cfg.primarySourceEnabled)
        assertFalse(cfg.rotationEnabled)
        assertTrue(cfg.enableSabrFallback)
        assertFalse(YouTubeClientConfig().enableSabrFallback)
        assertTrue(YouTubeClientConfig().rotationEnabled)
        assertFalse(cfg.isClientEnabled(YouTubeClient.TV_AUTH))
        assertFalse(cfg.isClientEnabled(YouTubeClient.IOS))
        assertTrue(cfg.isClientEnabled(YouTubeClient.VISIONOS))
        assertEquals(listOf("https://piped.example.test"), cfg.secondarySourceUrls)

        assertThrows(IllegalArgumentException::class.java) {
            YouTubeClientConfig.fromJson("""{"secondarySourceUrls":["http://insecure.example.test"]}""")
        }

        // F5: single-source versions match enum defaults.
        assertEquals(YonsoundClientVersions.VISIONOS_VERSION, YonsoundStreamClient.VISIONOS.clientVersion)
        assertEquals(YonsoundClientVersions.IOS_PRODUCER_VERSION, YonsoundStreamClient.IOS_PRODUCER.clientVersion)
        assertEquals(YonsoundClientVersions.TV_DOWNGRADED_VERSION, YonsoundStreamClient.TV_SAMSUNG.clientVersion)
        assertEquals(YonsoundClientVersions.ANDROID_KIDS_VERSION, YonsoundStreamClient.ANDROID_KIDS.clientVersion)
        assertEquals(YonsoundClientVersions.IOS_KIDS_VERSION, YonsoundStreamClient.IOS_KIDS.clientVersion)
        assertEquals(YonsoundClientVersions.TV_AUTH_VERSION, YonsoundStreamClient.TV_AUTH.clientVersion)
        assertEquals(YonsoundClientVersions.WEB_REMIX_AUTH_VERSION, YonsoundStreamClient.WEB_REMIX_AUTH.clientVersion)
        assertFalse(YonsoundClientVersions.MWEB_USER_AGENT.contains("Pixel 8"))
    }

    private fun recordingClient(requests: MutableList<ClientRequest>, result: String): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val buffer = Buffer()
            checkNotNull(request.body).writeTo(buffer)
            val client = JSONObject(buffer.readUtf8()).getJSONObject("context").getJSONObject("client")
            requests += ClientRequest(
                name = client.getString("clientName"),
                version = client.getString("clientVersion"),
                userAgent = request.header("User-Agent"),
                versionHeader = request.header("X-YouTube-Client-Version"),
                payloadUserAgent = if (client.has("userAgent")) client.getString("userAgent") else null
            )
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(result.toResponseBody("application/json".toMediaType())).build()
        }.build()

    private data class ClientRequest(
        val name: String,
        val version: String,
        val userAgent: String?,
        val versionHeader: String? = null,
        val payloadUserAgent: String? = null
    )
}
