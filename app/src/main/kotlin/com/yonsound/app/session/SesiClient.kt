package com.yonsound.app.session

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

internal const val SESSION_API_BASE = "https://yonsound.my.id/api/session"
internal const val RTDB_SESSIONS_BASE =
    "https://yonsound-official-default-rtdb.asia-southeast1.firebasedatabase.app/sessions"

private const val PREFS_SESSION = "yonsound_session_prefs"
private const val KEY_DISPLAY_NAME = "session_display_name"
private const val MAX_DISPLAY_NAME_LENGTH = 32
private const val HEARTBEAT_INTERVAL_MS = 45_000L
private const val MIN_PUBLISH_INTERVAL_MS = 500L
private const val HTTP_CONNECT_TIMEOUT_MS = 10_000
private const val HTTP_READ_TIMEOUT_MS = 15_000
private const val SSE_READ_TIMEOUT_MS = 70_000
private val SSE_BACKOFF_DELAYS_MS = longArrayOf(1_000L, 2_000L, 5_000L, 10_000L)
private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
private val SESSION_CODE_REGEX = Regex("^[A-Z0-9]{6}$")

/** Loads the locally persisted display name used only for YonSound Sesi rooms. */
internal fun loadDisplayName(context: Context): String {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE)
    return prefs.getString(KEY_DISPLAY_NAME, "").orEmpty()
        .trim()
        .take(MAX_DISPLAY_NAME_LENGTH)
}

/** Saves the display name strictly on-device for YonSound Sesi rooms (trimmed, max 32 chars). */
internal fun saveDisplayName(context: Context, name: String) {
    val sanitized = sanitizeDisplayName(name)
    val prefs = context.applicationContext.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE)
    prefs.edit().putString(KEY_DISPLAY_NAME, sanitized).apply()
}

internal fun sanitizeDisplayName(name: String): String =
    name.trim().replace(Regex("\\s+"), " ").take(MAX_DISPLAY_NAME_LENGTH)

internal fun isShareableVideoId(trackId: String?): Boolean =
    !trackId.isNullOrBlank() && VIDEO_ID_REGEX.matches(trackId.trim())

/**
 * Extracts an uppercase 6-character session code from either a plain code
 * (e.g. `ABC123`) or a full `https://yonsound.my.id/join/ABC123` link.
 */
internal fun extractSessionCode(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    val directCandidate = trimmed.uppercase(Locale.ROOT)
    if (SESSION_CODE_REGEX.matches(directCandidate)) return directCandidate

    val parsed = runCatching { Uri.parse(trimmed) }.getOrNull()
    val host = parsed?.host?.lowercase(Locale.ROOT)
    if (host == "yonsound.my.id" || host == "www.yonsound.my.id") {
        val segments = parsed.pathSegments
        if (segments.size >= 2 && segments[0].equals("join", ignoreCase = true)) {
            val fromPath = segments[1].trim().uppercase(Locale.ROOT)
            if (SESSION_CODE_REGEX.matches(fromPath)) return fromPath
        }
    }

    val fallbackRegex = Regex("/join/([A-Za-z0-9]{6})(?:[/?#]|$)", RegexOption.IGNORE_CASE)
    return fallbackRegex.find(trimmed)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
}

internal data class SesiParticipant(
    val id: String,
    val name: String,
    val isHost: Boolean,
    val lastSeenMs: Long
)

internal data class SesiPlaybackSnapshot(
    val trackId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val durationMs: Long,
    val isPlaying: Boolean,
    val positionMs: Long,
    val updatedAtServerMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("trackId", trackId)
        put("title", title)
        put("artist", artist)
        if (!thumbnailUrl.isNullOrBlank()) {
            put("thumbnailUrl", thumbnailUrl)
        }
        put("durationMs", durationMs.coerceAtLeast(0L))
        put("isPlaying", isPlaying)
        put("positionMs", positionMs.coerceAtLeast(0L))
        put("updatedAtServerMs", updatedAtServerMs)
    }

    companion object {
        fun fromJson(obj: JSONObject?): SesiPlaybackSnapshot? {
            if (obj == null) return null
            val trackId = obj.optString("trackId").trim()
                .ifBlank { obj.optString("videoId").trim() }
            if (!isShareableVideoId(trackId)) return null
            val title = obj.optString("title").trim()
            val artist = obj.optString("artist").trim()
            val thumbnailUrl = obj.optString("thumbnailUrl")
                .takeIf { it.isNotBlank() && it != "null" }
            val durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L)
            val isPlaying = obj.optBoolean("isPlaying", false)
            val positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L)
            val updatedAtServerMs = obj.optLong(
                "updatedAtServerMs",
                obj.optLong("updatedAt", 0L)
            )
            return SesiPlaybackSnapshot(
                trackId = trackId,
                title = title,
                artist = artist,
                thumbnailUrl = thumbnailUrl,
                durationMs = durationMs,
                isPlaying = isPlaying,
                positionMs = positionMs,
                updatedAtServerMs = updatedAtServerMs
            )
        }
    }
}

internal enum class SesiBusyAction {
    NONE,
    CREATING,
    JOINING
}

internal data class SesiState(
    val code: String = "",
    val isActive: Boolean = false,
    val isHost: Boolean = false,
    val myParticipantId: String = "",
    val hostId: String = "",
    val isConnected: Boolean = false,
    val isBusy: Boolean = false,
    val busyAction: SesiBusyAction = SesiBusyAction.NONE,
    val errorMessage: String? = null,
    val playback: SesiPlaybackSnapshot? = null,
    val participants: List<SesiParticipant> = emptyList(),
    val serverTimeOffsetMs: Long = 0L
) {
    val joinUrl: String
        get() = if (code.isNotBlank()) "https://yonsound.my.id/join/$code" else ""

    fun targetPositionMs(nowLocalMs: Long = System.currentTimeMillis()): Long {
        val snap = playback ?: return 0L
        val raw = if (snap.isPlaying && snap.updatedAtServerMs > 0L) {
            val nowServerMs = nowLocalMs + serverTimeOffsetMs
            val elapsedMs = (nowServerMs - snap.updatedAtServerMs).coerceAtLeast(0L)
            snap.positionMs + elapsedMs
        } else {
            snap.positionMs
        }
        val clampedLow = raw.coerceAtLeast(0L)
        return if (snap.durationMs > 0L) clampedLow.coerceAtMost(snap.durationMs) else clampedLow
    }
}

/**
 * Standalone Listen Together ("Sesi") client using [HttpURLConnection] REST + Firebase RTDB SSE.
 * Zero Firebase SDK dependency and zero `okhttp3` imports to stay isolated from `yonsound-engine`.
 */
internal class SesiClient(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(SesiState())
    val state: StateFlow<SesiState> = _state.asStateFlow()

    var onRemotePlaybackChanged: ((SesiPlaybackSnapshot) -> Unit)? = null
    var onSessionClosed: (() -> Unit)? = null

    @Volatile
    private var memberToken: String = ""

    @Volatile
    private var activeSseConnection: HttpURLConnection? = null

    @Volatile
    private var lastPublishAtMs: Long = 0L

    @Volatile
    private var pendingPublishSnapshot: SesiPlaybackSnapshot? = null

    @Volatile
    private var lastDispatchedPlaybackSignature: String? = null

    private val nodeLock = Any()
    private var rtdbNode: JSONObject = JSONObject()

    private var sseJob: Job? = null
    private var heartbeatJob: Job? = null
    private var publishJob: Job? = null
    private val authEpoch = AtomicLong(0L)

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    suspend fun createSession(
        displayName: String,
        initialPlayback: SesiPlaybackSnapshot?
    ): Result<SesiState> {
        val cleanName = sanitizeDisplayName(displayName)
            .ifBlank { loadDisplayName(context) }
            .ifBlank { "Host" }
        saveDisplayName(context, cleanName)
        val myEpoch = authEpoch.incrementAndGet()
        stopBackgroundJobs()
        _state.update { it.copy(isBusy = true, busyAction = SesiBusyAction.CREATING, errorMessage = null) }

        val shareableInitial = initialPlayback?.takeIf { isShareableVideoId(it.trackId) }
        val payload = JSONObject().apply {
            put("action", "create")
            put("displayName", cleanName)
            if (shareableInitial != null) {
                put("initialPlayback", shareableInitial.toJson())
            }
        }

        return try {
            val response = withContext(Dispatchers.IO) {
                postJson(SESSION_API_BASE, payload)
            }
            if (myEpoch != authEpoch.get()) {
                return Result.failure(CancellationException("Permintaan sesi digantikan"))
            }
            response.fold(
                onSuccess = { http ->
                    if (myEpoch != authEpoch.get()) {
                        return Result.failure(CancellationException("Permintaan sesi digantikan"))
                    }
                    if (http.statusCode !in 200..299) {
                        val message = extractErrorMessage(http.body, "Gagal membuat sesi (HTTP ${http.statusCode})")
                        _state.update { it.copy(isBusy = false, busyAction = SesiBusyAction.NONE, errorMessage = message) }
                        return Result.failure(IllegalStateException(message))
                    }
                    val parsed = parseSessionAuthResponse(
                        body = http.body,
                        requestedCode = null,
                        defaultIsHost = true,
                        fallbackOffsetMs = http.serverTimeOffsetMs()
                    )
                    if (parsed == null) {
                        val message = "Respons server sesi tidak valid"
                        _state.update { it.copy(isBusy = false, busyAction = SesiBusyAction.NONE, errorMessage = message) }
                        return Result.failure(IllegalStateException(message))
                    }
                    activateSession(parsed)
                    Result.success(_state.value)
                },
                onFailure = { error ->
                    if (myEpoch != authEpoch.get()) {
                        return Result.failure(CancellationException("Permintaan sesi digantikan"))
                    }
                    val message = error.message?.takeIf { it.isNotBlank() } ?: "Gagal terhubung ke server Sesi"
                    _state.update { it.copy(isBusy = false, busyAction = SesiBusyAction.NONE, errorMessage = message) }
                    Result.failure(error)
                }
            )
        } catch (ce: CancellationException) {
            if (myEpoch == authEpoch.get()) {
                _state.update { if (!it.isActive) it.copy(isBusy = false, busyAction = SesiBusyAction.NONE) else it }
            }
            throw ce
        }
    }

    suspend fun joinSession(
        rawCode: String,
        displayName: String
    ): Result<SesiState> {
        val code = extractSessionCode(rawCode)
            ?: run {
                val message = "Kode sesi harus 6 karakter atau tautan join yang valid"
                _state.update { it.copy(errorMessage = message) }
                return Result.failure(IllegalArgumentException(message))
            }
        val existing = _state.value
        if (existing.isActive && existing.code == code) {
            return Result.success(existing)
        }
        val cleanName = sanitizeDisplayName(displayName)
            .ifBlank { loadDisplayName(context) }
            .ifBlank { "Pendengar" }
        saveDisplayName(context, cleanName)
        val myEpoch = authEpoch.incrementAndGet()
        stopBackgroundJobs()
        _state.update { it.copy(isBusy = true, busyAction = SesiBusyAction.JOINING, errorMessage = null) }

        val payload = JSONObject().apply {
            put("action", "join")
            put("code", code)
            put("displayName", cleanName)
        }

        return try {
            val response = withContext(Dispatchers.IO) {
                postJson(SESSION_API_BASE, payload)
            }
            if (myEpoch != authEpoch.get()) {
                return Result.failure(CancellationException("Permintaan sesi digantikan"))
            }
            response.fold(
                onSuccess = { http ->
                    if (myEpoch != authEpoch.get()) {
                        return Result.failure(CancellationException("Permintaan sesi digantikan"))
                    }
                    if (http.statusCode !in 200..299) {
                        val message = extractErrorMessage(
                            http.body,
                            if (http.statusCode == 404) {
                                "Sesi tidak ditemukan atau sudah berakhir"
                            } else {
                                "Gagal bergabung ke sesi (HTTP ${http.statusCode})"
                            }
                        )
                        _state.update { it.copy(isBusy = false, busyAction = SesiBusyAction.NONE, errorMessage = message) }
                        return Result.failure(IllegalStateException(message))
                    }
                    val parsed = parseSessionAuthResponse(
                        body = http.body,
                        requestedCode = code,
                        defaultIsHost = false,
                        fallbackOffsetMs = http.serverTimeOffsetMs()
                    )
                    if (parsed == null) {
                        val message = "Respons server sesi tidak valid"
                        _state.update { it.copy(isBusy = false, busyAction = SesiBusyAction.NONE, errorMessage = message) }
                        return Result.failure(IllegalStateException(message))
                    }
                    activateSession(parsed)
                    Result.success(_state.value)
                },
                onFailure = { error ->
                    if (myEpoch != authEpoch.get()) {
                        return Result.failure(CancellationException("Permintaan sesi digantikan"))
                    }
                    val message = error.message?.takeIf { it.isNotBlank() } ?: "Gagal terhubung ke server Sesi"
                    _state.update { it.copy(isBusy = false, busyAction = SesiBusyAction.NONE, errorMessage = message) }
                    Result.failure(error)
                }
            )
        } catch (ce: CancellationException) {
            if (myEpoch == authEpoch.get()) {
                _state.update { if (!it.isActive) it.copy(isBusy = false, busyAction = SesiBusyAction.NONE) else it }
            }
            throw ce
        }
    }

    /** Host-only non-blocking throttled playback publisher. Silently skips local-only tracks. */
    fun publishPlayback(snapshot: SesiPlaybackSnapshot) {
        val current = _state.value
        if (!current.isActive || !current.isHost || memberToken.isBlank()) return
        if (!isShareableVideoId(snapshot.trackId)) return

        val nowServerMs = System.currentTimeMillis() + current.serverTimeOffsetMs
        val normalized = if (snapshot.updatedAtServerMs > 0L) {
            snapshot
        } else {
            snapshot.copy(updatedAtServerMs = nowServerMs)
        }
        pendingPublishSnapshot = normalized
        _state.update { it.copy(playback = normalized) }

        if (publishJob?.isActive == true) return
        publishJob = scope.launch(Dispatchers.IO) {
            while (currentCoroutineContext().isActive) {
                val next = pendingPublishSnapshot ?: break
                val elapsed = System.currentTimeMillis() - lastPublishAtMs
                if (elapsed < MIN_PUBLISH_INTERVAL_MS) {
                    delay(MIN_PUBLISH_INTERVAL_MS - elapsed)
                    continue
                }
                pendingPublishSnapshot = null
                val s = _state.value
                val token = memberToken
                if (!s.isActive || !s.isHost || s.code.isBlank() || token.isBlank()) break

                lastPublishAtMs = System.currentTimeMillis()
                val body = JSONObject().apply {
                    put("action", "playback")
                    put("memberToken", token)
                    put("playback", next.toJson())
                }
                val result = postJson("$SESSION_API_BASE/${Uri.encode(s.code)}", body)
                result.onSuccess { http ->
                    if (http.statusCode == 404 || http.statusCode == 410) {
                        handleSessionClosed(notifyCallback = true)
                        return@launch
                    }
                    updateServerOffsetFromBody(http)
                }
            }
        }
    }

    suspend fun leaveOrCloseSession() {
        authEpoch.incrementAndGet()
        val current = _state.value
        val code = current.code
        val isHost = current.isHost
        val token = memberToken

        stopBackgroundJobs()
        memberToken = ""
        lastDispatchedPlaybackSignature = null
        synchronized(nodeLock) {
            rtdbNode = JSONObject()
        }
        _state.value = SesiState()

        if (code.isNotBlank() && token.isNotBlank()) {
            withContext(Dispatchers.IO) {
                val body = JSONObject().apply {
                    put("action", if (isHost) "close" else "leave")
                    put("memberToken", token)
                    if (current.myParticipantId.isNotBlank()) put("participantId", current.myParticipantId)
                }
                runCatching {
                    postJson("$SESSION_API_BASE/${Uri.encode(code)}", body, connectTimeoutMs = 5_000, readTimeoutMs = 5_000)
                }
            }
        }
    }

    fun release() {
        stopBackgroundJobs()
        memberToken = ""
    }

    private fun activateSession(parsed: ParsedSessionAuth) {
        memberToken = parsed.memberToken
        val initialPlayback = parsed.state.playback
        lastDispatchedPlaybackSignature = initialPlayback?.dispatchSignature()
        synchronized(nodeLock) {
            rtdbNode = parsed.initialNode ?: JSONObject()
        }
        _state.value = parsed.state.copy(
            isActive = true,
            isBusy = false,
            busyAction = SesiBusyAction.NONE,
            errorMessage = null
        )
        startSseListener(parsed.state.code)
        startHeartbeatLoop(parsed.state.code)
        // Immediately sync joining listeners to the host's currently playing track & position.
        if (!parsed.state.isHost && initialPlayback != null) {
            scope.launch(Dispatchers.Main.immediate) {
                onRemotePlaybackChanged?.invoke(initialPlayback)
            }
        }
    }

    private fun stopBackgroundJobs() {
        sseJob?.cancel()
        sseJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        publishJob?.cancel()
        publishJob = null
        pendingPublishSnapshot = null
        runCatching { activeSseConnection?.disconnect() }
        activeSseConnection = null
    }

    private fun startHeartbeatLoop(code: String) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch(Dispatchers.IO) {
            while (currentCoroutineContext().isActive && _state.value.isActive && _state.value.code == code) {
                delay(HEARTBEAT_INTERVAL_MS)
                val token = memberToken
                if (!_state.value.isActive || _state.value.code != code || token.isBlank()) break

                val myId = _state.value.myParticipantId
                val payload = JSONObject().apply {
                    put("action", "heartbeat")
                    put("memberToken", token)
                    if (myId.isNotBlank()) put("participantId", myId)
                }
                val result = postJson("$SESSION_API_BASE/${Uri.encode(code)}", payload)
                result.onSuccess { http ->
                    if (http.statusCode == 404 || http.statusCode == 410) {
                        handleSessionClosed(notifyCallback = true)
                        return@launch
                    }
                    updateServerOffsetFromBody(http)
                }
            }
        }
    }

    private fun startSseListener(code: String) {
        sseJob?.cancel()
        sseJob = scope.launch(Dispatchers.IO) {
            var attempt = 0
            while (currentCoroutineContext().isActive && _state.value.isActive && _state.value.code == code) {
                var conn: HttpURLConnection? = null
                try {
                    val endpoint = "$RTDB_SESSIONS_BASE/${Uri.encode(code)}.json"
                    conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = HTTP_CONNECT_TIMEOUT_MS
                        readTimeout = SSE_READ_TIMEOUT_MS
                        useCaches = false
                        setRequestProperty("Accept", "text/event-stream")
                        setRequestProperty("Cache-Control", "no-cache")
                    }
                    activeSseConnection = conn
                    val statusCode = conn.responseCode
                    if (statusCode == 404) {
                        handleSessionClosed(notifyCallback = true)
                        return@launch
                    }
                    if (statusCode !in 200..299) {
                        _state.update { it.copy(isConnected = false) }
                        throw IllegalStateException("SSE HTTP $statusCode")
                    }

                    attempt = 0
                    _state.update { it.copy(isConnected = true) }

                    BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                        var currentEvent = ""
                        val dataBuffer = StringBuilder()

                        while (currentCoroutineContext().isActive && _state.value.isActive && _state.value.code == code) {
                            val line = reader.readLine() ?: break
                            when {
                                line.startsWith("event:") -> {
                                    currentEvent = line.substringAfter("event:").trim()
                                }
                                line.startsWith("data:") -> {
                                    if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                                    dataBuffer.append(line.substringAfter("data:").trim())
                                }
                                line.isEmpty() -> {
                                    if (currentEvent.isNotEmpty()) {
                                        val shouldStop = processSseEvent(
                                            eventType = currentEvent,
                                            rawData = dataBuffer.toString(),
                                            code = code
                                        )
                                        if (shouldStop) return@launch
                                    }
                                    currentEvent = ""
                                    dataBuffer.setLength(0)
                                }
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    _state.update { if (it.code == code) it.copy(isConnected = false) else it }
                } finally {
                    if (activeSseConnection === conn) {
                        activeSseConnection = null
                    }
                    runCatching { conn?.disconnect() }
                }

                if (!currentCoroutineContext().isActive || !_state.value.isActive || _state.value.code != code) {
                    break
                }
                _state.update { if (it.code == code) it.copy(isConnected = false) else it }
                val waitMs = SSE_BACKOFF_DELAYS_MS[attempt.coerceAtMost(SSE_BACKOFF_DELAYS_MS.lastIndex)]
                attempt++
                delay(waitMs)
            }
        }
    }

    /** Returns true if SSE listener should terminate permanently (session closed/revoked). */
    private fun processSseEvent(eventType: String, rawData: String, code: String): Boolean {
        if (!_state.value.isActive || _state.value.code != code) return true
        when (eventType.lowercase(Locale.ROOT)) {
            "keep-alive" -> return false
            "cancel", "auth_revoked" -> {
                handleSessionClosed(notifyCallback = true)
                return true
            }
            "put", "patch" -> {
                val envelope = runCatching { JSONObject(rawData) }.getOrNull() ?: return false
                val path = envelope.optString("path", "/")
                val dataValue = if (envelope.has("data")) envelope.get("data") else JSONObject.NULL

                val closedByRootDelete = eventType.equals("put", ignoreCase = true) &&
                    path == "/" &&
                    (dataValue == null || dataValue == JSONObject.NULL)
                if (closedByRootDelete) {
                    handleSessionClosed(notifyCallback = true)
                    return true
                }

                val snapshotNode = synchronized(nodeLock) {
                    applyRtdbMutation(
                        root = rtdbNode,
                        path = path,
                        data = dataValue,
                        isPatch = eventType.equals("patch", ignoreCase = true)
                    )
                    runCatching { JSONObject(rtdbNode.toString()) }.getOrDefault(JSONObject())
                }

                if (snapshotNode.optBoolean("closed", false) ||
                    snapshotNode.optString("status").equals("closed", ignoreCase = true)
                ) {
                    handleSessionClosed(notifyCallback = true)
                    return true
                }

                applyNodeToState(snapshotNode)
                return false
            }
            else -> return false
        }
    }

    private fun applyNodeToState(node: JSONObject) {
        val prev = _state.value
        if (!prev.isActive) return

        val hostId = node.optString("hostId").trim().ifBlank { prev.hostId }
        val participants = parseParticipants(node.opt("participants"), hostId)
        val remotePlayback = SesiPlaybackSnapshot.fromJson(node.optJSONObject("playback"))

        _state.update { current ->
            current.copy(
                hostId = hostId,
                participants = if (participants.isNotEmpty() || node.has("participants")) participants else current.participants,
                playback = remotePlayback ?: current.playback,
                isConnected = true
            )
        }

        if (!prev.isHost && remotePlayback != null) {
            val sig = remotePlayback.dispatchSignature()
            if (sig != lastDispatchedPlaybackSignature) {
                lastDispatchedPlaybackSignature = sig
                scope.launch(Dispatchers.Main.immediate) {
                    onRemotePlaybackChanged?.invoke(remotePlayback)
                }
            }
        }
    }

    private fun handleSessionClosed(notifyCallback: Boolean) {
        val wasActive = _state.value.isActive
        stopBackgroundJobs()
        memberToken = ""
        lastDispatchedPlaybackSignature = null
        synchronized(nodeLock) {
            rtdbNode = JSONObject()
        }
        _state.value = SesiState()
        if (wasActive && notifyCallback) {
            scope.launch(Dispatchers.Main.immediate) {
                onSessionClosed?.invoke()
            }
        }
    }

    private fun updateServerOffsetFromBody(http: HttpResponse) {
        val newOffset = http.serverTimeOffsetMs() ?: return
        _state.update { it.copy(serverTimeOffsetMs = newOffset) }
    }

    private fun postJson(
        url: String,
        body: JSONObject,
        connectTimeoutMs: Int = HTTP_CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = HTTP_READ_TIMEOUT_MS
    ): Result<HttpResponse> = try {
        val payloadBytes = body.toString().toByteArray(StandardCharsets.UTF_8)
        val reqSentMs = System.currentTimeMillis()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setFixedLengthStreamingMode(payloadBytes.size)
        }
        try {
            conn.outputStream.use { it.write(payloadBytes) }
            val statusCode = conn.responseCode
            val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            val respReceivedMs = System.currentTimeMillis()
            Result.success(
                HttpResponse(
                    statusCode = statusCode,
                    body = text,
                    reqSentMs = reqSentMs,
                    respReceivedMs = respReceivedMs
                )
            )
        } finally {
            runCatching { conn.disconnect() }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private data class HttpResponse(
        val statusCode: Int,
        val body: String,
        val reqSentMs: Long,
        val respReceivedMs: Long
    ) {
        fun serverTimeOffsetMs(): Long? {
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val serverMs = extractServerTimeMs(json) ?: return null
            val midLocalMs = (reqSentMs + respReceivedMs) / 2L
            return serverMs - midLocalMs
        }
    }

    private data class ParsedSessionAuth(
        val state: SesiState,
        val memberToken: String,
        val initialNode: JSONObject?
    )

    private fun parseSessionAuthResponse(
        body: String,
        requestedCode: String?,
        defaultIsHost: Boolean,
        fallbackOffsetMs: Long?
    ): ParsedSessionAuth? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val sessionObj = root.optJSONObject("session")
        val code = (root.optString("code")
            .ifBlank { sessionObj?.optString("code").orEmpty() }
            .ifBlank { requestedCode.orEmpty() })
            .trim()
            .uppercase(Locale.ROOT)
        if (code.isBlank()) return null

        val token = root.optString("memberToken")
            .ifBlank { root.optString("token") }
            .trim()
        if (token.isBlank()) return null
        val myParticipantId = root.optString("participantId")
            .ifBlank { root.optString("memberId") }
            .ifBlank { root.optString("id") }
            .trim()
        val hostId = sessionObj?.optString("hostId")
            ?.takeIf { it.isNotBlank() }
            ?: root.optString("hostId").trim()
        val isHost = when {
            root.has("isHost") -> root.optBoolean("isHost", defaultIsHost)
            hostId.isNotBlank() && myParticipantId.isNotBlank() -> hostId == myParticipantId
            else -> defaultIsHost
        }

        val playback = SesiPlaybackSnapshot.fromJson(
            sessionObj?.optJSONObject("playback") ?: root.optJSONObject("playback")
        )
        val participantsSource = sessionObj?.opt("participants") ?: root.opt("participants")
        val participants = parseParticipants(participantsSource, hostId)
        val offsetMs = fallbackOffsetMs ?: 0L

        return ParsedSessionAuth(
            state = SesiState(
                code = code,
                isActive = true,
                isHost = isHost,
                myParticipantId = myParticipantId,
                hostId = hostId,
                isConnected = false,
                isBusy = false,
                errorMessage = null,
                playback = playback,
                participants = participants,
                serverTimeOffsetMs = offsetMs
            ),
            memberToken = token,
            initialNode = sessionObj
        )
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return fallback
        val msg = json.optString("error").ifBlank { json.optString("message") }.trim()
        return msg.ifBlank { fallback }
    }
}

private fun SesiPlaybackSnapshot.dispatchSignature(): String =
    "$trackId|$isPlaying|$positionMs|$updatedAtServerMs"

private fun extractServerTimeMs(root: JSONObject): Long? {
    val sessionObj = root.optJSONObject("session")
    val candidates = listOf(
        root.optLong("serverTimeMs", 0L),
        root.optLong("serverTime", 0L),
        root.optLong("nowMs", 0L),
        sessionObj?.optLong("serverTimeMs", 0L) ?: 0L,
        sessionObj?.optLong("updatedAtServerMs", 0L) ?: 0L
    )
    return candidates.firstOrNull { it > 1_000_000_000_000L }
}

private fun parseParticipants(raw: Any?, hostId: String): List<SesiParticipant> {
    val list = mutableListOf<SesiParticipant>()
    when (raw) {
        is JSONObject -> {
            val keys = raw.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = raw.optJSONObject(id) ?: continue
                val name = obj.optString("displayName")
                    .ifBlank { obj.optString("name") }
                    .trim()
                    .ifBlank { "Pendengar" }
                val isHost = obj.optBoolean("isHost", id == hostId)
                val lastSeenMs = obj.optLong("lastSeenMs", obj.optLong("lastSeen", 0L))
                list += SesiParticipant(
                    id = id,
                    name = name,
                    isHost = isHost,
                    lastSeenMs = lastSeenMs
                )
            }
        }
        is JSONArray -> {
            for (i in 0 until raw.length()) {
                val obj = raw.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { obj.optString("participantId") }.trim()
                if (id.isBlank()) continue
                val name = obj.optString("displayName")
                    .ifBlank { obj.optString("name") }
                    .trim()
                    .ifBlank { "Pendengar" }
                val isHost = obj.optBoolean("isHost", id == hostId)
                val lastSeenMs = obj.optLong("lastSeenMs", obj.optLong("lastSeen", 0L))
                list += SesiParticipant(
                    id = id,
                    name = name,
                    isHost = isHost,
                    lastSeenMs = lastSeenMs
                )
            }
        }
    }
    return list.sortedWith(compareByDescending<SesiParticipant> { it.isHost }.thenBy { it.name.lowercase(Locale.ROOT) })
}

private fun applyRtdbMutation(
    root: JSONObject,
    path: String,
    data: Any?,
    isPatch: Boolean
) {
    val segments = path.split('/').filter { it.isNotBlank() }
    if (segments.isEmpty()) {
        if (isPatch) {
            if (data is JSONObject) mergeInto(root, data)
        } else {
            val existingKeys = root.keys().asSequence().toList()
            existingKeys.forEach { root.remove(it) }
            if (data is JSONObject) mergeInto(root, data)
        }
        return
    }

    var cursor = root
    for (i in 0 until segments.lastIndex) {
        val seg = segments[i]
        val next = cursor.optJSONObject(seg) ?: JSONObject().also { cursor.put(seg, it) }
        cursor = next
    }
    val leaf = segments.last()
    if (isPatch && data is JSONObject) {
        val target = cursor.optJSONObject(leaf) ?: JSONObject().also { cursor.put(leaf, it) }
        mergeInto(target, data)
    } else if (data == null || data == JSONObject.NULL) {
        cursor.remove(leaf)
    } else {
        cursor.put(leaf, data)
    }
}

private fun mergeInto(target: JSONObject, delta: JSONObject) {
    val keys = delta.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val value = delta.get(key)
        if (value == null || value == JSONObject.NULL) {
            target.remove(key)
        } else {
            target.put(key, value)
        }
    }
}
