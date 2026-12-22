package com.yonsound.engine.network

import com.yonsound.engine.api.YouTubeClient

/**
 * Sumber tunggal (single source of truth) untuk versi klien dan User-Agent bawaan YonSound.
 * Semua klien streaming, katalog, smart feed, next feed, dan visitor store membaca dari sini,
 * dan tetap bisa di-override saat runtime lewat [ClientProfileConfigs].
 */
internal object YonsoundClientVersions {
    const val WEB_REMIX_VERSION = "1.20260401.01.00"
    const val WEB_REMIX_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

    const val WEB_REMIX_AUTH_VERSION = "1.20260707.12.00"
    const val WEB_REMIX_AUTH_USER_AGENT = WEB_REMIX_USER_AGENT

    const val WEB_VERSION = "2.20260708.00.00"

    const val VISIONOS_VERSION = "1.02"
    const val VISIONOS_USER_AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

    const val IOS_PRODUCER_VERSION = "0.147.945"
    const val IOS_PRODUCER_USER_AGENT =
        "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    const val TV_DOWNGRADED_VERSION = "5.20260707"
    const val TV_SAMSUNG_USER_AGENT =
        "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1"

    const val ANDROID_VR_VERSION = "1.60.19"
    const val ANDROID_VR_USER_AGENT =
        "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

    const val ANDROID_KIDS_VERSION = "9.34.2"
    const val ANDROID_KIDS_USER_AGENT =
        "com.google.android.apps.youtube.kids/9.34.2 (Linux; U; Android 14) gzip"

    const val IOS_KIDS_VERSION = "9.34.2"
    const val IOS_KIDS_USER_AGENT =
        "com.google.ios.youtubekids/9.34.2 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    const val IOS_VERSION = "21.26.4"
    const val IOS_USER_AGENT =
        "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    const val WEB_EMBEDDED_VERSION = "2.20260708.00.00"
    const val WEB_EMBEDDED_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    const val MWEB_VERSION = "2.20260708.05.00"
    const val MWEB_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    const val TV_AUTH_VERSION = TV_DOWNGRADED_VERSION
    const val TV_AUTH_USER_AGENT =
        "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"

    fun defaultVersion(client: YouTubeClient): String = when (client) {
        YouTubeClient.VISIONOS -> VISIONOS_VERSION
        YouTubeClient.IOS_PRODUCER -> IOS_PRODUCER_VERSION
        YouTubeClient.TV_SAMSUNG -> TV_DOWNGRADED_VERSION
        YouTubeClient.ANDROID_VR -> ANDROID_VR_VERSION
        YouTubeClient.ANDROID_KIDS -> ANDROID_KIDS_VERSION
        YouTubeClient.IOS_KIDS -> IOS_KIDS_VERSION
        YouTubeClient.IOS -> IOS_VERSION
        YouTubeClient.WEB_EMBEDDED -> WEB_EMBEDDED_VERSION
        YouTubeClient.MWEB -> MWEB_VERSION
        YouTubeClient.TV_AUTH, YouTubeClient.TV_ANON -> TV_AUTH_VERSION
        YouTubeClient.WEB_REMIX_AUTH -> WEB_REMIX_AUTH_VERSION
        YouTubeClient.WEB_REMIX -> WEB_REMIX_VERSION
        YouTubeClient.WEB -> WEB_VERSION
    }
}
