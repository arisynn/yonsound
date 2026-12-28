package com.yonsound.engine.session

import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.SessionHealth
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.playback.YonsoundSourceBridge
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.catalog.catalogMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class YonsoundAccount(
    private val appContext: Context,
    private val authStore: YonsoundAuthStore,
    private val catalogClient: YonsoundCatalogClient,
    private val library: YonsoundLibrary,
    private val scope: CoroutineScope,
    private val _events: MutableSharedFlow<EngineEvent>,
    private val isReleased: () -> Boolean,
    private val onAuthRecoveryReload: (force: Boolean) -> Unit,
    private val onHealthChanged: (SessionHealth, Long?) -> Unit
) {
    private val _authState = MutableStateFlow(authStore.load().toAuthState())
    val state = _authState.asStateFlow()

    /** Pengecekan sesi akun ke server. Hanya 401/403 yang dianggap sesi mati; error lain = tidak pasti. */
    private val accountProbe = AccountProbe { session ->
        try {
            catalogClient.probeAccount(session)
            true
        } catch (error: YonsoundHttpException) {
            YonsoundDiagnostics.failure(DiagnosticOperation.ACCOUNT_PROBE, error, "WEB_REMIX")
            if (error.code == 401 || error.code == 403) false else null
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.ACCOUNT_PROBE, error, "WEB_REMIX")
            null
        }
    }
    private val sessionKeeper = YonsoundSessionKeeper(
        storage = authStore,
        probe = accountProbe,
        onExpired = ::onSessionExpired,
        onConfirmed = { onHealthChanged(SessionHealth.VALID, it) }
    )
    private val webRefresher = YonsoundWebRefresher(
        appContext = appContext,
        keeper = sessionKeeper,
        scope = scope
    )
    @Volatile
    private var retryAfterLogin = false

    init {
        updateSessionHealth(authStore.load())
    }

    fun activeSession() = authStore.load()?.takeUnless { sessionKeeper.isExpired }

    fun keepAlive() {
        scope.launch(Dispatchers.IO) {
            runCatching { sessionKeeper.keepAlive() }.onFailure {
                YonsoundDiagnostics.failure(DiagnosticOperation.ACCOUNT_PROBE, it, "WEB_REMIX")
            }
        }
    }

    fun onAccountRejected() {
        scope.launch(Dispatchers.IO) {
            runCatching { sessionKeeper.onAccountRejected() }.onFailure {
                YonsoundDiagnostics.failure(DiagnosticOperation.ACCOUNT_PROBE, it, "WEB_REMIX")
            }
        }
    }

    fun absorbCookies(session: YonsoundSession, lines: List<String>) = sessionKeeper.absorbSetCookie(lines, session)

    fun release() {
        webRefresher.enabled = false
        sessionKeeper.flush()
        sessionKeeper.onSessionReset()
    }

    private fun YonsoundSession?.toAuthState(): AuthState = if (this == null) AuthState() else AuthState(
        isSignedIn = true,
        accountName = accountName,
        accountEmail = accountEmail,
        accountPhotoUrl = accountPhotoUrl,
        lastSyncedAtEpochMs = lastSyncedAtEpochMs
    )

    private fun updateSessionHealth(session: YonsoundSession?) {
        val health = when {
            session == null -> SessionHealth.SIGNED_OUT
            session.lastCheckedAtEpochMs == null -> SessionHealth.UNCONFIRMED
            else -> SessionHealth.VALID
        }
        onHealthChanged(health, session?.lastCheckedAtEpochMs)
    }

    suspend fun saveYtMusicSession(
        cookieHeader: String,
        visitorData: String?
    ): Result<AuthState> = withContext(Dispatchers.IO) {
        val sapisid = YonsoundAuthStore.parseSapisid(cookieHeader)
            ?: return@withContext Result.failure(IllegalArgumentException("Cookie SAPISID tidak ditemukan. Silakan masuk ulang."))
        val baseSession = YonsoundSession(
            cookieHeader = cookieHeader,
            sapisid = sapisid,
            visitorData = visitorData
        )
        val profile = try {
            catalogClient.fetchAccountProfile(baseSession)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.ACCOUNT_PROBE, error, "WEB_REMIX")
            if (error is YonsoundHttpException && (error.code == 401 || error.code == 403)) {
                return@withContext Result.failure(error)
            }
            null
        }
        val enriched = baseSession.copy(
            accountName = profile?.name ?: "Akun YouTube Music",
            accountEmail = profile?.email,
            accountPhotoUrl = profile?.photoUrl,
            lastCheckedAtEpochMs = profile?.let { System.currentTimeMillis() }
        )
        val nextAuth = enriched.toAuthState()
        sessionKeeper.onSessionReset {
            authStore.save(enriched)
            _authState.value = nextAuth
            updateSessionHealth(enriched)
        }
        YonsoundSourceBridge.identities.resetToDefault()
        YonsoundSourceBridge.provider.clearFailedClients()
        YonsoundSourceBridge.verificationPending = false
        webRefresher.refreshIfDue()
        val forceReload = retryAfterLogin
        retryAfterLogin = false
        onAuthRecoveryReload(forceReload)
        Result.success(nextAuth)
    }

    suspend fun syncYtMusicLibrary(): Result<Int> = withContext(Dispatchers.IO) {
        val session = activeSession()
            ?: return@withContext Result.failure(IllegalStateException("Masuk ke akun YouTube Music untuk menyinkronkan pustaka"))
        _authState.update { it.copy(isSyncing = true, lastError = null) }
        try {
            val count = library.syncRemotePlaylists(session)
            val syncedAt = System.currentTimeMillis()
            // Pakai updateSession di bawah lock sessionKeeper agar tidak menimpa rotasi cookie atau membangkitkan sesi yang baru logout.
            sessionKeeper.updateSession { latest -> latest.copy(lastSyncedAtEpochMs = syncedAt) }
            _authState.update {
                it.copy(isSyncing = false, lastSyncedAtEpochMs = syncedAt, lastError = null)
            }
            _events.tryEmit(EngineEvent.LibrarySynced(count))
            Result.success(count)
        } catch (cancelled: CancellationException) {
            _authState.update { it.copy(isSyncing = false) }
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.LIBRARY_SYNC, error, "WEB_REMIX")
            if (error is YonsoundHttpException && (error.code == 401 || error.code == 403)) onAccountRejected()
            val msg = catalogMessage(error, "Sinkronisasi YouTube Music gagal. Coba masuk ulang.")
            _authState.update { it.copy(isSyncing = false, lastError = msg) }
            Result.failure(error)
        }
    }

    suspend fun signOutYtMusic() = withContext(Dispatchers.IO) {
        val prevRefreshEnabled = webRefresher.enabled
        webRefresher.enabled = false
        sessionKeeper.onSessionReset {
            authStore.clear()
            _authState.value = AuthState()
            updateSessionHealth(null)
        }
        YonsoundSourceBridge.provider.clearFailedClients()
        withContext(Dispatchers.Main) { CookieManager.getInstance().removeAllCookies(null) }
        library.clearRemotePlaylists()
        webRefresher.enabled = prevRefreshEnabled
    }

    private fun onSessionExpired() {
        if (isReleased()) return
        _authState.update { it.copy(isSessionExpired = true) }
        onHealthChanged(SessionHealth.EXPIRED, System.currentTimeMillis())
        _events.tryEmit(
            EngineEvent.Error(
                "SESSION_EXPIRED",
                "Sesi akun sudah berakhir. Masuk ulang jika ingin melanjutkan dengan akun.",
                true
            )
        )
    }

    fun markVerificationPending() {
        retryAfterLogin = true
    }

    fun onVerificationRequired() {
        retryAfterLogin = true
        val signedIn = authStore.load() != null
        val message = if (signedIn) {
            "Lagu ini masih memerlukan verifikasi. Coba lagi nanti, atur proxy, atau masuk ulang."
        } else {
            "Lagu ini memerlukan verifikasi agar bisa diputar. Masuk ke akun atau atur proxy untuk melanjutkan."
        }
        _events.tryEmit(EngineEvent.Error("VERIFICATION_REQUIRED", message, true))
    }

    fun setWebCookieRefreshEnabled(enabled: Boolean) {
        webRefresher.enabled = enabled
        if (enabled && !isReleased()) webRefresher.refreshIfDue()
    }

    fun openYtMusicLogin() {
        if (isReleased()) return
        appContext.startActivity(
            Intent(appContext, YonsoundLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
