package com.yonsound.engine.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaArtworkSyncTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun artworkSourceHashIsDeterministicAndLowercaseSha256() {
        val hashA1 = artworkSourceHash("https://lh3.googleusercontent.com/cover-a=w544-h544")
        val hashA2 = artworkSourceHash("https://lh3.googleusercontent.com/cover-a=w544-h544")
        val hashB = artworkSourceHash("https://lh3.googleusercontent.com/cover-b=w544-h544")

        assertEquals(64, hashA1.length)
        assertEquals(hashA1, hashA2)
        assertNotEquals(hashA1, hashB)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(hashA1))
    }

    @Test
    fun isValidArtworkFileNameAcceptsOnlyLowercase64HexJpg() {
        val validHash = artworkSourceHash("track-1")
        assertTrue(isValidArtworkFileName("$validHash.jpg"))

        assertFalse(isValidArtworkFileName(null))
        assertFalse(isValidArtworkFileName(""))
        assertFalse(isValidArtworkFileName("   "))
        assertFalse(isValidArtworkFileName("../$validHash.jpg"))
        assertFalse(isValidArtworkFileName("a/$validHash.jpg"))
        assertFalse(isValidArtworkFileName("$validHash.jpg/extra"))
        assertFalse(isValidArtworkFileName("$validHash.png"))
        assertFalse(isValidArtworkFileName("$validHash.JPG"))
        assertFalse(isValidArtworkFileName("${validHash.uppercase()}.jpg"))
        assertFalse(isValidArtworkFileName("${validHash.dropLast(1)}.jpg"))
        assertFalse(isValidArtworkFileName("${validHash}a.jpg"))
        assertFalse(isValidArtworkFileName("$validHash.jpg\n"))
    }

    @Test
    fun providerUriRoundTripsAndRejectsInvalidInputs() {
        val pkg = "com.yonsound.app"
        val hash = artworkSourceHash("https://img.example.test/cover.jpg")

        val rev0 = buildArtworkProviderUriString(pkg, hash, revision = 0)
        assertEquals("content://com.yonsound.app.media_artwork/$hash.jpg", rev0)
        assertEquals(hash, extractArtworkHashFromProviderUriString(rev0, pkg))

        val rev1 = buildArtworkProviderUriString(pkg, hash, revision = 1)
        assertEquals("content://com.yonsound.app.media_artwork/$hash.jpg?v=1", rev1)
        assertEquals(hash, extractArtworkHashFromProviderUriString(rev1, pkg))

        val revNeg = buildArtworkProviderUriString(pkg, hash, revision = -3)
        assertEquals("content://com.yonsound.app.media_artwork/$hash.jpg", revNeg)
        assertEquals(hash, extractArtworkHashFromProviderUriString(revNeg, pkg))

        assertEquals(hash, extractArtworkHashFromProviderUriString("$rev1#frag", pkg))
        assertEquals(hash, extractArtworkHashFromProviderUriString("$rev0#frag?v=2", pkg))

        assertNull(extractArtworkHashFromProviderUriString(null, pkg))
        assertNull(extractArtworkHashFromProviderUriString("", pkg))
        assertNull(extractArtworkHashFromProviderUriString(rev0, "com.other.app"))
        assertNull(extractArtworkHashFromProviderUriString("https://com.yonsound.app.media_artwork/$hash.jpg", pkg))
        assertNull(extractArtworkHashFromProviderUriString("file://com.yonsound.app.media_artwork/$hash.jpg", pkg))
        assertNull(extractArtworkHashFromProviderUriString("content://com.yonsound.app.media_artwork/../$hash.jpg", pkg))
        assertNull(extractArtworkHashFromProviderUriString("content://com.yonsound.app.media_artwork/sub/$hash.jpg", pkg))
        assertNull(extractArtworkHashFromProviderUriString("content://com.yonsound.app.media_artwork/$hash.png", pkg))
    }

    @Test
    fun pruneOldestArtworkFilesKeepsNewest48IgnoresOthersAndCleansStaleTmp() {
        val dir = folder.newFolder("media_artwork")
        val nowMs = System.currentTimeMillis()
        val baseTime = nowMs - 120_000L

        val jpgFiles = (1..52).map { index ->
            val name = "${artworkSourceHash("cover-$index")}.jpg"
            File(dir, name).apply {
                writeBytes(byteArrayOf(index.toByte()))
                setLastModified(baseTime + index * 1_000L)
            }
        }
        val unrelatedFile = File(dir, "notes.txt").apply {
            writeText("keep me")
            setLastModified(baseTime - 300_000L)
        }
        val staleTmpFile = File(dir, "${artworkSourceHash("stale")}.tmp").apply {
            writeBytes(byteArrayOf(1))
            setLastModified(nowMs - 90_000L)
        }
        val freshTmpFile = File(dir, "${artworkSourceHash("fresh")}.tmp").apply {
            writeBytes(byteArrayOf(2))
            setLastModified(nowMs)
        }

        pruneOldestArtworkFiles(dir, 48)

        jpgFiles.take(4).forEach { assertFalse("Expected oldest deleted: ${it.name}", it.exists()) }
        jpgFiles.drop(4).forEach { assertTrue("Expected newest retained: ${it.name}", it.exists()) }
        assertTrue("Non-.jpg file must be ignored", unrelatedFile.exists())
        assertFalse("Stale .tmp file must be deleted", staleTmpFile.exists())
        assertTrue("Fresh .tmp file must be retained", freshTmpFile.exists())

        // Verify deterministic tie-break by filename when lastModified() matches.
        val tieDir = folder.newFolder("media_artwork_tie")
        val tieTime = nowMs - 10_000L
        val a = File(tieDir, "0".repeat(64) + ".jpg").apply { writeBytes(byteArrayOf(1)); setLastModified(tieTime) }
        val b = File(tieDir, "1".repeat(64) + ".jpg").apply { writeBytes(byteArrayOf(2)); setLastModified(tieTime) }
        val c = File(tieDir, "2".repeat(64) + ".jpg").apply { writeBytes(byteArrayOf(3)); setLastModified(tieTime) }
        pruneOldestArtworkFiles(tieDir, 2)
        assertFalse(a.exists())
        assertTrue(b.exists())
        assertTrue(c.exists())
    }

    @Test
    fun customLayoutSignatureDetectsOnlyMeaningfulStateChanges() {
        val base = CustomLayoutSignature(isLiked = false, shuffleEnabled = false, repeatMode = 0)
        assertEquals(base, CustomLayoutSignature(isLiked = false, shuffleEnabled = false, repeatMode = 0))
        assertNotEquals(base, base.copy(isLiked = true))
        assertNotEquals(base, base.copy(shuffleEnabled = true))
        assertNotEquals(base, base.copy(repeatMode = 2))
    }

    @Test
    fun enrichingListenerForwardsAllPlayerListenerMethodsAndEnrichesMetadata() {
        val expectedMethods = Player.Listener::class.java.declaredMethods
            .filter { !it.isSynthetic }
            .map { "${it.name}(${it.parameterTypes.joinToString(",") { p -> p.name }})" }
            .toSet()
        val declaredMethods = YonsoundSessionPlayer.EnrichingListener::class.java.declaredMethods
            .filter { !it.isSynthetic }
            .map { "${it.name}(${it.parameterTypes.joinToString(",") { p -> p.name }})" }
            .toSet()
        assertTrue(
            "Missing Player.Listener overrides: ${expectedMethods - declaredMethods}",
            declaredMethods.containsAll(expectedMethods)
        )

        val calls = mutableListOf<String>()
        var enrichedCount = 0
        val delegate = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                calls += "state:$playbackState"
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                calls += "playing:$isPlaying"
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                calls += "pwr:$playWhenReady:$reason"
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                calls += "shuffle:$shuffleModeEnabled"
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                calls += "repeat:$repeatMode"
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                calls += "transition:${mediaItem?.mediaId}:$reason"
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                calls += "meta:${mediaMetadata.title}"
            }
        }
        val wrapper = YonsoundSessionPlayer.EnrichingListener(delegate) { raw ->
            enrichedCount++
            raw.buildUpon().setTitle("enriched:${raw.title}").build()
        }

        wrapper.onPlaybackStateChanged(Player.STATE_READY)
        wrapper.onIsPlayingChanged(true)
        wrapper.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        wrapper.onShuffleModeEnabledChanged(true)
        wrapper.onRepeatModeChanged(Player.REPEAT_MODE_ALL)
        wrapper.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        wrapper.onMediaMetadataChanged(MediaMetadata.Builder().setTitle("Song").build())

        assertEquals(1, enrichedCount)
        assertEquals(
            listOf(
                "state:${Player.STATE_READY}",
                "playing:true",
                "pwr:true:${Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST}",
                "shuffle:true",
                "repeat:${Player.REPEAT_MODE_ALL}",
                "transition:null:${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}",
                "meta:enriched:Song"
            ),
            calls
        )
    }

    @Test
    fun pruneOldestArtworkFilesProtectsActiveHash() {
        val dir = folder.newFolder("media_artwork_protected")
        val nowMs = System.currentTimeMillis()
        val protectedHash = artworkSourceHash("active-track")
        val oldestProtected = File(dir, "$protectedHash.jpg").apply {
            writeBytes(byteArrayOf(42))
            setLastModified(nowMs - 500_000L)
        }
        val newerFiles = (1..3).map { index ->
            File(dir, "${artworkSourceHash("newer-$index")}.jpg").apply {
                writeBytes(byteArrayOf(index.toByte()))
                setLastModified(nowMs - (100_000L - index * 1_000L))
            }
        }

        pruneOldestArtworkFiles(dir, maxFiles = 2, protectedHashes = setOf(protectedHash))

        assertTrue("Active protected artwork must never be evicted", oldestProtected.exists())
        assertFalse("Oldest unprotected artwork should be evicted instead", newerFiles[0].exists())
        assertFalse("Second-oldest unprotected artwork should be evicted to meet maxFiles=2", newerFiles[1].exists())
        assertTrue("Newest artwork must remain retained", newerFiles[2].exists())
    }

    @Test
    fun resolveEffectiveArtworkUriPrefersQueueItemOverMissingRawUri() {
        assertEquals(
            "https://img.example.test/raw.jpg",
            resolveEffectiveArtworkUriString(
                rawArtworkUri = "https://img.example.test/raw.jpg",
                currentItemArtworkUri = "https://img.example.test/queue.jpg"
            )
        )
        assertEquals(
            "https://img.example.test/queue.jpg",
            resolveEffectiveArtworkUriString(
                rawArtworkUri = null,
                currentItemArtworkUri = "https://img.example.test/queue.jpg"
            )
        )
        assertEquals(
            "https://img.example.test/queue.jpg",
            resolveEffectiveArtworkUriString(
                rawArtworkUri = "  ",
                currentItemArtworkUri = "https://img.example.test/queue.jpg"
            )
        )
        assertNull(resolveEffectiveArtworkUriString(null, null))
    }

    @Test
    fun notificationUpdateGateDropsStaleTokens() {
        val gate = NotificationUpdateGate()
        val trackAToken = gate.nextGeneration()
        assertTrue(gate.isCurrent(trackAToken))

        val trackBToken = gate.nextGeneration()
        assertFalse("Track A callback must be rejected after Track B starts", gate.isCurrent(trackAToken))
        assertTrue(gate.isCurrent(trackBToken))

        gate.invalidate()
        assertFalse("Invalidated Track B callback must be rejected", gate.isCurrent(trackBToken))
    }
}
