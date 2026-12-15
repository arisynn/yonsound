package com.yonsound.engine.api

import android.content.Context
import com.yonsound.engine.YonsoundEngineImpl
import com.yonsound.engine.playback.YonsoundSourceBridge

/**
 * Entry point for obtaining the singleton [YonsoundEngine] instance.
 */
object YonsoundEngineProvider {
    @Volatile
    private var instance: YonsoundEngineImpl? = null

    fun get(context: Context): YonsoundEngine {
        val appContext = context.applicationContext
        YonsoundSourceBridge.configureCacheDir(appContext.cacheDir)
        return instance?.takeUnless { it.isReleased } ?: synchronized(this) {
            instance?.takeUnless { it.isReleased } ?: YonsoundEngineImpl(
                appContext = appContext,
                sourceProvider = YonsoundSourceBridge.provider
            ).also { instance = it }
        }
    }
}
