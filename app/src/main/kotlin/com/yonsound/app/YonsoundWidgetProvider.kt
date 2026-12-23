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
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews
import androidx.palette.graphics.Palette
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.engine.playback.YonsoundMediaService
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Adaptive Blue Mist home screen player widget for YonSound.
 *
 * Supports three responsive layouts based on launcher dimensions:
 * - `4x2` Editorial Hero card (adaptive artwork ambient backdrop + sleeve with peeking vinyl + Like/Prev/Play/Next)
 * - `4x1` Compact bar (adaptive backdrop + sleeve with peeking vinyl + Prev/Play/Next)
 * - `2x2` Square vinyl tile (full-bleed artwork + vignette + floating Play/Pause + Prev/Next)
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
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        refreshWidgets(
            context = context,
            manager = appWidgetManager,
            widgetIds = appWidgetIds,
            title = prefs.getString(KEY_TITLE, "").orEmpty(),
            artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
            artworkUrl = prefs.getString(KEY_ARTWORK_URL, "").orEmpty(),
            isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
            hasTrack = prefs.getBoolean(KEY_HAS_TRACK, false),
            isLiked = prefs.getBoolean(KEY_IS_LIKED, false),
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

    private data class WidgetVisualBundle(
        val rawSquare: Bitmap,
        val sleevePlaying: Bitmap,
        val sleevePaused: Bitmap,
        val adaptiveBackdrop: Bitmap
    )

    companion object {
        const val ACTION_WIDGET_STATE_CHANGED = "com.yonsound.app.WIDGET_STATE_CHANGED"
        internal const val ACTION_PLAY_PAUSE = "com.yonsound.engine.WIDGET_PLAY_PAUSE"
        internal const val ACTION_NEXT = "com.yonsound.engine.WIDGET_NEXT"
        internal const val ACTION_PREV = "com.yonsound.engine.WIDGET_PREV"
        internal const val ACTION_TOGGLE_LIKE = "com.yonsound.engine.WIDGET_TOGGLE_LIKE"
        internal const val PREFS_NAME = "yonsound_widget_prefs"
        private const val MAX_ARTWORK_BYTES = 2 * 1024 * 1024
        private const val WIDGET_ARTWORK_PX = 240
        internal const val WIDGET_ART_CACHE_DIR = "widget_art"
        internal const val MAX_DISK_CACHE_FILES = 15
        internal const val KEY_TITLE = "title"
        internal const val KEY_ARTIST = "artist"
        internal const val KEY_ARTWORK_URL = "artwork_url"
        internal const val KEY_IS_PLAYING = "is_playing"
        internal const val KEY_HAS_TRACK = "has_track"
        internal const val KEY_IS_LIKED = "is_liked"

        private val artworkExecutor = Executors.newSingleThreadExecutor()

        @Volatile
        private var visualCache: LruCache<String, WidgetVisualBundle>? = null

        private fun getOrCreateVisualCache(): LruCache<String, WidgetVisualBundle> {
            return visualCache ?: synchronized(this) {
                visualCache ?: LruCache<String, WidgetVisualBundle>(4).also { visualCache = it }
            }
        }

        /** Evicts all in-memory widget cover bitmaps when user clears temporary app cache. */
        internal fun clearArtworkMemoryCache() {
            runCatching { visualCache?.evictAll() }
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
            isLiked: Boolean = false,
            goAsyncProvider: () -> BroadcastReceiver.PendingResult
        ) {
            if (widgetIds.isEmpty()) return
            val isLocalArt = isSafeLocalArtworkUri(context, artworkUrl)
            val resolvedKeyUrl = if (isLocalArt) {
                artworkUrl
            } else {
                artworkUrl.withArtworkSize(WIDGET_ARTWORK_PX).orEmpty()
            }
            val canLoadArtwork = hasTrack && (isLocalArt || isSafeArtworkUrl(resolvedKeyUrl))
            val cache = if (canLoadArtwork) getOrCreateVisualCache() else null
            val cachedBundle = if (canLoadArtwork) cache?.get(resolvedKeyUrl) else null

            widgetIds.forEach { widgetId ->
                updateWidget(context, manager, widgetId, title, artist, isPlaying, hasTrack, isLiked, cachedBundle)
            }

            if (canLoadArtwork && cachedBundle == null) {
                val pendingResult = goAsyncProvider()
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
                            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            if (prefs.getString(KEY_ARTWORK_URL, "") == artworkUrl && prefs.getBoolean(KEY_HAS_TRACK, false)) {
                                widgetIds.forEach { widgetId ->
                                    updateWidget(
                                        context = context,
                                        manager = manager,
                                        widgetId = widgetId,
                                        title = prefs.getString(KEY_TITLE, "").orEmpty(),
                                        artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
                                        isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
                                        hasTrack = true,
                                        isLiked = prefs.getBoolean(KEY_IS_LIKED, false),
                                        visuals = bundle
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
            isLiked: Boolean,
            visuals: WidgetVisualBundle?
        ) {
            val options = manager.getAppWidgetOptions(widgetId)
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)

            val isLarge = minHeightDp >= 105 && (minWidthDp == 0 || minWidthDp >= 215)
            val isSquare = !isLarge && minHeightDp >= 105 && minWidthDp in 1..214
            val layoutId = when {
                isLarge -> R.layout.widget_yonsound_player_large
                isSquare -> R.layout.widget_yonsound_player_square
                else -> R.layout.widget_yonsound_player
            }

            val views = RemoteViews(context.packageName, layoutId)

            // Adaptive ambient backdrop (or full-bleed artwork on 2x2 square tile)
            if (hasTrack && visuals != null) {
                if (isSquare) {
                    views.setImageViewBitmap(R.id.widget_backdrop, visuals.rawSquare)
                } else {
                    views.setImageViewBitmap(R.id.widget_backdrop, visuals.adaptiveBackdrop)
                }
                views.setViewVisibility(R.id.widget_backdrop, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_backdrop, View.GONE)
            }

            val brandLabel = when {
                !hasTrack -> "YONSOUND"
                isPlaying -> "YONSOUND · LIVE"
                else -> "YONSOUND"
            }
            views.setTextViewText(R.id.widget_brand_tag, brandLabel)
            views.setViewVisibility(R.id.widget_brand_tag, View.VISIBLE)

            views.setTextViewText(
                R.id.widget_title,
                if (hasTrack && title.isNotBlank()) title else context.getString(R.string.app_name)
            )
            views.setTextViewText(
                R.id.widget_artist,
                if (hasTrack) artist else context.getString(R.string.widget_idle)
            )
            views.setViewVisibility(R.id.widget_artist, if (!hasTrack || artist.isNotBlank()) View.VISIBLE else View.GONE)

            views.setImageViewResource(
                R.id.widget_btn_play,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            val playDescription = when {
                !hasTrack -> R.string.widget_idle
                isPlaying -> R.string.widget_pause
                else -> R.string.widget_play
            }
            views.setContentDescription(R.id.widget_btn_play, context.getString(playDescription))

            if (!isSquare) {
                if (hasTrack && visuals != null) {
                    views.setImageViewBitmap(
                        R.id.widget_vinyl_icon,
                        if (isPlaying) visuals.sleevePlaying else visuals.sleevePaused
                    )
                } else {
                    views.setImageViewResource(R.id.widget_vinyl_icon, R.drawable.ic_widget_vinyl)
                }
                views.setViewVisibility(
                    R.id.widget_vinyl_icon,
                    if (!hasTrack || minWidthDp == 0 || minWidthDp >= 180) View.VISIBLE else View.GONE
                )
            }

            views.setViewVisibility(R.id.widget_btn_prev, if (hasTrack) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_btn_next, if (hasTrack) View.VISIBLE else View.GONE)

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
            if (!isSquare) {
                views.setOnClickPendingIntent(R.id.widget_vinyl_icon, openPending)
            }

            if (isLarge) {
                views.setViewVisibility(R.id.widget_btn_like, if (hasTrack) View.VISIBLE else View.GONE)
                views.setImageViewResource(
                    R.id.widget_btn_like,
                    if (isLiked) R.drawable.ic_widget_like_filled else R.drawable.ic_widget_like_outline
                )
                views.setOnClickPendingIntent(
                    R.id.widget_btn_like,
                    broadcastActionPendingIntent(context, ACTION_TOGGLE_LIKE, 104)
                )
            }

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

        private fun buildVisualBundle(squareArt: Bitmap): WidgetVisualBundle {
            val palette = runCatching { Palette.from(squareArt).maximumColorCount(12).generate() }.getOrNull()
            val primaryRgb = palette?.vibrantSwatch?.rgb
                ?: palette?.mutedSwatch?.rgb
                ?: palette?.dominantSwatch?.rgb
                ?: 0xFF345773.toInt()
            val darkRgb = palette?.darkMutedSwatch?.rgb
                ?: palette?.darkVibrantSwatch?.rgb
                ?: 0xFF122131.toInt()

            return WidgetVisualBundle(
                rawSquare = squareArt,
                sleevePlaying = renderSleeveWithVinylBitmap(squareArt, showVinyl = true, accentRgb = primaryRgb),
                sleevePaused = renderSleeveWithVinylBitmap(squareArt, showVinyl = false, accentRgb = primaryRgb),
                adaptiveBackdrop = renderAdaptiveBackdropBitmap(primaryRgb, darkRgb)
            )
        }

        /**
         * Renders the signature YonSound square rounded album sleeve with a dark grooved vinyl disc
         * peeking smoothly from behind the right edge when [showVinyl] is true.
         * Compact 210x168 px footprint keeps RemoteViews memory well below Android 17 limits.
         */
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

                // Outer glossy vinyl body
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

                // Subtle concentric vinyl grooves
                val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f
                    color = Color.argb(46, 255, 255, 255)
                }
                canvas.drawCircle(discCx, discCy, discRadius * 0.80f, groovePaint)
                canvas.drawCircle(discCx, discCy, discRadius * 0.62f, groovePaint)

                // Center label tinted with track accent
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = blendRgb(accentRgb, 0xFF93BCD6.toInt(), 0.35f) }
                canvas.drawCircle(discCx, discCy, 22f, labelPaint)
                val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A131D.toInt() }
                canvas.drawCircle(discCx, discCy, 7f, spindlePaint)

                // Crisp rim highlight
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = Color.argb(95, 255, 255, 255)
                }
                canvas.drawCircle(discCx, discCy, discRadius - 1f, rimPaint)
            }

            // Rounded album sleeve on top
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

            // Specular sleeve outline
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
                color = Color.argb(90, 255, 255, 255)
            }
            canvas.drawRoundRect(dstRect, cornerRadius, cornerRadius, borderPaint)

            return out
        }

        /**
         * Renders a lightweight 320x160 adaptive ambient backdrop from the track's artwork palette.
         */
        private fun renderAdaptiveBackdropBitmap(primaryRgb: Int, darkRgb: Int): Bitmap {
            val w = 320
            val h = 160
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val startColor = blendRgb(primaryRgb, 0xFF152536.toInt(), 0.42f)
            val midColor = blendRgb(darkRgb, 0xFF0E1B28.toInt(), 0.56f)
            val endColor = blendRgb(darkRgb, 0xFF08101A.toInt(), 0.78f)

            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    w.toFloat(),
                    h.toFloat(),
                    intArrayOf(startColor, midColor, endColor),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradPaint)

            // Soft top-left artwork glow bloom
            val bloomColor = Color.argb(
                92,
                Color.red(primaryRgb),
                Color.green(primaryRgb),
                Color.blue(primaryRgb)
            )
            val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.22f,
                    h * 0.12f,
                    w * 0.65f,
                    intArrayOf(bloomColor, Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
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
                val isLiked = intent.getBooleanExtra("isLiked", false)

                context.getSharedPreferences(YonsoundWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(YonsoundWidgetProvider.KEY_TITLE, title)
                    .putString(YonsoundWidgetProvider.KEY_ARTIST, artist)
                    .putString(YonsoundWidgetProvider.KEY_ARTWORK_URL, artworkUrl)
                    .putBoolean(YonsoundWidgetProvider.KEY_IS_PLAYING, isPlaying)
                    .putBoolean(YonsoundWidgetProvider.KEY_HAS_TRACK, hasTrack)
                    .putBoolean(YonsoundWidgetProvider.KEY_IS_LIKED, isLiked)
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
                    isLiked = isLiked,
                    goAsyncProvider = ::goAsync
                )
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
