package com.yonsound.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.palette.graphics.Palette
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import com.yonsound.engine.playback.YonsoundMediaService
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Adaptive Blue Mist home screen vinyl player widget for YonSound (`YonSound Vinyl`).
 *
 * Automatically adapts to Light / Dark theme (following Android system & YonSound Settings,
 * or cycled directly on the widget via `AUTO -> LIGHT -> DARK`) and freely resizes across 4 layouts:
 * - `4x1` Slim Capsule
 * - `2x2` Square Vinyl Art Tile
 * - `4x2` Editorial Vinyl Hero (artwork + peeking grooved vinyl + Like/Prev/Play/Next)
 * - `4x3+` Tall Vinyl + Live Synced Lyrics Card
 *
 * Exported exclusively for `APPWIDGET_UPDATE`; all internal playback and state-sync actions
 * are isolated in [YonsoundWidgetActionReceiver] (`android:exported="false"`).
 */
class YonsoundWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        refreshAllWidgets(context, goAsyncProvider = ::goAsync)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        refreshAllWidgets(context, goAsyncProvider = ::goAsync)
    }

    internal data class WidgetSnapshot(
        val trackId: String = "",
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val artworkUrl: String = "",
        val isPlaying: Boolean = false,
        val hasTrack: Boolean = false,
        val isLiked: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val localUri: String = "",
        val audioFormat: String = ""
    )

    internal data class LyricTriple(
        val prev: String = "",
        val current: String = "",
        val next: String = ""
    )

    private data class WidgetVisualBundle(
        val rawSquare: Bitmap,
        val sleevePlaying: Bitmap,
        val sleevePaused: Bitmap,
        val darkBackdrop: Bitmap,
        val lightBackdrop: Bitmap
    )

    companion object {
        const val ACTION_WIDGET_STATE_CHANGED = "com.yonsound.app.WIDGET_STATE_CHANGED"
        internal const val ACTION_CYCLE_THEME = "com.yonsound.app.WIDGET_CYCLE_THEME"
        internal const val ACTION_PLAY_PAUSE = "com.yonsound.engine.WIDGET_PLAY_PAUSE"
        internal const val ACTION_NEXT = "com.yonsound.engine.WIDGET_NEXT"
        internal const val ACTION_PREV = "com.yonsound.engine.WIDGET_PREV"
        internal const val ACTION_TOGGLE_LIKE = "com.yonsound.engine.WIDGET_TOGGLE_LIKE"
        internal const val PREFS_NAME = "yonsound_widget_prefs"
        private const val UI_PREFS_NAME = "yonsound_ui_prefs"
        private const val MAX_ARTWORK_BYTES = 2 * 1024 * 1024
        private const val WIDGET_ARTWORK_PX = 240
        internal const val WIDGET_ART_CACHE_DIR = "widget_art"
        internal const val MAX_DISK_CACHE_FILES = 15

        internal const val KEY_TRACK_ID = "track_id"
        internal const val KEY_TITLE = "title"
        internal const val KEY_ARTIST = "artist"
        internal const val KEY_ALBUM = "album"
        internal const val KEY_ARTWORK_URL = "artwork_url"
        internal const val KEY_IS_PLAYING = "is_playing"
        internal const val KEY_HAS_TRACK = "has_track"
        internal const val KEY_IS_LIKED = "is_liked"
        internal const val KEY_POSITION_MS = "position_ms"
        internal const val KEY_DURATION_MS = "duration_ms"
        internal const val KEY_LOCAL_URI = "local_uri"
        internal const val KEY_AUDIO_FORMAT = "audio_format"
        private const val KEY_WIDGET_THEME_OVERRIDE = "widget_theme_override" // "AUTO" | "LIGHT" | "DARK"

        private val artworkExecutor = Executors.newSingleThreadExecutor()
        private val lyricsExecutor = Executors.newSingleThreadExecutor()

        @Volatile
        private var visualCache: LruCache<String, WidgetVisualBundle>? = null

        private val lyricsCache = ConcurrentHashMap<String, TrackLyrics?>()
        private val lyricsInFlight = ConcurrentHashMap.newKeySet<String>()

        @Volatile
        private var lastRenderedLyricKey: String = ""

        private fun getOrCreateVisualCache(): LruCache<String, WidgetVisualBundle> {
            return visualCache ?: synchronized(this) {
                visualCache ?: LruCache<String, WidgetVisualBundle>(4).also { visualCache = it }
            }
        }

        /** Evicts all in-memory widget cover bitmaps when user clears temporary app cache. */
        internal fun clearArtworkMemoryCache() {
            runCatching { visualCache?.evictAll() }
            cachedIdleDarkBackdrop = null
            cachedIdleLightBackdrop = null
            lyricsCache.clear()
        }

        internal fun readSnapshot(context: Context): WidgetSnapshot {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return WidgetSnapshot(
                trackId = prefs.getString(KEY_TRACK_ID, "").orEmpty(),
                title = prefs.getString(KEY_TITLE, "").orEmpty(),
                artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
                album = prefs.getString(KEY_ALBUM, "").orEmpty(),
                artworkUrl = prefs.getString(KEY_ARTWORK_URL, "").orEmpty(),
                isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
                hasTrack = prefs.getBoolean(KEY_HAS_TRACK, false),
                isLiked = prefs.getBoolean(KEY_IS_LIKED, false),
                positionMs = prefs.getLong(KEY_POSITION_MS, 0L),
                durationMs = prefs.getLong(KEY_DURATION_MS, 0L),
                localUri = prefs.getString(KEY_LOCAL_URI, "").orEmpty(),
                audioFormat = prefs.getString(KEY_AUDIO_FORMAT, "").orEmpty()
            )
        }

        internal fun cycleWidgetThemeOverride(context: Context) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val next = when (prefs.getString(KEY_WIDGET_THEME_OVERRIDE, "AUTO")) {
                "AUTO" -> "LIGHT"
                "LIGHT" -> "DARK"
                else -> "AUTO"
            }
            prefs.edit().putString(KEY_WIDGET_THEME_OVERRIDE, next).apply()
            lastRenderedLyricKey = ""
            refreshAllWidgets(context)
        }

        internal fun resolveWidgetDarkTheme(context: Context): Boolean {
            val widgetOverride = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_WIDGET_THEME_OVERRIDE, "AUTO")
            if (widgetOverride == "DARK") return true
            if (widgetOverride == "LIGHT") return false

            val appTheme = context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
                .getString("theme_mode", "AUTO")
            if (appTheme == "DARK") return true
            if (appTheme == "LIGHT") return false

            val nightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return nightMode == Configuration.UI_MODE_NIGHT_YES
        }

        internal fun refreshAllWidgets(
            context: Context,
            positionTickOnly: Boolean = false,
            goAsyncProvider: (() -> BroadcastReceiver.PendingResult)? = null
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val vinylIds = manager.getAppWidgetIds(ComponentName(context, YonsoundWidgetProvider::class.java))
            val lyricsIds = manager.getAppWidgetIds(ComponentName(context, YonsoundLyricsWidgetProvider::class.java))
            if (vinylIds.isEmpty() && lyricsIds.isEmpty()) return

            val snap = readSnapshot(context)
            val isDark = resolveWidgetDarkTheme(context)
            val lyricTriple = resolveLyricTriple(context, snap)
            val lyricKey = "${snap.trackId}|${lyricTriple.prev}|${lyricTriple.current}|${lyricTriple.next}|$isDark"

            // During 2.5s playback ticks, skip redundant IPC updates if the active lyric line hasn't changed.
            if (positionTickOnly) {
                val hasTallVinyl = vinylIds.any { id ->
                    manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) >= 175
                }
                if (lyricsIds.isEmpty() && !hasTallVinyl) return
                if (lyricKey == lastRenderedLyricKey) return
            }
            lastRenderedLyricKey = lyricKey

            val isLocalArt = isSafeLocalArtworkUri(context, snap.artworkUrl)
            val resolvedKeyUrl = if (isLocalArt) {
                snap.artworkUrl
            } else {
                snap.artworkUrl.withArtworkSize(WIDGET_ARTWORK_PX).orEmpty()
            }
            val canLoadArtwork = snap.hasTrack && (isLocalArt || isSafeArtworkUrl(resolvedKeyUrl))
            val cachedBundle = if (canLoadArtwork) getOrCreateVisualCache().get(resolvedKeyUrl) else null

            pushToAllWidgets(context, manager, vinylIds, lyricsIds, snap, isDark, cachedBundle, lyricTriple)

            // Fetch lyrics asynchronously once per track when any Lyrics or tall Vinyl widget is placed
            if (snap.hasTrack && snap.trackId.isNotBlank() && !lyricsCache.containsKey(snap.trackId)) {
                val needsLyrics = lyricsIds.isNotEmpty() || vinylIds.any { id ->
                    val h = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    h == 0 || h >= 175
                }
                if (needsLyrics && lyricsInFlight.add(snap.trackId)) {
                    lyricsExecutor.execute {
                        try {
                            val track = TrackItem(
                                id = snap.trackId,
                                title = snap.title,
                                artist = snap.artist,
                                album = snap.album.takeIf { it.isNotBlank() },
                                durationMs = snap.durationMs,
                                thumbnailUrl = snap.artworkUrl.takeIf { it.isNotBlank() },
                                localUri = snap.localUri.takeIf { it.isNotBlank() },
                                audioFormat = snap.audioFormat.takeIf { it.isNotBlank() }
                            )
                            val found = runBlocking { runCatching { LyricsClient.find(track) }.getOrNull() }
                            lyricsCache[snap.trackId] = found
                            if (found != null) {
                                lastRenderedLyricKey = ""
                                refreshAllWidgets(context)
                            }
                        } finally {
                            lyricsInFlight.remove(snap.trackId)
                        }
                    }
                }
            }

            if (canLoadArtwork && cachedBundle == null) {
                val pendingResult = goAsyncProvider?.invoke()
                artworkExecutor.execute {
                    try {
                        val squareArt = if (isLocalArt) {
                            decodeLocalArtworkSquare(context, resolvedKeyUrl)
                        } else {
                            readDiskCachedArtwork(context, resolvedKeyUrl)
                                ?: fetchSquareArtwork(resolvedKeyUrl)?.also { bmp ->
                                    writeDiskCachedArtwork(context, resolvedKeyUrl, bmp)
                                }
                        }
                        if (squareArt != null) {
                            val bundle = buildVisualBundle(squareArt)
                            getOrCreateVisualCache().put(resolvedKeyUrl, bundle)
                            val latestSnap = readSnapshot(context)
                            if (latestSnap.artworkUrl == snap.artworkUrl && latestSnap.hasTrack) {
                                val latestDark = resolveWidgetDarkTheme(context)
                                val latestLyrics = resolveLyricTriple(context, latestSnap)
                                pushToAllWidgets(
                                    context, manager, vinylIds, lyricsIds,
                                    latestSnap, latestDark, bundle, latestLyrics
                                )
                            }
                        }
                    } finally {
                        pendingResult?.finish()
                    }
                }
            }
        }

        private fun resolveLyricTriple(context: Context, snap: WidgetSnapshot): LyricTriple {
            if (!snap.hasTrack || snap.trackId.isBlank()) {
                return LyricTriple(current = context.getString(R.string.widget_lyrics_idle))
            }
            val lyrics = lyricsCache[snap.trackId]
            if (lyrics == null) {
                return LyricTriple(current = snap.title.ifBlank { context.getString(R.string.app_name) }, next = snap.artist)
            }
            if (lyrics.lines.isNotEmpty()) {
                val idx = lyrics.activeLine(snap.positionMs).coerceIn(0, lyrics.lines.lastIndex)
                return LyricTriple(
                    prev = lyrics.lines.getOrNull(idx - 1)?.text.orEmpty(),
                    current = lyrics.lines[idx].text,
                    next = lyrics.lines.getOrNull(idx + 1)?.text.orEmpty()
                )
            }
            val plainLines = lyrics.text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(3).toList()
            return if (plainLines.isNotEmpty()) {
                LyricTriple(
                    prev = plainLines.getOrNull(0).orEmpty(),
                    current = plainLines.getOrNull(1) ?: plainLines[0],
                    next = plainLines.getOrNull(2).orEmpty()
                )
            } else {
                LyricTriple(current = snap.title, next = snap.artist)
            }
        }

        private fun pushToAllWidgets(
            context: Context,
            manager: AppWidgetManager,
            vinylIds: IntArray,
            lyricsIds: IntArray,
            snap: WidgetSnapshot,
            isDark: Boolean,
            visuals: WidgetVisualBundle?,
            lyricTriple: LyricTriple
        ) {
            vinylIds.forEach { widgetId ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Android 12-17 live responsive size mapping: smoothly morphs while user drags resize handles!
                    val compactView = buildVinylRemoteViews(context, R.layout.widget_yonsound_player, snap, isDark, visuals, lyricTriple, isSquare = false, isLarge = false, isTall = false)
                    val squareView = buildVinylRemoteViews(context, R.layout.widget_yonsound_player_square, snap, isDark, visuals, lyricTriple, isSquare = true, isLarge = false, isTall = false)
                    val largeView = buildVinylRemoteViews(context, R.layout.widget_yonsound_player_large, snap, isDark, visuals, lyricTriple, isSquare = false, isLarge = true, isTall = false)
                    val tallView = buildVinylRemoteViews(context, R.layout.widget_yonsound_player_tall, snap, isDark, visuals, lyricTriple, isSquare = false, isLarge = true, isTall = true)
                    val responsive = RemoteViews(
                        mapOf(
                            SizeF(110f, 100f) to squareView,
                            SizeF(215f, 56f) to compactView,
                            SizeF(215f, 105f) to largeView,
                            SizeF(215f, 180f) to tallView
                        )
                    )
                    manager.updateAppWidget(widgetId, responsive)
                } else {
                    val options = manager.getAppWidgetOptions(widgetId)
                    val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    val isTall = minH >= 180 && (minW == 0 || minW >= 215)
                    val isLarge = !isTall && minH >= 105 && (minW == 0 || minW >= 215)
                    val isSquare = !isTall && !isLarge && minH >= 105 && minW in 1..214
                    val layoutId = when {
                        isTall -> R.layout.widget_yonsound_player_tall
                        isLarge -> R.layout.widget_yonsound_player_large
                        isSquare -> R.layout.widget_yonsound_player_square
                        else -> R.layout.widget_yonsound_player
                    }
                    val views = buildVinylRemoteViews(context, layoutId, snap, isDark, visuals, lyricTriple, isSquare, isLarge || isTall, isTall)
                    manager.updateAppWidget(widgetId, views)
                }
            }

            lyricsIds.forEach { widgetId ->
                val views = buildLyricsRemoteViews(context, snap, isDark, visuals, lyricTriple)
                manager.updateAppWidget(widgetId, views)
            }
        }

        private fun buildVinylRemoteViews(
            context: Context,
            layoutId: Int,
            snap: WidgetSnapshot,
            isDark: Boolean,
            visuals: WidgetVisualBundle?,
            lyricTriple: LyricTriple,
            isSquare: Boolean,
            isLarge: Boolean,
            isTall: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, layoutId)
            val useLightColors = !isDark && !isSquare

            val titleColor = if (useLightColors) Color.parseColor("#152532") else Color.parseColor("#F6FAFE")
            val artistColor = if (useLightColors) Color.parseColor("#4B6678") else Color.parseColor("#C4D8E7")
            val brandColor = if (useLightColors) Color.parseColor("#3B6078") else Color.parseColor("#B5D4EA")
            val dimLyricColor = if (useLightColors) Color.parseColor("#6A8396") else Color.parseColor("#92AEBF")

            // Backdrop bitmap (adaptive Light or Dark, or full-bleed artwork on 2x2 square)
            if (snap.hasTrack && visuals != null) {
                val bgBmp = when {
                    isSquare -> visuals.rawSquare
                    isDark -> visuals.darkBackdrop
                    else -> visuals.lightBackdrop
                }
                views.setImageViewBitmap(R.id.widget_backdrop, bgBmp)
                views.setViewVisibility(R.id.widget_backdrop, View.VISIBLE)
            } else {
                views.setImageViewBitmap(R.id.widget_backdrop, renderIdleBackdropBitmap(isDark))
                views.setViewVisibility(R.id.widget_backdrop, View.VISIBLE)
            }

            views.setTextViewText(R.id.widget_brand_tag, if (snap.hasTrack && snap.isPlaying) "YONSOUND · LIVE" else "YONSOUND")
            views.setTextColor(R.id.widget_brand_tag, brandColor)

            views.setTextViewText(
                R.id.widget_title,
                if (snap.hasTrack && snap.title.isNotBlank()) snap.title else context.getString(R.string.app_name)
            )
            views.setTextColor(R.id.widget_title, titleColor)

            views.setTextViewText(
                R.id.widget_artist,
                if (snap.hasTrack) snap.artist else context.getString(R.string.widget_idle)
            )
            views.setTextColor(R.id.widget_artist, artistColor)
            views.setViewVisibility(R.id.widget_artist, if (!snap.hasTrack || snap.artist.isNotBlank()) View.VISIBLE else View.GONE)

            // Play / Pause pill adapts contrast to Light vs Dark surface
            views.setInt(
                R.id.widget_btn_play,
                "setBackgroundResource",
                if (useLightColors) R.drawable.widget_play_pill_bg_light else R.drawable.widget_play_pill_bg
            )
            val playIcon = when {
                useLightColors && snap.isPlaying -> R.drawable.ic_widget_pause_on_dark
                useLightColors && !snap.isPlaying -> R.drawable.ic_widget_play_on_dark
                snap.isPlaying -> R.drawable.ic_widget_pause
                else -> R.drawable.ic_widget_play
            }
            views.setImageViewResource(R.id.widget_btn_play, playIcon)
            views.setImageViewResource(
                R.id.widget_btn_prev,
                if (useLightColors) R.drawable.ic_widget_prev_ink else R.drawable.ic_widget_prev
            )
            views.setImageViewResource(
                R.id.widget_btn_next,
                if (useLightColors) R.drawable.ic_widget_next_ink else R.drawable.ic_widget_next
            )

            val playDesc = when {
                !snap.hasTrack -> R.string.widget_idle
                snap.isPlaying -> R.string.widget_pause
                else -> R.string.widget_play
            }
            views.setContentDescription(R.id.widget_btn_play, context.getString(playDesc))

            if (!isSquare) {
                if (snap.hasTrack && visuals != null) {
                    views.setImageViewBitmap(
                        R.id.widget_vinyl_icon,
                        if (snap.isPlaying) visuals.sleevePlaying else visuals.sleevePaused
                    )
                } else {
                    views.setImageViewResource(R.id.widget_vinyl_icon, R.drawable.ic_widget_vinyl)
                }
            }

            views.setViewVisibility(R.id.widget_btn_prev, if (snap.hasTrack) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_btn_next, if (snap.hasTrack) View.VISIBLE else View.GONE)

            val openPending = openAppPendingIntent(context)
            views.setOnClickPendingIntent(R.id.widget_text_container, openPending)
            if (!isSquare) {
                views.setOnClickPendingIntent(R.id.widget_vinyl_icon, openPending)
            }

            if (isLarge) {
                views.setInt(
                    R.id.widget_controls_strip,
                    "setBackgroundResource",
                    if (useLightColors) R.drawable.widget_controls_glass_bg_light else R.drawable.widget_controls_glass_bg_dark
                )
                views.setImageViewResource(
                    R.id.widget_btn_theme,
                    if (useLightColors) R.drawable.ic_widget_theme_ink else R.drawable.ic_widget_theme_light
                )
                views.setOnClickPendingIntent(
                    R.id.widget_btn_theme,
                    broadcastActionPendingIntent(context, ACTION_CYCLE_THEME, 105)
                )
                views.setViewVisibility(R.id.widget_btn_like, if (snap.hasTrack) View.VISIBLE else View.GONE)
                val likeIcon = when {
                    snap.isLiked -> R.drawable.ic_widget_like_filled
                    useLightColors -> R.drawable.ic_widget_like_outline_ink
                    else -> R.drawable.ic_widget_like_outline
                }
                views.setImageViewResource(R.id.widget_btn_like, likeIcon)
                views.setOnClickPendingIntent(
                    R.id.widget_btn_like,
                    broadcastActionPendingIntent(context, ACTION_TOGGLE_LIKE, 104)
                )
            }

            if (isTall) {
                views.setInt(
                    R.id.widget_lyric_card,
                    "setBackgroundResource",
                    if (useLightColors) R.drawable.widget_controls_glass_bg_light else R.drawable.widget_controls_glass_bg_dark
                )
                views.setTextViewText(R.id.widget_lyric_prev, lyricTriple.prev)
                views.setTextViewText(R.id.widget_lyric_current, lyricTriple.current)
                views.setTextViewText(R.id.widget_lyric_next, lyricTriple.next)
                views.setTextColor(R.id.widget_lyric_prev, dimLyricColor)
                views.setTextColor(R.id.widget_lyric_current, titleColor)
                views.setTextColor(R.id.widget_lyric_next, dimLyricColor)
                views.setViewVisibility(R.id.widget_lyric_prev, if (lyricTriple.prev.isNotBlank()) View.VISIBLE else View.GONE)
                views.setViewVisibility(R.id.widget_lyric_next, if (lyricTriple.next.isNotBlank()) View.VISIBLE else View.GONE)
                views.setOnClickPendingIntent(R.id.widget_lyric_card, openPending)
            }

            views.setOnClickPendingIntent(R.id.widget_btn_prev, broadcastActionPendingIntent(context, ACTION_PREV, 101))
            views.setOnClickPendingIntent(
                R.id.widget_btn_play,
                if (snap.hasTrack) broadcastActionPendingIntent(context, ACTION_PLAY_PAUSE, 102) else openPending
            )
            views.setOnClickPendingIntent(R.id.widget_btn_next, broadcastActionPendingIntent(context, ACTION_NEXT, 103))

            return views
        }

        private fun buildLyricsRemoteViews(
            context: Context,
            snap: WidgetSnapshot,
            isDark: Boolean,
            visuals: WidgetVisualBundle?,
            lyricTriple: LyricTriple
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_yonsound_lyrics)
            val useLight = !isDark
            val titleColor = if (useLight) Color.parseColor("#152532") else Color.parseColor("#F6FAFE")
            val artistColor = if (useLight) Color.parseColor("#4B6678") else Color.parseColor("#C4D8E7")
            val brandColor = if (useLight) Color.parseColor("#3B6078") else Color.parseColor("#B5D4EA")
            val dimLyricColor = if (useLight) Color.parseColor("#6A8396") else Color.parseColor("#8FAAC0")

            val bgBmp = if (snap.hasTrack && visuals != null) {
                if (isDark) visuals.darkBackdrop else visuals.lightBackdrop
            } else {
                renderIdleBackdropBitmap(isDark)
            }
            views.setImageViewBitmap(R.id.widget_backdrop, bgBmp)

            if (snap.hasTrack && visuals != null) {
                views.setImageViewBitmap(
                    R.id.widget_vinyl_icon,
                    if (snap.isPlaying) visuals.sleevePlaying else visuals.sleevePaused
                )
            } else {
                views.setImageViewResource(R.id.widget_vinyl_icon, R.drawable.ic_widget_vinyl)
            }

            views.setTextViewText(
                R.id.widget_title,
                if (snap.hasTrack && snap.title.isNotBlank()) snap.title else context.getString(R.string.app_name)
            )
            views.setTextColor(R.id.widget_title, titleColor)
            views.setTextViewText(
                R.id.widget_artist,
                if (snap.hasTrack) snap.artist else context.getString(R.string.widget_idle)
            )
            views.setTextColor(R.id.widget_artist, artistColor)
            views.setTextColor(R.id.widget_brand_tag, brandColor)

            views.setTextViewText(R.id.widget_lyric_prev, lyricTriple.prev)
            views.setTextViewText(R.id.widget_lyric_current, lyricTriple.current)
            views.setTextViewText(R.id.widget_lyric_next, lyricTriple.next)
            views.setTextColor(R.id.widget_lyric_prev, dimLyricColor)
            views.setTextColor(R.id.widget_lyric_current, titleColor)
            views.setTextColor(R.id.widget_lyric_next, dimLyricColor)
            views.setViewVisibility(R.id.widget_lyric_prev, if (lyricTriple.prev.isNotBlank()) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_lyric_next, if (lyricTriple.next.isNotBlank()) View.VISIBLE else View.GONE)

            views.setInt(
                R.id.widget_btn_play,
                "setBackgroundResource",
                if (useLight) R.drawable.widget_play_pill_bg_light else R.drawable.widget_play_pill_bg
            )
            val playIcon = when {
                useLight && snap.isPlaying -> R.drawable.ic_widget_pause_on_dark
                useLight && !snap.isPlaying -> R.drawable.ic_widget_play_on_dark
                snap.isPlaying -> R.drawable.ic_widget_pause
                else -> R.drawable.ic_widget_play
            }
            views.setImageViewResource(R.id.widget_btn_play, playIcon)
            views.setImageViewResource(
                R.id.widget_btn_theme,
                if (useLight) R.drawable.ic_widget_theme_ink else R.drawable.ic_widget_theme_light
            )
            views.setImageViewResource(
                R.id.widget_btn_prev,
                if (useLight) R.drawable.ic_widget_prev_ink else R.drawable.ic_widget_prev
            )
            views.setImageViewResource(
                R.id.widget_btn_next,
                if (useLight) R.drawable.ic_widget_next_ink else R.drawable.ic_widget_next
            )
            val likeIcon = when {
                snap.isLiked -> R.drawable.ic_widget_like_filled
                useLight -> R.drawable.ic_widget_like_outline_ink
                else -> R.drawable.ic_widget_like_outline
            }
            views.setImageViewResource(R.id.widget_btn_like, likeIcon)
            views.setViewVisibility(R.id.widget_btn_like, if (snap.hasTrack) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_btn_prev, if (snap.hasTrack) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_btn_next, if (snap.hasTrack) View.VISIBLE else View.GONE)

            val openPending = openAppPendingIntent(context)
            views.setOnClickPendingIntent(R.id.widget_text_container, openPending)
            views.setOnClickPendingIntent(R.id.widget_vinyl_icon, openPending)
            views.setOnClickPendingIntent(R.id.widget_lyric_stage, openPending)
            views.setOnClickPendingIntent(R.id.widget_btn_theme, broadcastActionPendingIntent(context, ACTION_CYCLE_THEME, 105))
            views.setOnClickPendingIntent(R.id.widget_btn_like, broadcastActionPendingIntent(context, ACTION_TOGGLE_LIKE, 104))
            views.setOnClickPendingIntent(R.id.widget_btn_prev, broadcastActionPendingIntent(context, ACTION_PREV, 101))
            views.setOnClickPendingIntent(
                R.id.widget_btn_play,
                if (snap.hasTrack) broadcastActionPendingIntent(context, ACTION_PLAY_PAUSE, 102) else openPending
            )
            views.setOnClickPendingIntent(R.id.widget_btn_next, broadcastActionPendingIntent(context, ACTION_NEXT, 103))

            return views
        }

        private fun openAppPendingIntent(context: Context): PendingIntent {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                100,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun buildVisualBundle(squareArt: Bitmap): WidgetVisualBundle {
            val palette = runCatching { Palette.from(squareArt).maximumColorCount(12).generate() }.getOrNull()
            val primaryRgb = palette?.vibrantSwatch?.rgb
                ?: palette?.mutedSwatch?.rgb
                ?: palette?.dominantSwatch?.rgb
                ?: 0xFF345773.toInt()
            val darkRgb = palette?.darkMutedSwatch?.rgb
                ?: palette?.darkVibrantSwatch?.rgb
                ?: 0xFF122131.toInt()
            val lightRgb = palette?.lightVibrantSwatch?.rgb
                ?: palette?.lightMutedSwatch?.rgb
                ?: primaryRgb

            return WidgetVisualBundle(
                rawSquare = squareArt,
                sleevePlaying = renderSleeveWithVinylBitmap(squareArt, showVinyl = true, accentRgb = primaryRgb),
                sleevePaused = renderSleeveWithVinylBitmap(squareArt, showVinyl = false, accentRgb = primaryRgb),
                darkBackdrop = renderAdaptiveBackdropBitmap(primaryRgb, darkRgb, isDark = true),
                lightBackdrop = renderAdaptiveBackdropBitmap(lightRgb, primaryRgb, isDark = false)
            )
        }

        @Volatile
        private var cachedIdleDarkBackdrop: Bitmap? = null

        @Volatile
        private var cachedIdleLightBackdrop: Bitmap? = null

        private fun renderIdleBackdropBitmap(isDark: Boolean): Bitmap {
            if (isDark) {
                cachedIdleDarkBackdrop?.takeUnless { it.isRecycled }?.let { return it }
                return renderAdaptiveBackdropBitmap(0xFF345773.toInt(), 0xFF101F2E.toInt(), isDark = true).also {
                    cachedIdleDarkBackdrop = it
                }
            } else {
                cachedIdleLightBackdrop?.takeUnless { it.isRecycled }?.let { return it }
                return renderAdaptiveBackdropBitmap(0xFF9AC2DC.toInt(), 0xFF6B97B4.toInt(), isDark = false).also {
                    cachedIdleLightBackdrop = it
                }
            }
        }

        private fun renderSleeveWithVinylBitmap(
            squareArt: Bitmap,
            showVinyl: Boolean,
            accentRgb: Int
        ): Bitmap {
            val h = 168
            val w = 212
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val sleeveSize = 152f
            val top = (h - sleeveSize) / 2f
            val left = if (showVinyl) 4f else (w - sleeveSize) / 2f

            if (showVinyl) {
                val discRadius = 64f
                val discCx = left + sleeveSize - 10f
                val discCy = h / 2f

                val vinylPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        discCx,
                        discCy,
                        discRadius,
                        intArrayOf(0xFF23394E.toInt(), 0xFF101D2B.toInt(), 0xFF070D14.toInt()),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawCircle(discCx, discCy, discRadius, vinylPaint)

                val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f
                    color = Color.argb(46, 255, 255, 255)
                }
                canvas.drawCircle(discCx, discCy, discRadius * 0.80f, groovePaint)
                canvas.drawCircle(discCx, discCy, discRadius * 0.62f, groovePaint)

                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = blendRgb(accentRgb, 0xFF93BCD6.toInt(), 0.35f) }
                canvas.drawCircle(discCx, discCy, 22f, labelPaint)
                val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A131D.toInt() }
                canvas.drawCircle(discCx, discCy, 7f, spindlePaint)

                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = Color.argb(95, 255, 255, 255)
                }
                canvas.drawCircle(discCx, discCy, discRadius - 1f, rimPaint)
            }

            val dstRect = RectF(left, top, left + sleeveSize, top + sleeveSize)
            val cornerRadius = sleeveSize * 0.19f
            canvas.save()
            val clip = Path().apply { addRoundRect(dstRect, cornerRadius, cornerRadius, Path.Direction.CW) }
            canvas.clipPath(clip)
            val minSide = minOf(squareArt.width, squareArt.height)
            val srcX = (squareArt.width - minSide) / 2
            val srcY = (squareArt.height - minSide) / 2
            canvas.drawBitmap(
                squareArt,
                Rect(srcX, srcY, srcX + minSide, srcY + minSide),
                dstRect,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            canvas.restore()

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
                color = Color.argb(90, 255, 255, 255)
            }
            canvas.drawRoundRect(dstRect, cornerRadius, cornerRadius, borderPaint)
            return out
        }

        private fun renderAdaptiveBackdropBitmap(primaryRgb: Int, secondaryRgb: Int, isDark: Boolean): Bitmap {
            val w = 240
            val h = 120
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            val canvas = Canvas(out)

            val colors = if (isDark) {
                intArrayOf(
                    blendRgb(primaryRgb, 0xFF152536.toInt(), 0.44f),
                    blendRgb(secondaryRgb, 0xFF0E1B28.toInt(), 0.58f),
                    blendRgb(secondaryRgb, 0xFF08101A.toInt(), 0.78f)
                )
            } else {
                // Calm Porcelain luminous pastel wash for Light Mode widgets
                intArrayOf(
                    blendRgb(primaryRgb, 0xFFFAFDFF.toInt(), 0.76f),
                    blendRgb(secondaryRgb, 0xFFF0F6FB.toInt(), 0.80f),
                    blendRgb(secondaryRgb, 0xFFE4EFF7.toInt(), 0.76f)
                )
            }

            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    colors, floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradPaint)

            val bloomColor = Color.argb(
                if (isDark) 88 else 56,
                Color.red(primaryRgb),
                Color.green(primaryRgb),
                Color.blue(primaryRgb)
            )
            val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.22f, h * 0.14f, w * 0.65f,
                    intArrayOf(bloomColor, Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bloomPaint)
            return out
        }

        private fun blendRgb(c1: Int, c2: Int, ratio: Float): Int {
            val inv = 1f - ratio
            val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255)
            val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255)
            val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }

        private fun isSafeLocalArtworkUri(context: Context, rawUrl: String): Boolean {
            if (!rawUrl.startsWith("file://", ignoreCase = true)) return false
            return runCatching {
                val file = File(URI(rawUrl)).canonicalFile
                val allowedFilesDir = File(context.filesDir, "local_artwork").canonicalFile
                val allowedCacheDir = File(context.cacheDir, "local_artwork").canonicalFile
                val inAllowedDir = file.path.startsWith(allowedFilesDir.path) ||
                    file.path.startsWith(allowedCacheDir.path)
                inAllowedDir && file.isFile && file.length() > 0L
            }.getOrDefault(false)
        }

        private fun decodeLocalArtworkSquare(context: Context, fileUri: String): Bitmap? {
            if (!isSafeLocalArtworkUri(context, fileUri)) return null
            return runCatching {
                val file = File(URI(fileUri))
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= WIDGET_ARTWORK_PX &&
                    bounds.outHeight / (sample * 2) >= WIDGET_ARTWORK_PX
                ) {
                    sample *= 2
                }
                val raw = BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                ) ?: return null
                cropCenterSquare(raw, WIDGET_ARTWORK_PX)
            }.getOrNull()
        }

        private fun isSafeArtworkUrl(rawUrl: String): Boolean {
            if (!rawUrl.startsWith("https://", ignoreCase = true) || rawUrl.length > 2048) return false
            val parsed = runCatching { URL(rawUrl) }.getOrNull() ?: return false
            val host = parsed.host?.lowercase().orEmpty()
            if (host.isBlank() || host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return false
            return true
        }

        private fun readDiskCachedArtwork(context: Context, sizedUrl: String): Bitmap? {
            return runCatching {
                val cacheDir = File(context.cacheDir, WIDGET_ART_CACHE_DIR)
                val file = File(cacheDir, "${widgetArtCacheKey(sizedUrl)}.png")
                if (!file.isFile || file.length() <= 0L) return null
                val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return null
                file.setLastModified(System.currentTimeMillis())
                decoded
            }.getOrNull()
        }

        private fun writeDiskCachedArtwork(context: Context, sizedUrl: String, bitmap: Bitmap) {
            runCatching {
                val cacheDir = File(context.cacheDir, WIDGET_ART_CACHE_DIR)
                if (!cacheDir.exists()) cacheDir.mkdirs()
                val target = File(cacheDir, "${widgetArtCacheKey(sizedUrl)}.png")
                val temp = File(cacheDir, "${target.name}.tmp")
                FileOutputStream(temp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
                }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                target.setLastModified(System.currentTimeMillis())
                pruneWidgetArtCache(cacheDir, MAX_DISK_CACHE_FILES)
            }
        }

        private fun fetchSquareArtwork(artworkUrl: String): Bitmap? {
            if (!isSafeArtworkUrl(artworkUrl)) return null
            return runCatching {
                val parsedUrl = URL(artworkUrl)
                val resolved = InetAddress.getAllByName(parsedUrl.host)
                if (resolved.isEmpty() || resolved.any {
                        it.isAnyLocalAddress || it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress
                    }
                ) {
                    return null
                }
                val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4_000
                    readTimeout = 4_000
                    instanceFollowRedirects = false
                }
                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
                    val bytes = conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_ARTWORK_BYTES) return null
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                    var sampleSize = 1
                    while (bounds.outWidth / (sampleSize * 2) >= WIDGET_ARTWORK_PX &&
                        bounds.outHeight / (sampleSize * 2) >= WIDGET_ARTWORK_PX
                    ) {
                        sampleSize *= 2
                    }
                    val raw = BitmapFactory.decodeByteArray(
                        bytes,
                        0,
                        bytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    ) ?: return null
                    cropCenterSquare(raw, WIDGET_ARTWORK_PX)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

        private fun cropCenterSquare(raw: Bitmap, targetPx: Int): Bitmap {
            val minSide = minOf(raw.width, raw.height)
            val srcX = (raw.width - minSide) / 2
            val srcY = (raw.height - minSide) / 2
            val out = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawBitmap(
                raw,
                Rect(srcX, srcY, srcX + minSide, srcY + minSide),
                RectF(0f, 0f, targetPx.toFloat(), targetPx.toFloat()),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            raw.recycle()
            return out
        }

        private fun broadcastActionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, YonsoundWidgetActionReceiver::class.java).apply {
                this.action = action
                setPackage(context.packageName)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        internal fun widgetArtCacheKey(url: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
            val hex = StringBuilder(24)
            for (i in 0 until 12) {
                val b = digest[i].toInt() and 0xFF
                hex.append("0123456789abcdef"[b ushr 4])
                hex.append("0123456789abcdef"[b and 0x0F])
            }
            return hex.toString()
        }

        internal fun pruneWidgetArtCache(cacheDir: File, maxFiles: Int = MAX_DISK_CACHE_FILES) {
            val files = cacheDir.listFiles { file -> file.isFile && !file.name.endsWith(".tmp") } ?: return
            if (files.size <= maxFiles) return
            files.sortedBy { it.lastModified() }
                .take(files.size - maxFiles)
                .forEach { stale -> runCatching { stale.delete() } }
        }
    }
}

/**
 * Dedicated Live Synced Lyrics & Mini Player home screen widget (`YonSound Live Lyrics`).
 * Supports offline `.lrc` / embedded FLAC/MP3/M4A lyrics and LRCLIB online lyrics,
 * plus automatic Light/Dark theme sync and 1-tap theme toggle.
 */
class YonsoundLyricsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        YonsoundWidgetProvider.refreshAllWidgets(context, goAsyncProvider = ::goAsync)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        YonsoundWidgetProvider.refreshAllWidgets(context, goAsyncProvider = ::goAsync)
    }
}

/**
 * Non-exported internal receiver handling widget playback controls, theme switching,
 * and state-change broadcasts from [YonsoundMediaService].
 */
class YonsoundWidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            YonsoundWidgetProvider.ACTION_WIDGET_STATE_CHANGED -> {
                val positionTickOnly = intent.getBooleanExtra("positionTickOnly", false)
                context.getSharedPreferences(YonsoundWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(YonsoundWidgetProvider.KEY_TRACK_ID, intent.getStringExtra("trackId").orEmpty())
                    .putString(YonsoundWidgetProvider.KEY_TITLE, intent.getStringExtra("title").orEmpty())
                    .putString(YonsoundWidgetProvider.KEY_ARTIST, intent.getStringExtra("artist").orEmpty())
                    .putString(YonsoundWidgetProvider.KEY_ALBUM, intent.getStringExtra("album").orEmpty())
                    .putString(YonsoundWidgetProvider.KEY_ARTWORK_URL, intent.getStringExtra("artworkUrl").orEmpty())
                    .putBoolean(YonsoundWidgetProvider.KEY_IS_PLAYING, intent.getBooleanExtra("isPlaying", false))
                    .putBoolean(YonsoundWidgetProvider.KEY_HAS_TRACK, intent.getBooleanExtra("hasTrack", false))
                    .putBoolean(YonsoundWidgetProvider.KEY_IS_LIKED, intent.getBooleanExtra("isLiked", false))
                    .putLong(YonsoundWidgetProvider.KEY_POSITION_MS, intent.getLongExtra("positionMs", 0L))
                    .putLong(YonsoundWidgetProvider.KEY_DURATION_MS, intent.getLongExtra("durationMs", 0L))
                    .putString(YonsoundWidgetProvider.KEY_LOCAL_URI, intent.getStringExtra("localUri").orEmpty())
                    .putString(YonsoundWidgetProvider.KEY_AUDIO_FORMAT, intent.getStringExtra("audioFormat").orEmpty())
                    .apply()

                YonsoundWidgetProvider.refreshAllWidgets(
                    context = context,
                    positionTickOnly = positionTickOnly,
                    goAsyncProvider = ::goAsync
                )
            }
            YonsoundWidgetProvider.ACTION_CYCLE_THEME -> {
                YonsoundWidgetProvider.cycleWidgetThemeOverride(context)
            }
            YonsoundWidgetProvider.ACTION_PLAY_PAUSE,
            YonsoundWidgetProvider.ACTION_NEXT,
            YonsoundWidgetProvider.ACTION_PREV,
            YonsoundWidgetProvider.ACTION_TOGGLE_LIKE -> {
                val action = intent.action ?: return
                val runningService = YonsoundMediaService.activeInstance
                if (runningService != null) {
                    runningService.handleWidgetCommand(action)
                } else {
                    val openApp = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    runCatching { context.startActivity(openApp) }
                }
            }
        }
    }
}
