package com.yonsound.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.annotation.ExperimentalCoilApi
import coil.disk.DiskCache
import coil.imageLoader
import coil.memory.MemoryCache
import java.io.File

class YonsoundApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, COIL_ART_CACHE_DIR))
                    .maxSizeBytes(COIL_ART_CACHE_MAX_BYTES)
                    .build()
            }
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        val isLowMemory = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (isLowMemory) {
            runCatching { imageLoader.memoryCache?.clear() }
            runCatching { YonsoundWidgetProvider.clearArtworkMemoryCache() }
        }
    }

    companion object {
        internal const val COIL_ART_CACHE_DIR = "coil_art"
        internal const val COIL_ART_CACHE_MAX_BYTES = 35L * 1024L * 1024L

        @OptIn(ExperimentalCoilApi::class)
        internal fun clearCoilImageCaches(context: Context) {
            runCatching { context.imageLoader.diskCache?.clear() }
            runCatching { context.imageLoader.memoryCache?.clear() }
        }
    }
}
