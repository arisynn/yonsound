# YonSound Android App R8 / ProGuard rules

# Preserve readable stack traces for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Explicit keeps for AndroidManifest components & Home Screen Widgets
-keep class com.yonsound.app.MainActivity { *; }
-keep class com.yonsound.app.YonsoundApplication { *; }
-keep class com.yonsound.app.YonsoundWidgetProvider { *; }
-keep class com.yonsound.app.YonsoundLyricsWidgetProvider { *; }
-keep class com.yonsound.app.YonsoundWidgetActionReceiver { *; }

# Keep Kotlin enum values()/valueOf(String) used by preferences & .yonsound backup restore
-keepclassmembers enum com.yonsound.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep RemoteViews reflection-invoked methods on Android widgets
-keepclassmembers class * extends android.view.View {
    public void setBackgroundResource(int);
}

# Optional JVM / third-party annotations
-dontwarn kotlin.annotations.jvm.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
