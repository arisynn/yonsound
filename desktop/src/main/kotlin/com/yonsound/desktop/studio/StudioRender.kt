package com.yonsound.desktop.studio

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the actual Compose tree with a local fixture, NOT a native Window or a device-audio test. */
internal fun renderStudioForQa(engine: StudioEngine, destination: File) {
    require(engine.qaMode) { "QA membutuhkan berkas audio lokal." }
    check(destination.isDirectory || destination.mkdirs()) { "Folder pratinjau tidak tersedia." }
    runBlocking {
        // Offscreen scenes are confined to this event loop, including async artwork effects.
        for ((w, h) in listOf(1440 to 900, 1024 to 680, 760 to 545, 390 to 260)) {
            val scene = ImageComposeScene(w, h, Density(1f), coroutineContext.minusKey(Job)) {
                val settings = engine.settings.collectAsState().value
                val typography = remember { studioTypography() }
                MaterialTheme(if (settings.appearance == "Gelap") darkMist else lightMist, typography = typography) {
                    StudioShell(engine, w == 390, {}, {})
                }
            }
            try {
                repeat(12) { frame ->
                    scene.render(frame * 80_000_000L).close()
                    delay(42)
                }
                val file = File(destination, "studio-${w}x$h.png")
                scene.render(960_000_000L).use { image ->
                    checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { data ->
                        file.writeBytes(data.bytes)
                    }
                }
                println("Compose offscreen · ${file.name}")
            } finally {
                scene.close()
            }
        }
    }
}
