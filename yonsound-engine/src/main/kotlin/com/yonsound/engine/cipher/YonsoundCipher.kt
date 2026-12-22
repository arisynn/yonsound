package com.yonsound.engine.cipher

import com.yonsound.engine.core.PlayerScriptException
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Properties

/** Operasi player-JS yang dibutuhkan klien HTML5 (mis. TV_AUTH). Klien anonim tidak memakainya. */
internal interface YonsoundCipher {
    fun signatureTimestamp(videoId: String): Int
    fun deobfuscateSignature(videoId: String, signature: String): String
    fun throttlingSafeUrl(videoId: String, url: String): String
}

/** Pengambil teks lewat HTTP; diinjeksi agar [YonsoundPlayerCipher] bisa diuji tanpa jaringan. */
internal fun interface YonsoundScriptTextFetcher {
    @Throws(IOException::class)
    fun get(url: String, maxBytes: Long): String
}

/**
 * Implementasi [YonsoundCipher] mandiri milik YonSound.
 *
 * Alur: cari id player aktif (`iframe_api`, cadangan halaman embed) -> ambil `base.js` -> potong
 * timestamp signature, dekoder signature, dan fungsi `n` ([YonsoundScriptParser]) -> jalankan
 * potongan itu di [JsRuntime].
 *
 * Ketahanan dijaga lewat empat lapis:
 *  1. memori: id player dianggap segar [PLAYER_ID_TTL_MS]; hasil `n` terakhir di-memo;
 *  2. disk ([cacheDir]): potongan JS per id player, jadi start dingin tidak mengunduh base.js lagi;
 *  3. last-known-good (Fase 2): snapshot terakhir yang lolos self-check (memori, disk, atau bawaan
 *     [lastKnownGood]) dipakai sebagai cadangan bila unduhan dan cache disk player baru sama-sama gagal;
 *  4. backoff kegagalan [FAILURE_BACKOFF_MS] agar tidak membanjiri request saat gangguan.
 */
internal class YonsoundPlayerCipher(
    private val fetcher: YonsoundScriptTextFetcher = YonsoundScriptFetcher(),
    private val runtime: JsRuntime = RhinoJsRuntime,
    private val cacheDir: File? = null,
    private val lastKnownGood: Snapshot? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : YonsoundCipher {

    /** Snapshot terverifikasi dari satu versi player yang lulus self-check. */
    internal data class Snapshot(
        val id: String,
        val signatureTimestamp: Int,
        val signature: JsSnippet,
        val throttling: JsSnippet
    )

    private class JsComponent(
        private val label: String,
        val snippet: JsSnippet?,
        private val extractionError: String?,
        private val runtime: JsRuntime,
        private val sample: String,
        private val problem: (input: String, output: String) -> String?
    ) {
        private var module: JsModule? = null
        private var broken: PlayerScriptException? = null

        @Synchronized
        fun ready(playerId: String): JsModule {
            module?.let { return it }
            broken?.let { throw it }
            val failure = try {
                val s = snippet ?: throw PlayerScriptException(
                    "$label not found in player $playerId: ${extractionError ?: "unknown"}"
                )
                val loaded = runtime.load(s.source)
                val out = loaded.call(s.entry, sample)
                val issue = problem(sample, out) ?: if (out == sample) "output equals input" else null
                if (issue != null) throw PlayerScriptException("$label self-check failed on player $playerId: $issue")
                module = loaded
                return loaded
            } catch (e: PlayerScriptException) {
                e
            } catch (e: JsRuntimeException) {
                PlayerScriptException("$label failed to load on player $playerId: ${e.message}", e)
            }
            broken = failure
            throw failure
        }

        fun run(playerId: String, input: String): String {
            val loaded = ready(playerId)
            val output = try {
                loaded.call(snippet!!.entry, input)
            } catch (e: JsRuntimeException) {
                throw PlayerScriptException("$label failed on player $playerId: ${e.message}", e)
            }
            problem(input, output)?.let { throw PlayerScriptException("$label produced bad output on player $playerId: $it") }
            return output
        }

        val isHealthy: Boolean
            get() = try { ready("?"); true } catch (e: PlayerScriptException) { false }
    }

    private class LoadedPlayer(
        val id: String,
        val signatureTimestamp: Int?,
        val signature: JsComponent,
        val throttling: JsComponent,
        val isComplete: Boolean = false
    )

    private class Confirmed(
        val player: LoadedPlayer,
        val atMs: Long,
        val ttlMs: Long = PLAYER_ID_TTL_MS
    )
    private class Failure(val error: Exception, val atMs: Long) {
        fun replay(): Exception {
            val msg = "Player script unavailable (cached failure): ${error.message}"
            return if (error is IOException) IOException(msg, error) else PlayerScriptException(msg, error)
        }
    }

    private val lock = Any()
    private val known = LinkedHashMap<String, LoadedPlayer>()
    @Volatile private var current: Confirmed? = null
    @Volatile private var lastHealthyPlayer: LoadedPlayer? = null
    private var failure: Failure? = null
    private val nMemo = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > N_MEMO_SIZE
    }

    /** Memanaskan cache lebih awal agar pemutaran pertama klien HTML5 tidak menunggu. */
    fun prefetch() { player("") }

    override fun signatureTimestamp(videoId: String): Int {
        val p = player(videoId)
        return p.signatureTimestamp ?: throw PlayerScriptException("signatureTimestamp not found in player ${p.id}")
    }

    override fun deobfuscateSignature(videoId: String, signature: String): String {
        val p = player(videoId)
        return p.signature.run(p.id, signature)
    }

    override fun throttlingSafeUrl(videoId: String, url: String): String {
        val match = N_PARAM.find(url) ?: return url
        val range = match.groups[2]!!.range
        val p = player(videoId)
        val original = URLDecoder.decode(match.groupValues[2], "UTF-8")
        val key = "${p.id}:$original"
        val transformed = synchronized(nMemo) { nMemo[key] } ?: p.throttling.run(p.id, original).also {
            synchronized(nMemo) { nMemo[key] = it }
        }
        return url.replaceRange(range, URLEncoder.encode(transformed, "UTF-8"))
    }

    // ---- pemuatan player -------------------------------------------------------------------

    private fun player(videoId: String): LoadedPlayer {
        fresh()?.let { return it }
        synchronized(lock) {
            fresh()?.let { return it }
            val fallback = current?.player ?: resolveLastKnownGood()
            failure?.let { f ->
                if (clockMs() - f.atMs in 0 until FAILURE_BACKOFF_MS) return fallback ?: throw f.replay()
            }
            try {
                val id = discoverPlayerId(videoId)
                val loaded = known[id] ?: readDisk(id) ?: download(id)
                val ttlMs = if (loaded.isComplete) PLAYER_ID_TTL_MS else PARTIAL_PLAYER_TTL_MS
                if (loaded.isComplete) {
                    known[id] = loaded
                    while (known.size > MAX_KNOWN_PLAYERS) known.remove(known.keys.first())
                }
                current = Confirmed(loaded, clockMs(), ttlMs)
                failure = null
                return loaded
            } catch (e: IOException) {
                failure = Failure(e, clockMs())
                return fallback ?: throw e
            } catch (e: PlayerScriptException) {
                failure = Failure(e, clockMs())
                return fallback ?: throw e
            }
        }
    }

    private fun fresh(): LoadedPlayer? =
        current?.takeIf { clockMs() - it.atMs in 0 until it.ttlMs }?.player

    private fun resolveLastKnownGood(): LoadedPlayer? {
        lastHealthyPlayer?.let { return it }
        readDiskFile(LAST_KNOWN_GOOD_FILE)?.let { loaded ->
            lastHealthyPlayer = loaded
            return loaded
        }
        val bundled = lastKnownGood ?: return null
        val built = build(
            id = bundled.id,
            sts = bundled.signatureTimestamp,
            sig = bundled.signature,
            sigError = null,
            n = bundled.throttling,
            nError = null
        )
        if (built.signature.isHealthy && built.throttling.isHealthy) {
            lastHealthyPlayer = built
            return built
        }
        return null
    }

    private fun discoverPlayerId(videoId: String): String {
        val sources = buildList {
            add(IFRAME_API_URL)
            if (VIDEO_ID.matches(videoId)) add("https://www.youtube.com/embed/$videoId")
        }
        var lastError: Exception? = null
        for (url in sources) {
            try {
                PLAYER_ID.find(fetcher.get(url, MAX_DISCOVERY_BYTES))?.let { return it.groupValues[1].lowercase() }
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: PlayerScriptException("Active player id not found")
    }

    private fun download(id: String): LoadedPlayer {
        val js = fetcher.get("https://www.youtube.com/s/player/$id/player_ias.vflset/en_US/base.js", MAX_PLAYER_BYTES)
        val sts = YonsoundScriptParser.signatureTimestamp(js)
        val (sigSnippet, sigError) = attempt { YonsoundScriptParser.extractSignature(js) }
        val (nSnippet, nError) = attempt { YonsoundScriptParser.extractThrottling(js) }
        val player = build(id, sts, sigSnippet, sigError, nSnippet, nError)
        val sigHealthy = player.signature.isHealthy
        val nHealthy = player.throttling.isHealthy
        // Do not cache a completely broken player; throw so lastKnownGood fallback activates.
        if (sts == null || (!sigHealthy && !nHealthy)) {
            throw PlayerScriptException(
                sigError ?: nError ?: "Player $id did not yield healthy cipher components"
            )
        }
        // Hanya simpan ke disk & last-known-good bila ketiganya terbukti jalan.
        if (sigHealthy && nHealthy) {
            val complete = LoadedPlayer(id, sts, player.signature, player.throttling, isComplete = true)
            lastHealthyPlayer = complete
            writeDisk(id, sts, sigSnippet!!, nSnippet!!)
            return complete
        }
        // Partial player: merge komponen yang gagal dari lastKnownGood jika ada, dan pakai TTL singkat (2 menit).
        val lkg = resolveLastKnownGood()
        if (lkg != null) {
            val mergedSig = if (sigHealthy) player.signature else lkg.signature
            val mergedN = if (nHealthy) player.throttling else lkg.throttling
            if (mergedSig.isHealthy && mergedN.isHealthy) {
                return LoadedPlayer(id, sts, mergedSig, mergedN, isComplete = false)
            }
        }
        return player
    }

    private fun attempt(block: () -> JsSnippet): Pair<JsSnippet?, String?> =
        try { block() to null } catch (e: PlayerScriptException) { null to e.message }

    private fun build(
        id: String, sts: Int?,
        sig: JsSnippet?, sigError: String?,
        n: JsSnippet?, nError: String?
    ) = LoadedPlayer(
        id = id,
        signatureTimestamp = sts,
        signature = JsComponent("Signature decipher function", sig, sigError, runtime, SIGNATURE_SAMPLE) { input, output ->
            when {
                output.isBlank() -> "empty output"
                output.length < input.length / 2 -> "output too short (${output.length})"
                !output.all { it in input } -> "output contains characters not in input"
                else -> null
            }
        },
        throttling = JsComponent("Throttling (n) function", n, nError, runtime, N_SAMPLE) { _, output ->
            when {
                output.isBlank() -> "empty output"
                output.startsWith("enhanced_except_") || output.contains("_w8_") -> "function reported its own failure"
                else -> null
            }
        }
    )

    // ---- cache disk & last-known-good ------------------------------------------------------

    private fun readDisk(id: String): LoadedPlayer? {
        val loaded = readDiskFile("player-$id.props", expectedId = id) ?: return null
        if (loaded.signatureTimestamp != null && loaded.signature.isHealthy && loaded.throttling.isHealthy) {
            val complete = LoadedPlayer(loaded.id, loaded.signatureTimestamp, loaded.signature, loaded.throttling, isComplete = true)
            lastHealthyPlayer = complete
            return complete
        }
        return loaded
    }

    private fun readDiskFile(fileName: String, expectedId: String? = null): LoadedPlayer? {
        val dir = cacheDir ?: return null
        return try {
            val file = File(dir, fileName)
            if (!file.isFile) return null
            val props = Properties().apply { file.inputStream().use { load(it) } }
            if (props.getProperty("schema") != CACHE_SCHEMA) return null
            val id = props.getProperty("id")?.takeIf { it.isNotBlank() } ?: return null
            if (expectedId != null && id != expectedId) return null
            val sts = props.getProperty("sts")?.toIntOrNull() ?: return null
            val sig = JsSnippet(props.getProperty("sig.entry") ?: return null, props.getProperty("sig.src") ?: return null)
            val n = JsSnippet(props.getProperty("n.entry") ?: return null, props.getProperty("n.src") ?: return null)
            build(id, sts, sig, null, n, null)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeDisk(id: String, sts: Int, sig: JsSnippet, n: JsSnippet) {
        val dir = cacheDir ?: return
        try {
            dir.mkdirs()
            val props = Properties().apply {
                setProperty("schema", CACHE_SCHEMA); setProperty("id", id); setProperty("sts", sts.toString())
                setProperty("sig.entry", sig.entry); setProperty("sig.src", sig.source)
                setProperty("n.entry", n.entry); setProperty("n.src", n.source)
            }
            writePropsAtomic(dir, "player-$id.props", props)
            writePropsAtomic(dir, LAST_KNOWN_GOOD_FILE, props)
            dir.listFiles { f -> f.name.startsWith("player-") && f.name.endsWith(".props") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(MAX_DISK_PLAYERS)
                ?.forEach { it.delete() }
        } catch (_: Exception) {
            // Cache disk hanya optimasi; gagal menulis tidak boleh menggagalkan pemutaran.
        }
    }

    private fun writePropsAtomic(dir: File, fileName: String, props: Properties) {
        val tmp = File(dir, "$fileName.tmp")
        tmp.outputStream().use { props.store(it, null) }
        val target = File(dir, fileName)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    companion object {
        /** Instans bersama (cache memori saja). Untuk produksi selalu gunakan instans ber-`cacheDir` dari bridge. */
        val shared: YonsoundPlayerCipher by lazy { YonsoundPlayerCipher() }

        private const val LAST_KNOWN_GOOD_FILE = "last-known-good.props"
        private const val IFRAME_API_URL = "https://www.youtube.com/iframe_api"
        private const val PLAYER_ID_TTL_MS = 30 * 60_000L
        private const val PARTIAL_PLAYER_TTL_MS = 2 * 60_000L
        private const val FAILURE_BACKOFF_MS = 30_000L
        private const val MAX_PLAYER_BYTES = 16L * 1024 * 1024
        private const val MAX_DISCOVERY_BYTES = 2L * 1024 * 1024
        private const val MAX_KNOWN_PLAYERS = 3
        private const val MAX_DISK_PLAYERS = 3
        private const val N_MEMO_SIZE = 64
        private const val CACHE_SCHEMA = "1"

        private val PLAYER_ID = Regex("""s\\?/player\\?/([0-9a-fA-F]{8})\\?/""")
        private val VIDEO_ID = Regex("""[\w-]{11}""")
        private val N_PARAM = Regex("""([?&])n=([^&#]*)""")
        private const val N_SAMPLE = "aBcDeFgHiJkLmNoPqR"
        private val SIGNATURE_SAMPLE = buildString {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
            while (length < 100) append(alphabet[(length * 7) % alphabet.length])
        }
    }
}
