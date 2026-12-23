@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.yonsound.app.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yonsound.app.R
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val SOCIABUZZ_TRIBE_URL = "https://sociabuzz.com/karisyono/tribe"
private const val SUPPORTERS_WEB_URL = "https://yonsound.my.id/supporters"
private const val SUPPORTERS_API_URL = "https://yonsound.my.id/api/supporters?limit=50"

private const val SUPPORTERS_CACHE_PREFS = "yonsound_supporters_cache"
private const val KEY_CACHED_NAMES_JSON = "cached_names_json"
private const val KEY_CACHED_AT_MS = "cached_at_ms"
private const val SUPPORTERS_CACHE_TTL_MS = 30 * 60_000L

private object SupportersRepository {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    data class CacheSnapshot(
        val names: List<String>,
        val fetchedAtMs: Long
    ) {
        fun isFresh(nowMs: Long = System.currentTimeMillis()): Boolean =
            fetchedAtMs > 0L && (nowMs - fetchedAtMs) < SUPPORTERS_CACHE_TTL_MS
    }

    fun readCache(context: Context): CacheSnapshot {
        val prefs = context.applicationContext.getSharedPreferences(SUPPORTERS_CACHE_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CACHED_NAMES_JSON, null)
        val fetchedAt = prefs.getLong(KEY_CACHED_AT_MS, 0L)
        if (raw.isNullOrBlank()) return CacheSnapshot(emptyList(), 0L)
        val names = runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i, "").trim()
                    if (name.isNotEmpty()) add(name)
                }
            }
        }.getOrDefault(emptyList())
        return CacheSnapshot(names, fetchedAt)
    }

    suspend fun fetchLiveNames(context: Context): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(SUPPORTERS_API_URL)
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", "YonSound-Android")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty().trim()
                val arr = if (body.startsWith("{")) {
                    JSONObject(body).optJSONArray("supporters") ?: JSONArray()
                } else {
                    JSONArray(body)
                }
                val names = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val displayName = obj.optString("display_name", "")
                            .ifBlank { obj.optString("displayName", "") }
                            .replace(Regex("[\\r\\n\\t]+"), " ")
                            .trim()
                            .take(60)
                        if (displayName.isNotEmpty()) add(displayName)
                    }
                }
                saveCache(context, names)
                names
            }
        }
    }

    private fun saveCache(context: Context, names: List<String>) {
        val arr = JSONArray()
        names.forEach { arr.put(it) }
        val prefs = context.applicationContext.getSharedPreferences(SUPPORTERS_CACHE_PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_CACHED_NAMES_JSON, arr.toString())
            .putLong(KEY_CACHED_AT_MS, System.currentTimeMillis())
            .apply()
    }
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

/**
 * Full-screen "Dukung YonSound" page (A.7).
 * Solid Pastel Blue Mist aesthetic (light & dark adaptive), zero currency/rupiah figures,
 * and real-time supporters names wall (names only — no messages, no amounts).
 */
@Composable
internal fun SupportScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    val initialCache = remember { SupportersRepository.readCache(context) }
    var supporters by remember { mutableStateOf(initialCache.names) }
    var isLoading by remember { mutableStateOf(false) }
    var fetchFailed by remember { mutableStateOf(false) }
    var showInAppCheckout by remember { mutableStateOf(false) }

    fun loadSupporters(forceRefresh: Boolean) {
        if (isLoading) return
        scope.launch {
            val cache = SupportersRepository.readCache(context)
            if (cache.names.isNotEmpty() && supporters.isEmpty()) {
                supporters = cache.names
            }
            if (!forceRefresh && cache.isFresh() && cache.names.isNotEmpty()) {
                fetchFailed = false
                return@launch
            }
            isLoading = true
            fetchFailed = false
            val result = SupportersRepository.fetchLiveNames(context)
            result.onSuccess { liveNames ->
                supporters = liveNames
                fetchFailed = false
            }.onFailure {
                fetchFailed = true
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        loadSupporters(forceRefresh = false)
    }

    val refreshSpinTransition = rememberInfiniteTransition(label = "supporters_refresh_spin")
    val refreshRotation by refreshSpinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "supporters_refresh_angle"
    )

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // Top bar with Back button + Title
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val backInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onBack,
                    interactionSource = backInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.9.dp, palette.borderColor),
                    pressedScale = 0.89f,
                    hapticOnTap = true,
                    modifier = Modifier.size(38.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.ArrowBack,
                        interactionSource = backInteraction,
                        contentDescription = strings.back,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = strings.t("Dukung YonSound", "Support YonSound"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Hero Card with Vinyl-Wave emblem & Wordmark
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(shape = RoundedCornerShape(22.dp), emphasized = true, borderWidth = 1.dp)
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .shadow(
                                elevation = 12.dp,
                                shape = CircleShape,
                                ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                            )
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                    )
                                )
                            )
                            .border(
                                width = 1.1.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = "YonSound",
                            modifier = Modifier.size(62.dp)
                        )
                    }

                    YonsoundWordmark(width = 132.dp)

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                    ) {
                        Text(
                            text = strings.t("Bebas Iklan · Independen · Open Source", "Ad-Free · Independent · Open Source"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }

                    Text(
                        text = strings.t(
                            "YonSound dirawat secara independen agar pengalaman mendengarkan musikmu tetap tenang, bersih, dan bebas iklan.",
                            "YonSound is independently crafted so your listening experience stays calm, clean, and ad-free."
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                // Section: Tujuan Dukungan (ZERO currency / rupiah figures, ZERO progress bars)
                SettingsGroupLabel(strings.t("Tujuan Dukungan", "What Support Helps Fund"))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
                ) {
                    SupportGoalRow(
                        icon = YonsoundIcons.Dual.PublicGlobe,
                        title = strings.t(
                            "Perpanjangan domain resmi yonsound.my.id",
                            "Official yonsound.my.id domain renewal"
                        ),
                        subtitle = strings.t(
                            "Menjaga laman resmi, pembaruan, dan tautan distribusi tetap aktif.",
                            "Keeps the official website, releases, and links online."
                        )
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                    SupportGoalRow(
                        icon = YonsoundIcons.Dual.Lightbulb,
                        title = strings.t(
                            "Pengembangan & uji fitur baru",
                            "New feature development & testing"
                        ),
                        subtitle = strings.t(
                            "Menyempurnakan pemutar, pustaka, dan kualitas pengalaman di Android & desktop.",
                            "Refining the player, library, and polish across Android & desktop."
                        )
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                    SupportGoalRow(
                        icon = YonsoundIcons.Dual.Favorite,
                        title = strings.t(
                            "Dukungan kopi untuk pembaruan rutin",
                            "Coffee fuel for regular updates"
                        ),
                        subtitle = strings.t(
                            "Menemani malam-malam perbaikan bug dan pembaruan berkala.",
                            "Fuels late-night bug fixes and regular maintenance releases."
                        )
                    )
                }

                // Primary CTA -> SociaBuzz Tribe
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val ctaInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = { showInAppCheckout = true },
                        interactionSource = ctaInteraction,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .pressBounceScale(ctaInteraction, pressedScale = 0.96f)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Favorite,
                            active = true,
                            interactionSource = ctaInteraction,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            text = strings.t("Dukung via SociaBuzz", "Support via SociaBuzz"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = strings.t(
                            "Mendukung QRIS, GoPay, OVO, DANA, serta kartu internasional & PayPal.",
                            "Supports international cards & PayPal, plus QRIS, GoPay, OVO & DANA."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }

                // Real-time Wall of Supporters (NAMES ONLY — no messages, no amounts)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 2.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = strings.t("Pendukung YonSound", "YonSound Supporters"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (supporters.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ) {
                                Text(
                                    text = "${supporters.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    val refreshInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = { loadSupporters(forceRefresh = true) },
                        enabled = !isLoading,
                        interactionSource = refreshInteraction,
                        shape = CircleShape,
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.primary,
                        border = BorderStroke(0.85.dp, palette.borderColor),
                        pressedScale = 0.90f,
                        modifier = Modifier.size(32.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Refresh,
                            active = isLoading,
                            interactionSource = refreshInteraction,
                            contentDescription = strings.refresh,
                            modifier = Modifier
                                .size(15.dp)
                                .rotate(if (isLoading) refreshRotation else 0f)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val stateKey = when {
                            supporters.isNotEmpty() -> 0
                            isLoading -> 1
                            fetchFailed -> 2
                            else -> 3
                        }
                        AnimatedContent(
                            targetState = stateKey,
                            transitionSpec = { YonsoundMotion.contentStateTransition() },
                            label = "supporters_wall_state"
                        ) { key ->
                            when (key) {
                                0 -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = strings.t(
                                                "Terima kasih untuk setiap nama yang ikut menjaga YonSound tetap melaju.",
                                                "Thank you to everyone helping keep YonSound moving forward."
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            supporters.forEach { name ->
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    border = BorderStroke(
                                                        width = 0.85.dp,
                                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                                    )
                                                ) {
                                                    Text(
                                                        text = name,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                1 -> {
                                    Text(
                                        text = strings.t("Memuat daftar pendukung…", "Loading supporters…"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                2 -> {
                                    Text(
                                        text = strings.t(
                                            "Daftar pendukung akan muncul saat perangkat terhubung ke internet.",
                                            "Supporters will appear once your device is back online."
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                else -> {
                                    Text(
                                        text = strings.t(
                                            "Jadilah pendukung pertama yang tertulis di dinding apresiasi YonSound.",
                                            "Be among the first names celebrated on YonSound's supporters wall."
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )

                    val webWallInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = { openExternalUrl(context, SUPPORTERS_WEB_URL) },
                        interactionSource = webWallInteraction,
                        shape = RoundedCornerShape(0.dp),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.primary,
                        pressedScale = 0.99f,
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.PublicGlobe,
                                interactionSource = webWallInteraction,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = strings.t(
                                    "Lihat di yonsound.my.id/supporters",
                                    "View at yonsound.my.id/supporters"
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = YonsoundIcons.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp + LocalBottomDockInset.current))
            }
        }

        AnimatedVisibility(
            visible = showInAppCheckout,
            enter = slideInVertically(tween(240)) { it / 6 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(180)) { it / 6 } + fadeOut(tween(160))
        ) {
            InAppSociaBuzzOverlay(
                onClose = {
                    showInAppCheckout = false
                    loadSupporters(forceRefresh = true)
                },
                onOpenExternal = {
                    openExternalUrl(context, SOCIABUZZ_TRIBE_URL)
                }
            )
        }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InAppSociaBuzzOverlay(
    onClose: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette(emphasized = true)
    val context = LocalContext.current
    var loadProgress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    BackHandler(enabled = true) {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val closeInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onClose,
                    interactionSource = closeInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.9.dp, palette.borderColor),
                    pressedScale = 0.89f,
                    hapticOnTap = true,
                    modifier = Modifier.size(38.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Close,
                        interactionSource = closeInteraction,
                        contentDescription = strings.close,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.t("Dukung YonSound", "Support YonSound"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "sociabuzz.com/karisyono/tribe",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val externalInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onOpenExternal,
                    interactionSource = externalInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.primary,
                    border = BorderStroke(0.9.dp, palette.borderColor),
                    pressedScale = 0.89f,
                    hapticOnTap = true,
                    modifier = Modifier.size(38.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.PublicGlobe,
                        interactionSource = externalInteraction,
                        contentDescription = strings.t("Buka di browser", "Open in browser"),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                )
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }

            AndroidView(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            settings.safeBrowsingEnabled = true
                        }
                        settings.loadsImagesAutomatically = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportMultipleWindows(false)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase().orEmpty()
                                if (scheme == "http" || scheme == "https") {
                                    return false
                                }
                                val allowedSchemes = setOf(
                                    "intent", "mailto", "tel", "market",
                                    "gojek", "gopay", "ovo", "dana", "shopeeid", "linkaja",
                                    "bca", "bni", "bri", "livin", "whatsapp", "tg", "upi"
                                )
                                if (scheme !in allowedSchemes) {
                                    return true
                                }
                                runCatching {
                                    val intent = if (scheme == "intent") {
                                        val parsed = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                                        val dataScheme = parsed.data?.scheme?.lowercase().orEmpty()
                                        if (dataScheme in setOf("file", "content", "javascript", "android-app")) {
                                            return@runCatching
                                        }
                                        parsed.apply {
                                            component = null
                                            selector = null
                                            if (action.isNullOrBlank()) action = Intent.ACTION_VIEW
                                            addCategory(Intent.CATEGORY_BROWSABLE)
                                        }
                                    } else {
                                        Intent(Intent.ACTION_VIEW, uri).apply {
                                            addCategory(Intent.CATEGORY_BROWSABLE)
                                        }
                                    }
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(intent)
                                }
                                return true
                            }
                        }
                        loadUrl(SOCIABUZZ_TRIBE_URL)
                        webViewRef = this
                    }
                }
            )
        }
    }
}

@Composable
private fun SupportGoalRow(
    icon: DualStateIcon,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon.solid,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
