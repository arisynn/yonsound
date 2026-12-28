package com.yonsound.app

import com.yonsound.app.session.loadDisplayName
import com.yonsound.app.session.saveDisplayName
import com.yonsound.app.share.YonsoundDeepLink
import com.yonsound.app.share.parseYonsoundDeepLink
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.ui.components.EXTRA_OPEN_VERIFICATION_CONSENT
import com.yonsound.app.ui.components.EXTRA_VERIFICATION_REASON
import com.yonsound.app.ui.components.EXTRA_VERIFICATION_TRACK_ID
import com.yonsound.app.ui.components.EXTRA_VERIFICATION_TRACK_TITLE
import com.yonsound.app.ui.components.cancelVerificationConsentNotification
import com.yonsound.app.ui.components.postVerificationConsentNotification
import com.yonsound.app.ui.home.YonsoundApp
import com.yonsound.app.ui.settings.AnonymousPulseClient
import com.yonsound.app.ui.settings.ProxySettingsStore
import com.yonsound.app.ui.settings.StreamingSettingsStore
import com.yonsound.app.ui.settings.resolveDocumentDisplayName
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.YonsoundTheme
import com.yonsound.app.ui.theme.isYonsoundDarkTheme
import com.yonsound.app.ui.theme.resolveIsIndonesian
import com.yonsound.app.ui.theme.yonsoundStringsFor
import com.yonsound.app.update.AvailableUpdate
import com.yonsound.app.update.OptionalUpdateDialog
import com.yonsound.app.update.RequiredUpdateScreen
import com.yonsound.app.update.UpdateRequirement
import com.yonsound.app.update.checkAvailableUpdate
import com.yonsound.app.update.cleanupLeftoverUpdateApks
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yonsound.engine.api.YonsoundEngineProvider
import com.yonsound.engine.playback.YonsoundSourceBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

class MainActivity : ComponentActivity() {
    private var availableUpdate by mutableStateOf<AvailableUpdate?>(null)
    private var dismissedOptionalTag by mutableStateOf<String?>(null)
    private var checkingUpdate by mutableStateOf(false)
    private var pendingDeepLink by mutableStateOf<YonsoundDeepLink?>(null)
    private var pendingBackupUri by mutableStateOf<Uri?>(null)
    private var pendingShortcutAction by mutableStateOf<String?>(null)
    private var lastUpdateCheckMs: Long? = null

    private val playerViewModel: PlayerViewModel by viewModels {
        viewModelFactory {
            initializer {
                val prefs = applicationContext.getSharedPreferences("yonsound_ui_prefs", Context.MODE_PRIVATE)
                PlayerViewModel(
                    engine = YonsoundEngineProvider.get(applicationContext),
                    initialThemeMode = runCatching {
                        ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.AUTO.name) ?: ThemeMode.AUTO.name)
                    }.getOrDefault(ThemeMode.AUTO),
                    onPersistThemeMode = { mode ->
                        prefs.edit().putString("theme_mode", mode.name).apply()
                        YonsoundWidgetProvider.refreshAllWidgets(applicationContext)
                    },
                    initialFontPreference = runCatching {
                        FontPreference.valueOf(
                            prefs.getString("font_preference", FontPreference.YONSOUND.name)
                                ?: FontPreference.YONSOUND.name
                        )
                    }.getOrDefault(FontPreference.YONSOUND),
                    onPersistFontPreference = { pref ->
                        prefs.edit().putString("font_preference", pref.name).apply()
                    },
                    initialAodEnabled = prefs.getBoolean("aod_enabled", true),
                    onPersistAodEnabled = { enabled ->
                        prefs.edit().putBoolean("aod_enabled", enabled).apply()
                    },
                    initialAppLanguage = AppLanguage.fromStorageKey(prefs.getString("app_language", null)),
                    onPersistAppLanguage = { lang ->
                        prefs.edit().putString("app_language", lang.storageKey).apply()
                    },
                    proxyStore = ProxySettingsStore(applicationContext),
                    streamingStore = StreamingSettingsStore(applicationContext),
                    initialSessionDisplayName = loadDisplayName(applicationContext),
                    onPersistSessionDisplayName = { name ->
                        saveDisplayName(applicationContext, name)
                    }
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        dismissedOptionalTag = getSharedPreferences("yonsound_ui_prefs", Context.MODE_PRIVATE)
            .getString("dismissed_update_tag", null)
        handleIncomingIntent(intent)
        val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
        val launchedFromPlayerNotification =
            intent?.getBooleanExtra("open_player", false) == true ||
                intent?.getBooleanExtra("from_media_notification", false) == true
        val skipSplashForActivePlayback =
            YonsoundSourceBridge.isPlaybackActiveInBackground || launchedFromPlayerNotification
        splash.setOnExitAnimationListener { splashView ->
            // Hand off directly to Compose's matching canvas so there is only one splash screen.
            splashView.remove()
        }
        enableEdgeToEdge()
        lifecycleScope.launch(Dispatchers.IO) {
            cleanupLeftoverUpdateApks(applicationContext)
        }
        lifecycleScope.launch {
            AnonymousPulseClient.sendDailyPulseIfDue(applicationContext, BuildConfig.VERSION_NAME)
        }
        lifecycleScope.launch {
            playerViewModel.backgroundVerificationEvents.collect { req ->
                val isIndonesian = resolveIsIndonesian(playerViewModel.appLanguage.value)
                postVerificationConsentNotification(applicationContext, req, isIndonesian)
            }
        }
        setContent {
            val themeMode by playerViewModel.themeMode.collectAsStateWithLifecycle()
            val fontPreference by playerViewModel.fontPreference.collectAsStateWithLifecycle()
            val appLanguage by playerViewModel.appLanguage.collectAsStateWithLifecycle()
            val strings = yonsoundStringsFor(appLanguage)
            val isDark = isYonsoundDarkTheme(themeMode)
            LaunchedEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
            CompositionLocalProvider(LocalYonsoundStrings provides strings) {
                YonsoundTheme(themeMode = themeMode, fontPreference = fontPreference) {
                    val available = availableUpdate
                    if (available != null && available.requirement == UpdateRequirement.FORCE) {
                        RequiredUpdateScreen(available.update)
                    } else {
                        YonsoundApp(
                            viewModel = playerViewModel,
                            isDark = isDark,
                            showSplashOnStart = animationsEnabled && savedInstanceState == null && !skipSplashForActivePlayback,
                            pendingDeepLink = pendingDeepLink,
                            onConsumeDeepLink = { pendingDeepLink = null },
                            pendingBackupUri = pendingBackupUri,
                            onConsumeBackupUri = { pendingBackupUri = null },
                            pendingShortcutAction = pendingShortcutAction,
                            onConsumeShortcutAction = { pendingShortcutAction = null },
                            checkingUpdate = checkingUpdate,
                            onCheckForUpdates = { checkForUpdatesManually(strings.isIndonesian) }
                        )
                        if (available != null &&
                            available.requirement == UpdateRequirement.OPTIONAL &&
                            dismissedOptionalTag != available.update.tag
                        ) {
                            OptionalUpdateDialog(
                                update = available.update,
                                onDismiss = {
                                    dismissedOptionalTag = available.update.tag
                                    getSharedPreferences("yonsound_ui_prefs", Context.MODE_PRIVATE)
                                        .edit()
                                        .putString("dismissed_update_tag", available.update.tag)
                                        .apply()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        if (incoming.getBooleanExtra(EXTRA_OPEN_VERIFICATION_CONSENT, false)) {
            cancelVerificationConsentNotification(applicationContext)
            playerViewModel.requestVerificationConsentFromNotification(
                trackId = incoming.getStringExtra(EXTRA_VERIFICATION_TRACK_ID),
                trackTitle = incoming.getStringExtra(EXTRA_VERIFICATION_TRACK_TITLE),
                reason = incoming.getStringExtra(EXTRA_VERIFICATION_REASON)
            )
        }
        if (incoming.action in LAUNCHER_SHORTCUT_ACTIONS) {
            pendingShortcutAction = incoming.action
            return
        }
        parseYonsoundDeepLink(incoming.data)?.let { link ->
            pendingDeepLink = link
            return
        }
        extractBackupFileUri(incoming)?.let { uri ->
            pendingBackupUri = uri
        }
    }

    private fun extractBackupFileUri(incoming: Intent): Uri? {
        if (incoming.action != Intent.ACTION_VIEW) return null
        val uri = incoming.data ?: return null
        val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT)
        if (scheme != "content" && scheme != "file") return null
        val segmentMatch = uri.lastPathSegment?.endsWith(".yonsound", ignoreCase = true) == true
        val displayMatch = runCatching {
            resolveDocumentDisplayName(applicationContext, uri).endsWith(".yonsound", ignoreCase = true)
        }.getOrDefault(false)
        return if (segmentMatch || displayMatch) uri else null
    }

    private fun checkForUpdatesManually(isIndonesian: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        lifecycleScope.launch {
            try {
                val update = checkAvailableUpdate(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                lastUpdateCheckMs = SystemClock.elapsedRealtime()
                if (update != null) {
                    dismissedOptionalTag = null
                    availableUpdate = update
                } else {
                    playerViewModel.emitMessage(
                        if (isIndonesian) {
                            "YonSound sudah versi terbaru (v${BuildConfig.VERSION_NAME})."
                        } else {
                            "YonSound is up to date (v${BuildConfig.VERSION_NAME})."
                        }
                    )
                }
            } catch (_: IOException) {
                playerViewModel.emitMessage(
                    if (isIndonesian) {
                        "Gagal memeriksa pembaruan. Periksa koneksi internet."
                    } else {
                        "Failed to check for updates. Check your connection."
                    }
                )
            } catch (_: JSONException) {
                playerViewModel.emitMessage(
                    if (isIndonesian) {
                        "Gagal membaca info pembaruan."
                    } else {
                        "Could not read update info."
                    }
                )
            } finally {
                checkingUpdate = false
            }
        }
    }

    override fun onStart() {
        super.onStart()
        playerViewModel.setAppInForeground(true)
        cancelVerificationConsentNotification(applicationContext)
        if (BuildConfig.IS_BETA) return
        val now = SystemClock.elapsedRealtime()
        if (lastUpdateCheckMs?.let { now - it < 15 * 60_000L } == true) return
        lifecycleScope.launch {
            try {
                val update = checkAvailableUpdate(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                lastUpdateCheckMs = SystemClock.elapsedRealtime()
                availableUpdate = update
                if (update == null) {
                    withContext(Dispatchers.IO) {
                        cleanupLeftoverUpdateApks(applicationContext)
                    }
                }
            } catch (_: IOException) {
                // Keep the previous result when the connection is unavailable.
            } catch (_: JSONException) {
                // Keep the previous result when GitHub sends an invalid response.
            }
        }
    }

    override fun onStop() {
        playerViewModel.setAppInForeground(false)
        super.onStop()
    }

    companion object {
        const val ACTION_SHORTCUT_SEARCH = "com.yonsound.app.action.SHORTCUT_SEARCH"
        const val ACTION_SHORTCUT_LIKED = "com.yonsound.app.action.SHORTCUT_LIKED"
        const val ACTION_SHORTCUT_SHUFFLE = "com.yonsound.app.action.SHORTCUT_SHUFFLE"

        private val LAUNCHER_SHORTCUT_ACTIONS = setOf(
            ACTION_SHORTCUT_SEARCH,
            ACTION_SHORTCUT_LIKED,
            ACTION_SHORTCUT_SHUFFLE
        )
    }
}
