# YonSound Engine consumer ProGuard/R8 rules

# Keep public engine API models, enums, and Android entry points
-keep class com.yonsound.engine.api.** { *; }
-keep class com.yonsound.engine.playback.YonsoundMediaService { *; }
-keep class com.yonsound.engine.playback.YonsoundArtworkContentProvider { *; }
-keep class com.yonsound.engine.session.YonsoundLoginActivity { *; }

# Keep Kotlin enum values()/valueOf(String) for persistence & backup restore
-keepclassmembers enum com.yonsound.engine.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Mozilla Rhino 1.8.1 (interpreter mode via initSafeStandardObjects)
# Keeps all runtime ES6 JS classes & message bundles while allowing R8 to strip desktop tools.
-keep class !org.mozilla.javascript.tools.**, org.mozilla.javascript.** { *; }
-keepclassmembers class !org.mozilla.javascript.tools.**, org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn javax.script.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn java.beans.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**

# OkHttp / Okio optional JVM security providers not bundled on Android
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
