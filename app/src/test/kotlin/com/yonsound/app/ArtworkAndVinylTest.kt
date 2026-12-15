package com.yonsound.app

import com.yonsound.app.audio.AudioOutputKind
import com.yonsound.app.audio.resolveDisplayNameForOutput
import com.yonsound.app.ui.player.vinylTonearmAngle
import com.yonsound.app.ui.theme.computeSmartCenterSquareCrop
import com.yonsound.app.update.cleanupObsoleteUpdateFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class ArtworkAndVinylTest {

    @Test
    fun trimsYouTube43BlackLetterboxBarsAndCentersSquare() {
        // Simulates 480x360 YouTube hqdefault.jpg with 45px black letterbox top & bottom
        val w = 480
        val h = 360
        val bounds = computeSmartCenterSquareCrop(w, h) { _, y ->
            if (y < 45 || y >= h - 45) 0xFF050505.toInt() else 0xFF7FA6C2.toInt()
        }
        // Clean region is 480x270 -> exact centered 270x270 square
        assertEquals(270, bounds.width)
        assertEquals(270, bounds.height)
        assertEquals(45, bounds.top)
        assertEquals(315, bounds.bottom)
        assertEquals(105, bounds.left)
        assertEquals(375, bounds.right)
    }

    @Test
    fun preservesCleanSquareArtworkWithoutOverCropping() {
        val size = 512
        val bounds = computeSmartCenterSquareCrop(size, size) { x, y ->
            // Legitimate dark top gradient on a square album cover (only top is dark, not bottom)
            if (y < 40) 0xFF0A0A0A.toInt() else (0xFF335577.toInt() or (x and 0xFF))
        }
        assertEquals(0, bounds.left)
        assertEquals(0, bounds.top)
        assertEquals(size, bounds.width)
        assertEquals(size, bounds.height)
    }

    @Test
    fun centersWide169ImageWithoutBlackBars() {
        val bounds = computeSmartCenterSquareCrop(640, 360) { _, _ -> 0xFF88AABB.toInt() }
        assertEquals(360, bounds.width)
        assertEquals(360, bounds.height)
        assertEquals(140, bounds.left)
        assertEquals(0, bounds.top)
    }

    @Test
    fun vinylTonearmAngleProgressesInwardMonotonically() {
        val start = vinylTonearmAngle(0f)
        val mid = vinylTonearmAngle(0.5f)
        val end = vinylTonearmAngle(1f)
        assertTrue("Expected tonearm start ($start) < mid ($mid)", start < mid)
        assertTrue("Expected tonearm mid ($mid) < end ($end)", mid < end)
        assertTrue("Expected valid finite angles", start.isFinite() && end.isFinite())
    }

    @Test
    fun resolvesAudioOutputDisplayNamesCleanly() {
        assertEquals("Galaxy Buds2", resolveDisplayNameForOutput(AudioOutputKind.BLUETOOTH, "Galaxy Buds2"))
        assertEquals("Headset Bluetooth", resolveDisplayNameForOutput(AudioOutputKind.BLUETOOTH, ""))
        assertEquals("Headset Kabel", resolveDisplayNameForOutput(AudioOutputKind.WIRED_HEADSET, "Android"))
        assertEquals("Headset USB", resolveDisplayNameForOutput(AudioOutputKind.USB_AUDIO, null))
        assertEquals("Speaker Perangkat", resolveDisplayNameForOutput(AudioOutputKind.SPEAKER, "Speaker"))
    }

    @Test
    fun cleansUpInstalledAndPartialUpdateApksWhileKeepingNewerVersions() {
        val dir = createTempDirectory(prefix = "yonsound_upd_test_").toFile()
        try {
            val oldApk = File(dir, "Yonsound-v0.4.2.apk").apply { writeText("old") }
            val currentApk = File(dir, "Yonsound-v0.4.4.apk").apply { writeText("cur") }
            val newerApk = File(dir, "Yonsound-v0.4.5.apk").apply { writeText("new") }
            val partial = File(dir, "Yonsound-v0.4.4.apk.part").apply { writeText("part") }

            val removed = cleanupObsoleteUpdateFiles(dir, installedVersionCode = 22) { file ->
                when (file.name) {
                    "Yonsound-v0.4.2.apk" -> 20L
                    "Yonsound-v0.4.4.apk" -> 22L
                    "Yonsound-v0.4.5.apk" -> 23L
                    else -> null
                }
            }
            assertEquals(3, removed)
            assertFalse(oldApk.exists())
            assertFalse(currentApk.exists())
            assertFalse(partial.exists())
            assertTrue(newerApk.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
