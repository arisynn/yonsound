package com.yonsound.app

import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.ui.home.YonsoundApp
import com.yonsound.app.ui.settings.AnonymousPulseClient
import com.yonsound.app.ui.settings.ProxySettingsStore
import com.yonsound.app.ui.settings.StreamingSettingsStore
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.YonsoundTheme
import com.yonsound.app.ui.theme.isYonsoundDarkTheme
import com.yonsound.app.ui.theme.yonsoundStringsFor
import com.yonsound.app.update.RequiredUpdate
import com.yonsound.app.update.RequiredUpdateScreen
import com.yonsound.app.update.UpdateDownloader
import com.yonsound.app.update.checkRequiredUpdate
import com.yonsound.app.update.cleanupInstalledUpdateApks
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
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
    private var requiredUpdate by mutableStateOf<RequiredUpdate?>(null)
    private var lastUpdateCheckMs: Long? = null

    private val updateDownloader: UpdateDownloader by viewModels()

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
                    streamingStore = StreamingSettingsStore(applicationContext)
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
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
            cleanupInstalledUpdateApks(applicationContext, BuildConfig.VERSION_CODE)
        }
        lifecycleScope.launch {
            AnonymousPulseClient.sendDailyPulseIfDue(applicationContext, BuildConfig.VERSION_NAME)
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
                    val update = requiredUpdate
                    if (update != null) {
                        RequiredUpdateScreen(update, updateDownloader)
                    } else {
                        YonsoundApp(
                            viewModel = playerViewModel,
                            isDark = isDark,
                            showSplashOnStart = animationsEnabled && savedInstanceState == null && !skipSplashForActivePlayback
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (BuildConfig.IS_BETA) return
        val now = SystemClock.elapsedRealtime()
        if (lastUpdateCheckMs?.let { now - it < 15 * 60_000L } == true) return
        lastUpdateCheckMs = now
        lifecycleScope.launch {
            try {
                val update = checkRequiredUpdate(BuildConfig.VERSION_CODE)
                requiredUpdate = update
                if (update == null) {
                    withContext(Dispatchers.IO) {
                        cleanupInstalledUpdateApks(applicationContext, BuildConfig.VERSION_CODE)
                    }
                }
            } catch (_: IOException) {
                // Keep the previous result when the connection is unavailable.
            } catch (_: JSONException) {
                // Keep the previous result when GitHub sends an invalid response.
            }
        }
    }
}
