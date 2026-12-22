package com.yonsound.app

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.annotation.ExperimentalCoilApi
import coil.disk.DiskCache
import coil.imageLoader
import java.io.File

class YonsoundApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, COIL_ART_CACHE_DIR))
                    .maxSizeBytes(COIL_ART_CACHE_MAX_BYTES)
                    .build()
            }
            .build()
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
