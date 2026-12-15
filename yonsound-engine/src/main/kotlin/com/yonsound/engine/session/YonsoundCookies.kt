package com.yonsound.engine.session

/**
 * Pure-JVM helpers that fold `Set-Cookie` lines from YouTube/Google responses into the stored
 * `Cookie` header, so the saved session rotates the way a browser's copy does.
 *
 * Aturan: hanya menambah atau mengganti nilai. Cookie tidak pernah dihapus. Baris dengan
 * Max-Age<=0 atau nilai kosong diabaikan, dan cookie dari domain lain juga diabaikan.
 */
internal object YonsoundCookies {
    private val TRUSTED_DOMAINS = listOf("youtube.com", "google.com")

    /**
     * Returns the new Cookie header when at least one cookie changed, or null when nothing changed.
     * Lines are applied in order, so a later line for the same name wins.
     */
    fun mergeSetCookie(cookieHeader: String, setCookieLines: List<String>): String? {
        val pairs = parseHeader(cookieHeader).toMutableList()
        var changed = false
        for (line in setCookieLines) {
            val cookie = parseSetCookie(line) ?: continue
            val index = pairs.indexOfFirst { it.first == cookie.name }
            if (index >= 0) {
                if (pairs[index].second != cookie.value) {
                    pairs[index] = cookie.name to cookie.value
                    changed = true
                }
            } else {
                pairs += cookie.name to cookie.value
                changed = true
            }
        }
        return if (changed) formatHeader(pairs) else null
    }

    internal fun parseHeader(cookieHeader: String): List<Pair<String, String>> =
        cookieHeader.split(";").mapNotNull { splitPair(it) }

    internal fun formatHeader(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("; ") { "${it.first}=${it.second}" }

    /**
     * Parses one `Set-Cookie` line. Returns null for deletions, empty values, malformed names and
     * cookies scoped to a domain this engine never talks to.
     */
    internal fun parseSetCookie(line: String): SetCookie? {
        val segments = line.split(";").map { it.trim() }
        val pair = splitPair(segments.firstOrNull().orEmpty()) ?: return null
        if (pair.first.any { it.isWhitespace() }) return null
        if (pair.second.isEmpty()) return null

        var domain: String? = null
        for (attribute in segments.drop(1)) {
            val key = attribute.substringBefore('=').trim().lowercase()
            val value = attribute.substringAfter('=', "").trim()
            when (key) {
                "domain" -> domain = value.trimStart('.').lowercase()
                "max-age" -> if ((value.toLongOrNull() ?: 1L) <= 0L) return null
            }
        }
        val host = domain
        if (host != null && TRUSTED_DOMAINS.none { host == it || host.endsWith(".$it") }) return null
        return SetCookie(pair.first, pair.second)
    }

    internal data class SetCookie(val name: String, val value: String)

    private fun splitPair(text: String): Pair<String, String>? {
        val trimmed = text.trim()
        val idx = trimmed.indexOf('=')
        if (idx <= 0) return null
        val name = trimmed.substring(0, idx).trim()
        if (name.isEmpty()) return null
        return name to trimmed.substring(idx + 1).trim()
    }
}
