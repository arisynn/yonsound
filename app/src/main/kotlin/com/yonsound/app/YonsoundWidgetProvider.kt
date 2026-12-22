package com.yonsound.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.engine.playback.YonsoundMediaService
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Blue Mist home screen player widget for YonSound.
 * Exported exclusively for `APPWIDGET_UPDATE`; all internal playback and state-sync actions
 * are isolated in [YonsoundWidgetActionReceiver] (`android:exported="false"`).
 */
class YonsoundWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val title = prefs.getString(KEY_TITLE, "").orEmpty()
        val artist = prefs.getString(KEY_ARTIST, "").orEmpty()
        val artworkUrl = prefs.getString(KEY_ARTWORK_URL, "").orEmpty()
        val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
        val hasTrack = prefs.getBoolean(KEY_HAS_TRACK, false)
        refreshWidgets(
            context = context,
            manager = appWidgetManager,
            widgetIds = appWidgetIds,
            title = title,
            artist = artist,
            artworkUrl = artworkUrl,
            isPlaying = isPlaying,
            hasTrack = hasTrack,
            goAsyncProvider = ::goAsync
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    companion object {
        const val ACTION_WIDGET_STATE_CHANGED = "com.yonsound.app.WIDGET_STATE_CHANGED"
        internal const val ACTION_PLAY_PAUSE = "com.yonsound.engine.WIDGET_PLAY_PAUSE"
        internal const val ACTION_NEXT = "com.yonsound.engine.WIDGET_NEXT"
        internal const val ACTION_PREV = "com.yonsound.engine.WIDGET_PREV"
        internal const val PREFS_NAME = "yonsound_widget_prefs"
        private const val MAX_ARTWORK_BYTES = 2 * 1024 * 1024
        private const val WIDGET_ARTWORK_PX = 180
        internal const val WIDGET_ART_CACHE_DIR = "widget_art"
        internal const val MAX_DISK_CACHE_FILES = 15
        internal const val KEY_TITLE = "title"
        internal const val KEY_ARTIST = "artist"
        internal const val KEY_ARTWORK_URL = "artwork_url"
        internal const val KEY_IS_PLAYING = "is_playing"
        internal const val KEY_HAS_TRACK = "has_track"

        private val artworkExecutor = Executors.newSingleThreadExecutor()
        @Volatile
        private var artworkCache: LruCache<String, Bitmap>? = null

        private fun getOrCreateArtworkCache(): LruCache<String, Bitmap> {
            return artworkCache ?: synchronized(this) {
                artworkCache ?: LruCache<String, Bitmap>(6).also { artworkCache = it }
            }
        }

        /** Evicts all in-memory widget cover bitmaps when user clears temporary app cache. */
        internal fun clearArtworkMemoryCache() {
            runCatching { artworkCache?.evictAll() }
        }

        internal fun refreshWidgets(
            context: Context,
            manager: AppWidgetManager,
            widgetIds: IntArray,
            title: String,
            artist: String,
            artworkUrl: String,
            isPlaying: Boolean,
            hasTrack: Boolean,
            goAsyncProvider: () -> BroadcastReceiver.PendingResult
        ) {
            if (widgetIds.isEmpty()) return
            val sizedArtworkUrl = artworkUrl.withArtworkSize(WIDGET_ARTWORK_PX).orEmpty()
            val canLoadArtwork = hasTrack && isSafeArtworkUrl(sizedArtworkUrl)
            val cache = if (canLoadArtwork) getOrCreateArtworkCache() else null
            val cachedArt = if (canLoadArtwork) cache?.get(sizedArtworkUrl) else null
            widgetIds.forEach { widgetId ->
                updateWidget(context, manager, widgetId, title, artist, isPlaying, hasTrack, cachedArt)
            }
            if (canLoadArtwork && cachedArt == null) {
                val pendingResult = goAsyncProvider()
                artworkExecutor.execute {
                    try {
                        val resolved = readDiskCachedArtwork(context, sizedArtworkUrl)
                            ?: fetchRoundedArtwork(context, sizedArtworkUrl)?.also { bmp ->
                                writeDiskCachedArtwork(context, sizedArtworkUrl, bmp)
                            }
                        if (resolved != null) {
                            getOrCreateArtworkCache().put(sizedArtworkUrl, resolved)
                            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            if (prefs.getString(KEY_ARTWORK_URL, "") == artworkUrl && prefs.getBoolean(KEY_HAS_TRACK, false)) {
                                widgetIds.forEach { widgetId ->
                                    updateWidget(
                                        context,
                                        manager,
                                        widgetId,
                                        prefs.getString(KEY_TITLE, "").orEmpty(),
                                        prefs.getString(KEY_ARTIST, "").orEmpty(),
                                        prefs.getBoolean(KEY_IS_PLAYING, false),
                                        true,
                                        resolved
                                    )
                                }
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            title: String,
            artist: String,
            isPlaying: Boolean,
            hasTrack: Boolean,
            artworkBitmap: Bitmap?
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_yonsound_player)
            views.setViewVisibility(R.id.widget_brand_tag, if (hasTrack) View.VISIBLE else View.GONE)
            views.setTextViewText(
                R.id.widget_title,
                if (hasTrack && title.isNotBlank()) title else context.getString(R.string.app_name)
            )
            views.setTextViewText(
                R.id.widget_artist,
                if (hasTrack) artist else context.getString(R.string.widget_idle)
            )
            views.setImageViewResource(
                R.id.widget_btn_play,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            if (hasTrack && artworkBitmap != null) {
                views.setImageViewBitmap(R.id.widget_vinyl_icon, artworkBitmap)
            } else {
                views.setImageViewResource(R.id.widget_vinyl_icon, R.drawable.ic_widget_vinyl)
            }

            val width = manager.getAppWidgetOptions(widgetId).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            views.setViewVisibility(R.id.widget_vinyl_icon, if (!hasTrack || width == 0 || width >= 180) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_artist, if (!hasTrack || artist.isNotBlank()) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_btn_prev, if (hasTrack) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_btn_next, if (hasTrack) View.VISIBLE else View.GONE)
            val playDescription = when {
                !hasTrack -> R.string.widget_idle
                isPlaying -> R.string.widget_pause
                else -> R.string.widget_play
            }
            views.setContentDescription(R.id.widget_btn_play, context.getString(playDescription))

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                100,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_text_container, openPending)
            views.setOnClickPendingIntent(R.id.widget_vinyl_icon, openPending)

            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                broadcastActionPendingIntent(context, ACTION_PREV, 101)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_play,
                if (hasTrack) broadcastActionPendingIntent(context, ACTION_PLAY_PAUSE, 102) else openPending
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                broadcastActionPendingIntent(context, ACTION_NEXT, 103)
            )

            manager.updateAppWidget(widgetId, views)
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
                    bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                target.setLastModified(System.currentTimeMillis())
                pruneWidgetArtCache(cacheDir, MAX_DISK_CACHE_FILES)
            }
        }

        private fun fetchRoundedArtwork(context: Context, artworkUrl: String): Bitmap? {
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
                    val sizePx = (48f * context.resources.displayMetrics.density).toInt().coerceIn(96, 192)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                    var sampleSize = 1
                    while (bounds.outWidth / (sampleSize * 2) >= sizePx && bounds.outHeight / (sampleSize * 2) >= sizePx) {
                        sampleSize *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
                    val radiusPx = sizePx * 0.24f
                    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(out)
                    val clip = Path().apply {
                        addRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), radiusPx, radiusPx, Path.Direction.CW)
                    }
                    canvas.clipPath(clip)
                    val minSide = minOf(raw.width, raw.height)
                    val srcX = (raw.width - minSide) / 2
                    val srcY = (raw.height - minSide) / 2
                    val srcRect = android.graphics.Rect(srcX, srcY, srcX + minSide, srcY + minSide)
                    val dstRect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
                    canvas.drawBitmap(raw, srcRect, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    raw.recycle()
                    out
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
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
 * Non-exported internal receiver handling widget playback controls and state-change broadcasts
 * from [YonsoundMediaService] so external apps cannot spoof widget state or media actions.
 */
class YonsoundWidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            YonsoundWidgetProvider.ACTION_WIDGET_STATE_CHANGED -> {
                val title = intent.getStringExtra("title").orEmpty()
                val artist = intent.getStringExtra("artist").orEmpty()
                val artworkUrl = intent.getStringExtra("artworkUrl").orEmpty()
                val isPlaying = intent.getBooleanExtra("isPlaying", false)
                val hasTrack = intent.getBooleanExtra("hasTrack", false)

                context.getSharedPreferences(YonsoundWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(YonsoundWidgetProvider.KEY_TITLE, title)
                    .putString(YonsoundWidgetProvider.KEY_ARTIST, artist)
                    .putString(YonsoundWidgetProvider.KEY_ARTWORK_URL, artworkUrl)
                    .putBoolean(YonsoundWidgetProvider.KEY_IS_PLAYING, isPlaying)
                    .putBoolean(YonsoundWidgetProvider.KEY_HAS_TRACK, hasTrack)
                    .apply()

                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, YonsoundWidgetProvider::class.java))
                YonsoundWidgetProvider.refreshWidgets(
                    context = context,
                    manager = manager,
                    widgetIds = ids,
                    title = title,
                    artist = artist,
                    artworkUrl = artworkUrl,
                    isPlaying = isPlaying,
                    hasTrack = hasTrack,
                    goAsyncProvider = ::goAsync
                )
            }
            YonsoundWidgetProvider.ACTION_PLAY_PAUSE,
            YonsoundWidgetProvider.ACTION_NEXT,
            YonsoundWidgetProvider.ACTION_PREV -> {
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
