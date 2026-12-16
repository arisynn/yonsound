plugins {
    application
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

version = Regex("versionName = \"([^\"]+)\"")
    .find(file("../app/build.gradle.kts").readText())!!.groupValues[1]

kotlin {
    jvmToolchain(21)
    sourceSets.named("main") {
        kotlin.srcDir("../yonsound-queue/src/main/kotlin")
        kotlin.srcDir("../yonsound-engine/src/main/kotlin")
        kotlin.include(
            "com/yonsound/desktop/**",
            "com/yonsound/queue/**",
            "com/yonsound/engine/api/**",
            "com/yonsound/engine/core/**",
            "com/yonsound/engine/network/**",
            "com/yonsound/engine/session/YonsoundCookies.kt",
            "com/yonsound/engine/session/YonsoundSession.kt",
            "com/yonsound/engine/cipher/**",
            "com/yonsound/engine/streaming/**",
            "com/yonsound/engine/catalog/**",
            "com/yonsound/engine/charts/**",
            "com/yonsound/engine/library/**",
            "com/yonsound/engine/lyrics/**",
            "com/yonsound/engine/radio/**",
            "com/yonsound/engine/search/**"
        )
        kotlin.exclude(
            "com/yonsound/engine/YonsoundEngineImpl.kt",
            "com/yonsound/engine/api/YonsoundEngineProvider.kt",
            "com/yonsound/engine/local/**",
            "com/yonsound/engine/playback/**",
            "com/yonsound/engine/session/YonsoundAccount.kt",
            "com/yonsound/engine/session/YonsoundAuthStore.kt",
            "com/yonsound/engine/session/YonsoundLoginActivity.kt",
            "com/yonsound/engine/session/YonsoundSessionKeeper.kt",
            "com/yonsound/engine/session/YonsoundWebRefresher.kt"
        )
    }
}

application {
    mainClass = "com.yonsound.desktop.DesktopLauncher"
    applicationName = "YonSound"
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    testImplementation(kotlin("test-junit"))
    val javafxVersion = "21.0.11"
    val explicitPlatform = providers.gradleProperty("yonsound.targetPlatform").orNull
    val javafxPlatform = explicitPlatform ?: run {
        val osName = System.getProperty("os.name").lowercase()
        val osArch = System.getProperty("os.arch").lowercase()
        when {
            osName.contains("win") -> "win"
            osName.contains("mac") -> if (osArch.contains("aarch64") || osArch.contains("arm64")) "mac-aarch64" else "mac"
            osArch.contains("aarch64") || osArch.contains("arm64") -> "linux-aarch64"
            else -> "linux"
        }
    }
    listOf("base", "graphics", "controls", "media").forEach { module ->
        implementation("org.openjfx:javafx-$module:$javafxVersion:$javafxPlatform") { isTransitive = false }
    }
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-javafx:1.9.0")
    implementation("org.mozilla:rhino:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
}

tasks.processResources {
    inputs.property("appVersion", project.version.toString())
    inputs.property("supabaseUrl", providers.environmentVariable("YONSOUND_SUPABASE_URL").orElse(""))
    inputs.property("supabasePublishableKey", providers.environmentVariable("YONSOUND_SUPABASE_PUBLISHABLE_KEY").orElse(""))
    filesMatching("yonsound.properties") {
        expand(
            "appVersion" to project.version.toString(),
            "supabaseUrl" to providers.environmentVariable("YONSOUND_SUPABASE_URL").getOrElse(""),
            "supabasePublishableKey" to providers.environmentVariable("YONSOUND_SUPABASE_PUBLISHABLE_KEY").getOrElse("")
        )
    }
    from("../docs/branding") { include("app-icon.png") }
    from("../assets/branding/icons/png") {
        include(
            "bug-report.png", "copy.png", "explore.png", "favorite-outline.png",
            "library.png", "library-empty.png", "lightbulb.png", "link.png", "lyrics.png",
            "pause.png", "person.png", "play.png", "queue-music.png", "search.png",
            "settings.png", "skip-next.png", "skip-previous.png", "vinyl-badge.png"
        )
        into("icons")
    }
}

distributions.main {
    contents { from("../LICENSE") }
}
