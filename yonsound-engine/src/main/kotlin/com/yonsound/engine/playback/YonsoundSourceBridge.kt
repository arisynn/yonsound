package com.yonsound.engine.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.media3.session.SessionCommand
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.NoOpPoTokenProvider
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.PoTokenProvider
import com.yonsound.engine.api.PoTokenResult
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.catalog.YonsoundCatalogGateway
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.IdentityRotator
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.streaming.LocalFallbackStreamSource
import com.yonsound.engine.streaming.SecondaryInstanceStreamSource
import com.yonsound.engine.streaming.StreamSourceChain
import com.yonsound.engine.streaming.YonsoundStreamCache
import com.yonsound.engine.streaming.YonsoundStreamCoordinator
import com.yonsound.engine.streaming.YonsoundStreamResolver
import java.io.File

/** Shares the source and active resolution state with the playback service. */
object YonsoundSourceBridge {
    internal const val SCHEME = "yonsound"
    internal const val HOST_TRACK = "track"
    internal const val SKIP_SILENCE_ACTION = "com.yonsound.engine.SKIP_SILENCE"
    internal const val SKIP_SILENCE_ENABLED = "enabled"
    internal const val SET_NORMALIZE_AUDIO_ACTION = "com.yonsound.engine.SET_NORMALIZE_AUDIO"
    internal const val NORMALIZE_AUDIO_ENABLED = "enabled"
    internal const val SET_EQ_ACTION = "com.yonsound.engine.SET_EQ"
    internal const val EQ_BANDS_MB = "eq_bands_mb"
    internal const val SET_PREFERRED_AUDIO_DEVICE_ACTION = "com.yonsound.engine.SET_PREFERRED_AUDIO_DEVICE"
    internal const val PREFERRED_AUDIO_DEVICE_ID = "preferred_audio_device_id"
    internal const val PREFERRED_AUDIO_DEVICE_APPLIED = "preferred_audio_device_applied"
    internal const val SET_VOLUME_FACTORS_ACTION = "com.yonsound.engine.SET_VOLUME_FACTORS"
    internal const val VOLUME_SLEEP_FADE_FACTOR = "sleep_fade_factor"
    internal const val VOLUME_CROSSFADE_FACTOR = "crossfade_factor"
    internal const val AUDIO_DEVICE_UNSET = -1
    internal const val AUDIO_DEVICE_BUILTIN_SPEAKER = -2
    const val WIDGET_STATE_BROADCAST = "com.yonsound.app.WIDGET_STATE_CHANGED"
    const val WIDGET_ACTION_PLAY_PAUSE = "com.yonsound.engine.WIDGET_PLAY_PAUSE"
    const val WIDGET_ACTION_NEXT = "com.yonsound.engine.WIDGET_NEXT"
    const val WIDGET_ACTION_PREV = "com.yonsound.engine.WIDGET_PREV"
    const val WIDGET_ACTION_TOGGLE_LIKE = "com.yonsound.engine.WIDGET_TOGGLE_LIKE"

    /**
     * True while [YonsoundMediaService] has active background playback (playing/buffering with
     * `playWhenReady == true`), allowing the UI to skip the cold-start splash animation on relaunch.
     */
    @Volatile
    var isPlaybackActiveInBackground: Boolean = false

    @Volatile
    private var sessionSupplier: () -> YonsoundSession? = { null }

    /** Satu rotator untuk resolve (extractor) dan pemutaran (data source), supaya jalurnya sama. */
    internal val identities by lazy { IdentityRotator() }

    @Volatile
    private var cipherCacheDir: File? = null

    @Volatile
    private var localTrackUriSupplier: (String) -> String? = { null }

    @Volatile
    private var offlineDownloadSupplier: (String) -> OfflineDownloadEntry? = { null }

    @Volatile
    private var meteredNetworkSupplier: () -> Boolean = { false }

    @Volatile
    private var networkAvailableSupplier: () -> Boolean = { true }

    internal fun isNetworkAvailable(): Boolean =
        runCatching { networkAvailableSupplier() }.getOrDefault(true)

    internal fun setNetworkAvailableSupplierForTest(supplier: () -> Boolean) {
        networkAvailableSupplier = supplier
    }

    @Volatile
    private var sabrFallbackEnabledFlag: Boolean = false

    @Volatile
    private var poTokenProviderRef: PoTokenProvider = NoOpPoTokenProvider

    @Volatile
    private var consentPoToken: PoTokenResult? = null

    @Volatile
    private var consentVisitorData: String? = null

    private val effectivePoTokenProvider = object : PoTokenProvider {
        override suspend fun getToken(videoId: String, visitorData: String?): PoTokenResult? {
            val override = consentPoToken
            if (override != null) {
                val now = System.currentTimeMillis()
                if (override.expiresAtEpochMs <= 0L || override.expiresAtEpochMs > now) {
                    return override
                }
                consentPoToken = null
            }
            return poTokenProviderRef.getToken(videoId, visitorData)
        }

        override fun invalidate() {
            consentPoToken = null
            poTokenProviderRef.invalidate()
        }
    }

    internal fun setSabrFallbackEnabled(enabled: Boolean) {
        sabrFallbackEnabledFlag = enabled
    }

    internal fun isSabrFallbackEnabled(): Boolean =
        sabrFallbackEnabledFlag || ClientProfileConfigs.current.enableSabrFallback

    internal fun setPoTokenProvider(provider: PoTokenProvider) {
        poTokenProviderRef = provider
    }

    internal fun getPoTokenProvider(): PoTokenProvider =
        if (consentPoToken != null) effectivePoTokenProvider else poTokenProviderRef

    internal fun applyVerificationConsent(poToken: PoTokenResult?, visitorData: String?) {
        if (poToken != null) {
            consentPoToken = poToken
        }
        if (!visitorData.isNullOrBlank()) {
            consentVisitorData = visitorData.trim()
        }
    }

    internal fun resolveVisitorData(): String? =
        consentVisitorData?.takeIf { it.isNotBlank() } ?: VisitorDataStore.get()

    internal fun selectStreamRoute(trackId: String?, clientId: String) {
        streamCoordinator.selectStreamRoute(trackId, clientId)
        if (!trackId.isNullOrBlank()) {
            YonsoundAudioCache.evictTrack(trackId)
        }
    }

    internal fun markSabrProtectionRequired(trackId: String, sourceClient: String) {
        streamCoordinator.markSabrProtectionRequired(trackId, sourceClient)
    }

    internal fun initializeContext(appContext: Context) {
        val ctx = appContext.applicationContext
        configureCacheDir(ctx.cacheDir)
        YonsoundAudioCache.init(ctx)
        val cm = runCatching { ctx.getSystemService(ConnectivityManager::class.java) }.getOrNull()
        meteredNetworkSupplier = {
            runCatching { cm?.activeNetwork != null && cm.isActiveNetworkMetered }.getOrDefault(false)
        }
        networkAvailableSupplier = {
            runCatching {
                val active = cm?.activeNetwork ?: return@runCatching false
                val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }.getOrDefault(true)
        }
    }

    internal fun configureCacheDir(cacheDir: File) {
        if (cipherCacheDir == null) {
            cipherCacheDir = File(cacheDir, "player-cipher")
        }
        YonsoundHttp.configureCacheDir(cacheDir)
    }

    internal fun setLocalTrackUriResolver(resolver: (String) -> String?) {
        localTrackUriSupplier = resolver
    }

    internal fun setOfflineDownloadResolver(resolver: (String) -> OfflineDownloadEntry?) {
        offlineDownloadSupplier = resolver
    }

    internal fun resolveOfflineDownload(trackId: String): OfflineDownloadEntry? =
        runCatching { offlineDownloadSupplier(trackId) }.getOrNull()

    internal fun resolveOfflineDownloadUri(trackId: String): String? {
        val entry = resolveOfflineDownload(trackId) ?: return null
        if (entry.status != OfflineDownloadStatus.COMPLETED) return null
        val path = entry.filePath.trim()
        if (path.isEmpty()) return null
        val file = File(path)
        val onMain = runCatching {
            val main = android.os.Looper.getMainLooper()
            main != null && android.os.Looper.myLooper() == main
        }.getOrDefault(false)
        if (!onMain && (!file.isFile || file.length() <= 0L)) return null
        return file.toURI().toString()
    }

    internal val playerCipher: YonsoundPlayerCipher by lazy {
        YonsoundPlayerCipher(cacheDir = cipherCacheDir)
    }

    internal val streamSourceChain: StreamSourceChain by lazy {
        StreamSourceChain(
            secondarySources = listOf(SecondaryInstanceStreamSource()),
            localFallback = LocalFallbackStreamSource(
                localUriProvider = { trackId -> localTrackUriSupplier(trackId) },
                offlineDownloadProvider = { trackId -> offlineDownloadSupplier(trackId) }
            )
        )
    }

    internal val streamResolver: YonsoundStreamResolver by lazy {
        YonsoundStreamResolver(
            cipher = playerCipher,
            visitorData = ::resolveVisitorData,
            identities = identities,
            onResponseCookies = ::absorbAccountCookies,
            onAuthRejected = { accountRejectedSink() },
            isMeteredNetwork = { meteredNetworkSupplier() },
            poTokenProvider = ::getPoTokenProvider,
            sabrFallbackEnabled = ::isSabrFallbackEnabled
        )
    }

    internal val streamCoordinator: YonsoundStreamCoordinator by lazy {
        YonsoundStreamCoordinator(
            identities = identities,
            cache = YonsoundStreamCache(),
            sessionProvider = { sessionSupplier() },
            onAccountCookies = ::absorbAccountCookies,
            onAccountRejected = { accountRejectedSink() },
            resolver = streamResolver,
            sourceChain = streamSourceChain,
            sabrFallbackEnabled = ::isSabrFallbackEnabled,
            isNetworkAvailable = ::isNetworkAvailable
        )
    }

    internal val provider by lazy {
        YonsoundCatalogGateway(
            identities = identities,
            sessionProvider = { sessionSupplier() },
            onAccountCookies = ::absorbAccountCookies,
            onAccountRejected = { accountRejectedSink() },
            streamResolver = streamResolver,
            sourceChain = streamSourceChain,
            streamCoordinator = streamCoordinator
        )
    }

    internal fun setSessionProvider(supplier: () -> YonsoundSession?) {
        sessionSupplier = supplier
    }

    @Volatile
    private var accountCookieSink: (YonsoundSession, List<String>) -> Unit = { _, _ -> }

    @Volatile
    private var accountRejectedSink: () -> Unit = {}

    /** Engine menyambungkan penyerapan cookie dan sinyal penolakan akun ke sesi tersimpan. */
    internal fun setAccountSignals(onCookies: (YonsoundSession, List<String>) -> Unit, onRejected: () -> Unit) {
        accountCookieSink = onCookies
        accountRejectedSink = onRejected
    }

    internal fun absorbAccountCookies(session: YonsoundSession, lines: List<String>) {
        accountCookieSink(session, lines)
    }

    /** Set by the playback thread when YouTube asked for verification; read by the engine. */
    @Volatile
    internal var verificationPending = false

    @Volatile
    internal var verificationReason: String? = null

    /** Set by the playback thread when stream resolution failed due to offline device state. */
    @Volatile
    internal var offlineErrorPending = false

    /** Lets the engine-owned login screen hand the web session back to the live engine. */
    @Volatile
    internal var webLoginHandler: (suspend (String, String?) -> Boolean)? = null

    @Volatile
    private var quality = AudioQuality.HIGH

    private data class Callbacks(
        val owner: Any,
        val onResolving: (Boolean) -> Unit,
        val onResolved: (String, Int) -> Unit,
        val onStreamOpened: (ResolvedStream) -> Unit
    )

    private var callbacks: Callbacks? = null
    private var activeResolutions = 0
    private val trackIdPattern = Regex("[A-Za-z0-9_-]{6,64}")

    internal fun setQuality(quality: AudioQuality) {
        this.quality = quality
    }

    internal fun getQuality(): AudioQuality = quality

    @Synchronized
    internal fun setCallbacks(
        owner: Any,
        onResolving: (Boolean) -> Unit,
        onResolved: (String, Int) -> Unit,
        onStreamOpened: (ResolvedStream) -> Unit
    ) {
        callbacks = Callbacks(owner, onResolving, onResolved, onStreamOpened)
        onResolving(activeResolutions > 0)
    }

    @Synchronized
    internal fun clearCallbacks(owner: Any) {
        if (callbacks?.owner === owner) callbacks = null
    }

    @Synchronized
    internal fun notifyResolving(isResolving: Boolean) {
        activeResolutions = (activeResolutions + if (isResolving) 1 else -1).coerceAtLeast(0)
        callbacks?.onResolving?.invoke(activeResolutions > 0)
    }

    @Synchronized
    internal fun notifyResolved(trackId: String, bitrateKbps: Int) {
        callbacks?.onResolved?.invoke(trackId, bitrateKbps)
    }

    @Synchronized
    internal fun notifyStreamOpened(stream: ResolvedStream) {
        callbacks?.onStreamOpened?.invoke(stream)
    }

    internal fun skipSilenceCommand() = SessionCommand(SKIP_SILENCE_ACTION, Bundle.EMPTY)

    internal fun setNormalizeAudioCommand() = SessionCommand(SET_NORMALIZE_AUDIO_ACTION, Bundle.EMPTY)

    internal fun setEqCommand() = SessionCommand(SET_EQ_ACTION, Bundle.EMPTY)

    internal fun setPreferredAudioDeviceCommand() = SessionCommand(SET_PREFERRED_AUDIO_DEVICE_ACTION, Bundle.EMPTY)

    internal fun setVolumeFactorsCommand() = SessionCommand(SET_VOLUME_FACTORS_ACTION, Bundle.EMPTY)

    internal data class ActiveAudioInfo(
        val formatLabel: String? = null,
        val bitrateKbps: Int? = null,
        val sampleRateHz: Int? = null
    )

    @Volatile
    private var activeAudioInfo: ActiveAudioInfo = ActiveAudioInfo()

    @Volatile
    private var onActiveAudioInfoChangedListener: ((ActiveAudioInfo) -> Unit)? = null

    internal fun setActiveAudioInfoListener(listener: ((ActiveAudioInfo) -> Unit)?) {
        onActiveAudioInfoChangedListener = listener
        listener?.invoke(activeAudioInfo)
    }

    internal fun notifyActiveAudioInfoChanged(info: ActiveAudioInfo) {
        if (activeAudioInfo == info) return
        activeAudioInfo = info
        onActiveAudioInfoChangedListener?.invoke(info)
    }

    @Volatile
    private var onPreferredAudioDeviceChangedListener: ((Int?) -> Unit)? = null

    internal fun setPreferredAudioDeviceChangedListener(listener: ((Int?) -> Unit)?) {
        onPreferredAudioDeviceChangedListener = listener
    }

    internal fun notifyPreferredAudioDeviceChanged(deviceId: Int?) {
        onPreferredAudioDeviceChangedListener?.invoke(deviceId)
    }

    @Volatile
    private var likedTrackIds: Set<String> = emptySet()

    @Volatile
    private var onToggleLikeHandler: ((String) -> Unit)? = null

    @Volatile
    private var onLikedIdsChangedListener: (() -> Unit)? = null

    internal fun updateLikedIds(ids: Set<String>) {
        likedTrackIds = ids
        onLikedIdsChangedListener?.invoke()
    }

    internal fun isTrackLiked(trackId: String?): Boolean = trackId != null && trackId in likedTrackIds

    internal fun setLikeToggleHandler(handler: ((String) -> Unit)?) {
        onToggleLikeHandler = handler
    }

    internal fun setLikedIdsChangedListener(listener: (() -> Unit)?) {
        onLikedIdsChangedListener = listener
    }

    internal fun requestToggleLike(trackId: String) {
        onToggleLikeHandler?.invoke(trackId)
    }

    internal fun isTrackId(id: String): Boolean = trackIdPattern.matches(id)

    internal fun buildTrackUri(trackId: String): String = "$SCHEME://$HOST_TRACK/$trackId"
}
