package com.yonsound.engine.session

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Pure-JVM YouTube Music cookie session model shared across Android and Desktop targets.
 */
internal data class YonsoundSession(
    val cookieHeader: String,
    val sapisid: String,
    val visitorData: String? = null,
    val accountName: String? = null,
    val accountEmail: String? = null,
    val accountPhotoUrl: String? = null,
    val lastSyncedAtEpochMs: Long? = null,
    /** Terakhir kali server mengonfirmasi sesi ini masih diterima. */
    val lastCheckedAtEpochMs: Long? = null
)

/**
 * Pure-JVM SAPISID cookie parser and YonSound SAPISIDHASH authorization header signer.
 */
internal object YonsoundAuthSigner {
    const val YTM_ORIGIN = "https://music.youtube.com"
    private const val HEX_CHARS = "0123456789abcdef"

    /**
     * Extracts SAPISID (or __Secure-3PAPISID / __Secure-1PAPISID) from a standard Cookie header.
     */
    fun parseSapisid(cookieHeader: String): String? {
        val map = cookieHeader.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }
            .toMap()
        return map["SAPISID"]
            ?: map["__Secure-3PAPISID"]
            ?: map["__Secure-1PAPISID"]
    }

    /** Full Authorization value used by youtube.com: SAPISID plus the 1P/3P variants. */
    fun computeAuthorization(
        cookieHeader: String,
        sapisid: String,
        origin: String,
        timestampSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        val cookies = cookieHeader.split(";").mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
        }.toMap()
        val parts = mutableListOf(computeSapisidHash(sapisid, origin, timestampSec))
        listOf("SAPISID1PHASH" to "__Secure-1PAPISID", "SAPISID3PHASH" to "__Secure-3PAPISID")
            .forEach { (scheme, name) ->
                cookies[name]?.let {
                    parts += computeSapisidHash(it, origin, timestampSec).replaceFirst("SAPISIDHASH", scheme)
                }
            }
        return parts.joinToString(" ")
    }

    /**
     * Computes SAPISIDHASH authorization header value for authenticated music catalog and stream requests.
     */
    fun computeSapisidHash(
        sapisid: String,
        origin: String = YTM_ORIGIN,
        timestampSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        val input = "$timestampSec $sapisid $origin"
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
        return "SAPISIDHASH ${timestampSec}_$hex"
    }
}
