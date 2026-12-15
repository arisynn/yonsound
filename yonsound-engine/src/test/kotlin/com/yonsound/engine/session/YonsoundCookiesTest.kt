package com.yonsound.engine.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YonsoundCookiesTest {

    private val header = "SAPISID=abc; __Secure-1PSIDTS=old; SID=1"

    @Test
    fun `rotated value replaces old one and keeps order`() {
        val merged = YonsoundCookies.mergeSetCookie(
            header,
            listOf("__Secure-1PSIDTS=new; Expires=Wed, 01 Jan 2031 00:00:00 GMT; Domain=.youtube.com; Path=/; Secure")
        )
        assertEquals("SAPISID=abc; __Secure-1PSIDTS=new; SID=1", merged)
    }

    @Test
    fun `new cookie is appended`() {
        val merged = YonsoundCookies.mergeSetCookie(header, listOf("VISITOR_INFO1_LIVE=xyz; Domain=.youtube.com"))
        assertEquals("SAPISID=abc; __Secure-1PSIDTS=old; SID=1; VISITOR_INFO1_LIVE=xyz", merged)
    }

    @Test
    fun `unchanged value returns null`() {
        assertNull(YonsoundCookies.mergeSetCookie(header, listOf("SID=1; Domain=.youtube.com")))
    }

    @Test
    fun `empty input returns null`() {
        assertNull(YonsoundCookies.mergeSetCookie(header, emptyList()))
    }

    @Test
    fun `deletions are ignored and never remove stored cookies`() {
        assertNull(YonsoundCookies.mergeSetCookie(header, listOf("SID=; Max-Age=0; Domain=.youtube.com")))
        assertNull(YonsoundCookies.mergeSetCookie(header, listOf("SID=deleted; Max-Age=0; Path=/")))
        assertNull(YonsoundCookies.mergeSetCookie(header, listOf("SID=; Expires=Thu, 01 Jan 1970 00:00:00 GMT")))
    }

    @Test
    fun `foreign domains are ignored`() {
        assertNull(YonsoundCookies.mergeSetCookie(header, listOf("SID=evil; Domain=.example.com")))
        assertNull(YonsoundCookies.mergeSetCookie(header, listOf("SID=evil; Domain=evilyoutube.com")))
    }

    @Test
    fun `trusted subdomains and google domains are accepted`() {
        val merged = YonsoundCookies.mergeSetCookie(
            header,
            listOf("SID=2; Domain=music.youtube.com", "__Secure-3PSIDCC=cc; Domain=.google.com")
        )
        assertEquals("SAPISID=abc; __Secure-1PSIDTS=old; SID=2; __Secure-3PSIDCC=cc", merged)
    }

    @Test
    fun `later line for same name wins`() {
        val merged = YonsoundCookies.mergeSetCookie(header, listOf("SID=2", "SID=3"))
        assertEquals("SAPISID=abc; __Secure-1PSIDTS=old; SID=3", merged)
    }

    @Test
    fun `malformed lines are skipped`() {
        assertNull(YonsoundCookies.mergeSetCookie(header, listOf("", "novalue", "=x", "bad name=1")))
    }

    @Test
    fun `value containing equals sign is kept intact`() {
        val merged = YonsoundCookies.mergeSetCookie(header, listOf("TOKEN=a=b==; Path=/"))
        assertEquals("SAPISID=abc; __Secure-1PSIDTS=old; SID=1; TOKEN=a=b==", merged)
    }
}
