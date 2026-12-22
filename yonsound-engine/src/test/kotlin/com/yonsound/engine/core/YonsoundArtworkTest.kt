package com.yonsound.engine.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YonsoundArtworkTest {

    @Test
    fun `withArtworkSize downscales and upscales googleusercontent URLs preserving aspect ratio`() {
        val square768 = "https://lh3.googleusercontent.com/abc123=w768-h768-l90-rj"
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=w180-h180-l90-rj",
            square768.withArtworkSize(180)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=w300-h300-l90-rj",
            square768.withArtworkSize(300)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=w544-h544-l90-rj",
            square768.withArtworkSize(544)
        )

        val smallWide = "https://lh3.googleusercontent.com/wide=w120-h60-l90-rj"
        assertEquals(
            "https://lh3.googleusercontent.com/wide=w300-h150-l90-rj",
            smallWide.withArtworkSize(300)
        )
    }

    @Test
    fun `withArtworkSize picks mqdefault or hqdefault for ytimg URLs`() {
        val hq = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        val mq = "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg"

        assertEquals(mq, hq.withArtworkSize(180))
        assertEquals(mq, hq.withArtworkSize(240))
        assertEquals(hq, mq.withArtworkSize(300))
        assertEquals(hq, mq.withArtworkSize(544))
    }

    @Test
    fun `withArtworkSize leaves signed, non-HTTPS, unknown, and local URLs untouched`() {
        val signed = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg?sqp=ABC&rs=XYZ"
        val http = "http://lh3.googleusercontent.com/abc=w768-h768-l90-rj"
        val local = "content://media/external/audio/albumart/12"
        val otherHost = "https://cdn.example.test/cover=w768-h768.jpg"

        assertEquals(signed, signed.withArtworkSize(180))
        assertEquals(http, http.withArtworkSize(180))
        assertEquals(local, local.withArtworkSize(180))
        assertEquals(otherHost, otherHost.withArtworkSize(180))
        assertNull((null as String?).withArtworkSize(300))
    }

    @Test
    fun `withHighResolutionArtwork remains compatible for existing callers`() {
        val small = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w768-h768-l90-rj",
            small.withHighResolutionArtwork()
        )
    }
}
