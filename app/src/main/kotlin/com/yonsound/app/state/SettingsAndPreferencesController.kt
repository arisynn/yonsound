package com.yonsound.app.state

import com.yonsound.app.YonsoundWidgetProvider
import com.yonsound.app.ui.settings.ProxySettings
import com.yonsound.app.ui.settings.ProxySettingsStore
import com.yonsound.app.ui.settings.StreamingSettings
import com.yonsound.app.ui.settings.StreamingSettingsStore
import com.yonsound.app.ui.settings.formatYonsoundStreamLabel
import com.yonsound.app.ui.settings.sanitizeAudioCacheLimitMb
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.resolveIsIndonesian
import com.yonsound.engine.api.AudioCacheStats
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.StreamRouteOption
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.YonsoundEngine
import com.yonsound.engine.api.YouTubeClientConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val ROUTE_PROBE_FRESHNESS_MS = 120_000L

/**
 * Manages UI appearance preferences (theme, font, AOD, language), encrypted proxy config,
 * streaming/route-picker diagnostics settings, and safe 3-bucket cache inspection/clearing
 * for [PlayerViewModel].
 */
internal class SettingsAndPreferencesController(
    private val engine: YonsoundEngine,
    private val scope: CoroutineScope,
    initialThemeMode: ThemeMode,
    private val onPersistThemeMode: (ThemeMode) -> Unit,
    initialFontPreference: FontPreference,
    private val onPersistFontPreference: (FontPreference) -> Unit,
    initialAodEnabled: Boolean,
    private val onPersistAodEnabled: (Boolean) -> Unit,
    initialAppLanguage: AppLanguage,
    private val onPersistAppLanguage: (AppLanguage) -> Unit,
    private val proxyStore: ProxySettingsStore?,
    private val streamingStore: StreamingSettingsStore?,
    private val emitMessage: suspend (String) -> Unit,
    private val tryEmitMessage: (String) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _themeMode = MutableStateFlow(initialThemeMode)
    val themeMode = _themeMode.asStateFlow()

    private val _fontPreference = MutableStateFlow(initialFontPreference)
    val fontPreference = _fontPreference.asStateFlow()

    private val _aodEnabled = MutableStateFlow(initialAodEnabled)
    val aodEnabled = _aodEnabled.asStateFlow()

    private val _appLanguage = MutableStateFlow(initialAppLanguage)
    val appLanguage = _appLanguage.asStateFlow()

    private val _proxySettings = MutableStateFlow(ProxySettings())
    val proxySettings = _proxySettings.asStateFlow()
    private val _proxySettingsBusy = MutableStateFlow(proxyStore != null)
    val proxySettingsBusy = _proxySettingsBusy.asStateFlow()

    private val _streamingSettings = MutableStateFlow(StreamingSettings())
    val streamingSettings = _streamingSettings.asStateFlow()
    private val _streamingMetrics = MutableStateFlow(EngineMetricsSnapshot())
    val streamingMetrics = _streamingMetrics.asStateFlow()
    private val _streamSourceHealth = MutableStateFlow<List<StreamSourceHealth>>(emptyList())
    val streamSourceHealth = _streamSourceHealth.asStateFlow()

    private val _streamRouteOptions = MutableStateFlow<List<StreamRouteOption>>(emptyList())
    val streamRouteOptions = _streamRouteOptions.asStateFlow()
    private val _isProbingStreamRoutes = MutableStateFlow(false)
    val isProbingStreamRoutes = _isProbingStreamRoutes.asStateFlow()
    private var lastRouteProbeEpochMs: Long = 0L
    private var routeProbeJob: Job? = null

    private val _cacheBreakdown = MutableStateFlow(CacheBreakdown())
    val cacheBreakdown = _cacheBreakdown.asStateFlow()
    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes = _cacheSizeBytes.asStateFlow()

    init {
        scope.launch {
            combine(
                engine.flags
                    .map { Triple(it.routeHealth.lastSuccessfulClient, it.routeHealth.lastStreamUsedProxy, it.routeHealth.identityStage) }
                    .distinctUntilChanged(),
                engine.playbackState
                    .map { it.currentTrack?.id }
                    .distinctUntilChanged()
            ) { _, trackId -> trackId }
                .drop(1)
                .collect { trackId ->
                    val updated = runCatching { engine.getAvailableStreamRoutes(trackId) }
                        .getOrDefault(emptyList())
                    if (updated.isNotEmpty()) {
                        _streamRouteOptions.value = updated
                    }
                    refreshStreamingStatus()
                }
        }
    }

    fun s(id: String, en: String): String =
        if (resolveIsIndonesian(_appLanguage.value)) id else en

    suspend fun loadPersistedSettings() {
        val currentStreamingStore = streamingStore
        if (currentStreamingStore != null) {
            runCatching {
                val loaded = withContext(ioDispatcher) { currentStreamingStore.load() }
                _streamingSettings.value = loaded
                applyStreamingSettings(loaded)
            }
        } else {
            runCatching {
                engine.setSabrFallbackEnabled(_streamingSettings.value.enableSabrFallback)
                engine.setAudioCacheLimitBytes(_streamingSettings.value.audioCacheLimitBytes)
            }
        }
        if (proxyStore != null) {
            try {
                _proxySettings.value = withContext(ioDispatcher) {
                    proxyStore.load().also(::applyProxySettings)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage("Setelan proxy gagal dimuat.")
            } finally {
                _proxySettingsBusy.value = false
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        onPersistThemeMode(mode)
    }

    fun setFontPreference(preference: FontPreference) {
        _fontPreference.value = preference
        onPersistFontPreference(preference)
        tryEmitMessage("Font diubah ke ${preference.label}.")
    }

    fun setAodEnabled(enabled: Boolean) {
        _aodEnabled.value = enabled
        onPersistAodEnabled(enabled)
        tryEmitMessage(
            if (enabled) s("Layar Tetap Aktif menyala", "Always-On Display on")
            else s("Layar Tetap Aktif mati", "Always-On Display off")
        )
    }

    fun setAppLanguage(language: AppLanguage) {
        _appLanguage.value = language
        onPersistAppLanguage(language)
        val label = when (language) {
            AppLanguage.SYSTEM -> s("Ikuti sistem", "Follow system")
            AppLanguage.INDONESIAN -> "Bahasa Indonesia"
            AppLanguage.ENGLISH -> "English"
        }
        tryEmitMessage(s("Bahasa: $label", "Language: $label"))
    }

    fun updateProxySettings(settings: ProxySettings, onSaved: () -> Unit) {
        val store = proxyStore ?: return
        if (_proxySettingsBusy.value) return
        if (settings == _proxySettings.value) {
            onSaved()
            return
        }
        _proxySettingsBusy.value = true
        scope.launch {
            try {
                withContext(ioDispatcher) {
                    store.save(settings)
                    applyProxySettings(settings)
                }
                _proxySettings.value = settings
                lastRouteProbeEpochMs = 0L
                onSaved()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage("Setelan proxy gagal disimpan.")
            } finally {
                _proxySettingsBusy.value = false
            }
        }
    }

    private fun applyProxySettings(settings: ProxySettings) {
        engine.setIdentityConfig(
            IdentityConfig(proxies = if (settings.enabled) settings.endpoints else emptyList())
        )
    }

    fun refreshStreamingStatus() {
        _streamingMetrics.value = engine.getEngineMetrics()
        _streamSourceHealth.value = engine.getStreamSourceHealth()
    }

    fun loadStreamRoutes(forceProbe: Boolean = false) {
        val trackId = engine.playbackState.value.currentTrack?.id
        val immediate = runCatching { engine.getAvailableStreamRoutes(trackId) }.getOrDefault(emptyList())
        if (immediate.isNotEmpty() || _streamRouteOptions.value.isEmpty()) {
            _streamRouteOptions.value = immediate
        }
        val now = System.currentTimeMillis()
        val isStale = lastRouteProbeEpochMs == 0L || (now - lastRouteProbeEpochMs) > ROUTE_PROBE_FRESHNESS_MS
        if (!forceProbe && immediate.isNotEmpty() && !isStale) return
        if (routeProbeJob?.isActive == true && !forceProbe) return
        routeProbeJob?.cancel()
        routeProbeJob = scope.launch {
            _isProbingStreamRoutes.value = true
            try {
                val refreshed = engine.probeAndRefreshStreamRoutes(trackId)
                _streamRouteOptions.value = refreshed
                lastRouteProbeEpochMs = System.currentTimeMillis()
                refreshStreamingStatus()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep existing route options if live probe fails.
            } finally {
                _isProbingStreamRoutes.value = false
            }
        }
    }

    fun selectStreamRoute(clientId: String) {
        val cleanId = clientId.trim()
        if (cleanId.isEmpty()) return
        engine.selectStreamRoute(cleanId)
        val trackId = engine.playbackState.value.currentTrack?.id
        val fromEngine = runCatching { engine.getAvailableStreamRoutes(trackId) }.getOrDefault(emptyList())
        val baseList = fromEngine.ifEmpty { _streamRouteOptions.value }
        if (baseList.isNotEmpty()) {
            val engineMarkedActive = baseList.any {
                it.clientId.equals(cleanId, ignoreCase = true) && it.isActive
            }
            _streamRouteOptions.value = if (engineMarkedActive) {
                baseList
            } else {
                baseList.map { opt ->
                    opt.copy(isActive = opt.clientId.equals(cleanId, ignoreCase = true))
                }
            }
        }
        refreshStreamingStatus()
        val branded = formatYonsoundStreamLabel(cleanId)
        tryEmitMessage(s("Memindahkan ke jalur $branded…", "Switching to $branded…"))
    }

    fun resetStreamingRoutes() {
        engine.resetStreamingRoutes()
        refreshStreamingStatus()
        routeProbeJob?.cancel()
        routeProbeJob = scope.launch {
            _isProbingStreamRoutes.value = true
            try {
                val trackId = engine.playbackState.value.currentTrack?.id
                val refreshed = engine.probeAndRefreshStreamRoutes(trackId)
                _streamRouteOptions.value = refreshed
                lastRouteProbeEpochMs = System.currentTimeMillis()
                refreshStreamingStatus()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Ignore transient probe errors during manual refresh.
            } finally {
                _isProbingStreamRoutes.value = false
            }
            emitMessage(s("Jalur streaming disegarkan", "Streaming routes refreshed"))
        }
    }

    fun invalidateRouteProbeFreshness() {
        lastRouteProbeEpochMs = 0L
    }

    fun updateStreamingSettings(settings: StreamingSettings) {
        val sanitized = settings.copy(
            audioCacheLimitMb = sanitizeAudioCacheLimitMb(settings.audioCacheLimitMb)
        )
        _streamingSettings.value = sanitized
        scope.launch {
            withContext(ioDispatcher) {
                streamingStore?.save(sanitized)
                applyStreamingSettings(sanitized)
            }
            refreshStreamingStatus()
            emitMessage(s("Setelan streaming disimpan", "Streaming settings saved"))
        }
    }

    fun setAudioCacheLimitMb(mb: Int) {
        val sanitizedMb = sanitizeAudioCacheLimitMb(mb)
        val updated = _streamingSettings.value.copy(audioCacheLimitMb = sanitizedMb)
        _streamingSettings.value = updated
        scope.launch {
            withContext(ioDispatcher) {
                streamingStore?.save(updated)
                engine.setAudioCacheLimitBytes(updated.audioCacheLimitBytes)
            }
            emitMessage(
                if (sanitizedMb <= 0) {
                    s("Cache audio dimatikan", "Audio cache turned off")
                } else {
                    s("Batas cache audio: $sanitizedMb MB", "Audio cache limit: $sanitizedMb MB")
                }
            )
        }
    }

    fun buildSafeDiagnosticsSummary(): String {
        refreshStreamingStatus()
        val m = _streamingMetrics.value
        val sources = _streamSourceHealth.value
        val route = engine.flags.value.routeHealth
        return buildString {
            appendLine("YonSound Streaming Diagnostics (No PII)")
            appendLine("stage=${route.identityStage} proxyPool=${route.proxyPoolSize} lastClient=${route.lastSuccessfulClient ?: "none"} session=${route.session}")
            appendLine("escalations=${m.escalationCount} parserDrops=${m.parserDropCount}")
            sources.forEach { s ->
                appendLine("source=${s.sourceId} enabled=${s.enabled} open=${s.circuitOpen} ok=${s.successCount} fail=${s.failureCount}")
            }
            m.clients.forEach { (k, c) ->
                appendLine("client=$k ok=${c.successCount} fail=${c.failureCount} skip=${c.circuitSkipCount} avg=${c.avgLatencyMs}ms p95=${c.p95LatencyMs}ms reasons=${c.failuresByReason}")
            }
        }.trim()
    }

    private fun applyStreamingSettings(settings: StreamingSettings) {
        engine.setYouTubeClientConfig(
            YouTubeClientConfig(
                primarySourceEnabled = true,
                secondarySourceUrls = settings.secondarySourceUrls,
                rotationEnabled = settings.rotationEnabled,
                enableSabrFallback = settings.enableSabrFallback
            )
        )
        engine.setSabrFallbackEnabled(settings.enableSabrFallback)
        engine.setAudioCacheLimitBytes(settings.audioCacheLimitBytes)
    }

    fun refreshCacheSize(cacheDir: File) {
        scope.launch {
            val breakdown = withContext(ioDispatcher) { computeCacheBreakdown(cacheDir) }
            _cacheBreakdown.value = breakdown
            _cacheSizeBytes.value = breakdown.totalBytes
        }
    }

    /**
     * Clears temporary caches safely via official APIs:
     * - Media3 SimpleCache & OkHttp `http_api` cache via [YonsoundEngine.clearEngineCaches]
     * - Coil disk + memory cache via [onClearImageMemoryCache]
     * - App-owned widget/share artwork temp directories
     * NEVER deletes `cacheDir/audio_stream` directly or `cacheDir/player-cipher/`.
     */
    fun clearTemporaryCache(cacheDir: File, onClearImageMemoryCache: () -> Unit = {}) {
        scope.launch {
            withContext(ioDispatcher) {
                runCatching { engine.clearEngineCaches() }
                runCatching { onClearImageMemoryCache() }
                runCatching { YonsoundWidgetProvider.clearArtworkMemoryCache() }
                SAFE_TEMP_CACHE_DIRS.forEach { dirName ->
                    runCatching {
                        val dir = File(cacheDir, dirName)
                        if (dir.exists()) dir.deleteRecursively()
                    }
                }
            }
            val updated = withContext(ioDispatcher) { computeCacheBreakdown(cacheDir) }
            _cacheBreakdown.value = updated
            _cacheSizeBytes.value = updated.totalBytes
            emitMessage(s("Cache sementara dibersihkan", "Temporary cache cleared"))
        }
    }

    private fun computeCacheBreakdown(cacheDir: File): CacheBreakdown {
        val stats = runCatching { engine.getEngineCacheStats() }.getOrDefault(AudioCacheStats())
        val audioDir = File(cacheDir, AUDIO_STREAM_CACHE_DIR)
        val audioBytes = if (stats.audioCacheBytes > 0L) {
            stats.audioCacheBytes
        } else {
            computeDirectorySizeBytes(audioDir)
        }

        val artworkBytes = ARTWORK_CACHE_DIRS.sumOf { dirName ->
            computeDirectorySizeBytes(File(cacheDir, dirName))
        }

        val httpDir = File(cacheDir, HTTP_API_CACHE_DIR)
        val httpBytes = if (stats.httpCacheBytes > 0L) {
            stats.httpCacheBytes
        } else {
            computeDirectorySizeBytes(httpDir)
        }

        val managedNames = setOf(
            AUDIO_STREAM_CACHE_DIR,
            HTTP_API_CACHE_DIR,
            PLAYER_CIPHER_CACHE_DIR
        ) + ARTWORK_CACHE_DIRS
        val extraTempBytes = cacheDir.listFiles()
            ?.filter { it.name !in managedNames }
            ?.sumOf { child ->
                if (child.isDirectory) computeDirectorySizeBytes(child) else child.length()
            }
            ?: 0L

        return CacheBreakdown(
            audioBytes = audioBytes.coerceAtLeast(0L),
            artworkBytes = artworkBytes.coerceAtLeast(0L),
            otherBytes = (httpBytes + extraTempBytes).coerceAtLeast(0L)
        )
    }

    private fun computeDirectorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    private companion object {
        const val AUDIO_STREAM_CACHE_DIR = "audio_stream"
        const val HTTP_API_CACHE_DIR = "http_api"
        const val PLAYER_CIPHER_CACHE_DIR = "player-cipher"
        val ARTWORK_CACHE_DIRS = setOf("coil_art", "widget_art", "local_artwork")
        val SAFE_TEMP_CACHE_DIRS = listOf("widget_art", "shared_lyrics", "shared_rewind", "image_cache")
    }
}
