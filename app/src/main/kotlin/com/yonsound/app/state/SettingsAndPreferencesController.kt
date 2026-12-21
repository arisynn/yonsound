package com.yonsound.app.state

import com.yonsound.app.ui.settings.ProxySettings
import com.yonsound.app.ui.settings.ProxySettingsStore
import com.yonsound.app.ui.settings.StreamingSettings
import com.yonsound.app.ui.settings.StreamingSettingsStore
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.resolveIsIndonesian
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.YonsoundEngine
import com.yonsound.engine.api.YouTubeClientConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Manages UI appearance preferences (theme, font, AOD, language), encrypted proxy config,
 * streaming/diagnostics settings, and temporary cache inspection/clearing for [PlayerViewModel].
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
    private val tryEmitMessage: (String) -> Unit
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

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes = _cacheSizeBytes.asStateFlow()

    fun s(id: String, en: String): String =
        if (resolveIsIndonesian(_appLanguage.value)) id else en

    suspend fun loadPersistedSettings() {
        val currentStreamingStore = streamingStore
        if (currentStreamingStore != null) {
            runCatching {
                val loaded = withContext(Dispatchers.IO) { currentStreamingStore.load() }
                _streamingSettings.value = loaded
                applyStreamingSettings(loaded)
            }
        }
        if (proxyStore != null) {
            try {
                _proxySettings.value = withContext(Dispatchers.IO) {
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
                withContext(Dispatchers.IO) {
                    store.save(settings)
                    applyProxySettings(settings)
                }
                _proxySettings.value = settings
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

    fun resetStreamingRoutes() {
        engine.resetStreamingRoutes()
        refreshStreamingStatus()
        scope.launch {
            emitMessage(s("Jalur streaming disegarkan", "Streaming routes refreshed"))
        }
    }

    fun updateStreamingSettings(settings: StreamingSettings) {
        _streamingSettings.value = settings
        scope.launch {
            withContext(Dispatchers.IO) {
                streamingStore?.save(settings)
                applyStreamingSettings(settings)
            }
            refreshStreamingStatus()
            emitMessage(s("Setelan streaming disimpan", "Streaming settings saved"))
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
                rotationEnabled = settings.rotationEnabled
            )
        )
    }

    fun refreshCacheSize(cacheDir: File) {
        scope.launch {
            val total = withContext(Dispatchers.IO) { computeDirectorySizeBytes(cacheDir) }
            _cacheSizeBytes.value = total
        }
    }

    fun clearTemporaryCache(cacheDir: File, onClearImageMemoryCache: () -> Unit = {}) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    cacheDir.listFiles()?.forEach { child ->
                        child.deleteRecursively()
                    }
                }
            }
            runCatching { onClearImageMemoryCache() }
            val updated = withContext(Dispatchers.IO) { computeDirectorySizeBytes(cacheDir) }
            _cacheSizeBytes.value = updated
            emitMessage(s("Cache sementara dibersihkan", "Temporary cache cleared"))
        }
    }

    private fun computeDirectorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }
}
