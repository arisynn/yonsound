package com.yonsound.app

import com.yonsound.app.update.ReleaseAssetMeta
import com.yonsound.app.update.SemVer
import com.yonsound.app.update.UpdateRequirement
import com.yonsound.app.update.classifyUpdateRequirement
import com.yonsound.app.update.parseAvailableUpdateFromFields
import com.yonsound.app.update.parseSemVer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatePolicyTest {

    @Test
    fun parseSemVerHandlesPrefixesAndSuffixes() {
        assertEquals(SemVer(1, 0, 2), parseSemVer("1.0.2"))
        assertEquals(SemVer(1, 0, 2), parseSemVer("v1.0.2"))
        assertEquals(SemVer(1, 0, 2), parseSemVer("1.0.2-beta"))
        assertEquals(SemVer(1, 0, 2), parseSemVer("v1.0.2-beta.1"))
        assertEquals(SemVer(2, 3, 4), parseSemVer("V2.3.4+build42"))
        assertNull(parseSemVer(""))
        assertNull(parseSemVer("1.2"))
        assertNull(parseSemVer("abc"))
    }

    @Test
    fun classifyUpdateRequirementRespectsSemVerBoundaries() {
        // Patch update -> OPTIONAL
        assertEquals(
            UpdateRequirement.OPTIONAL,
            classifyUpdateRequirement(
                installedVersionName = "1.0.1",
                installedVersionCode = 31,
                latestTag = "v1.0.2",
                minimumVersionCode = 31
            )
        )

        // Minor diff 5 -> OPTIONAL
        assertEquals(
            UpdateRequirement.OPTIONAL,
            classifyUpdateRequirement(
                installedVersionName = "1.0.2",
                installedVersionCode = 32,
                latestTag = "v1.5.0",
                minimumVersionCode = 32
            )
        )

        // Minor diff 6 (6th minor update) -> FORCE
        assertEquals(
            UpdateRequirement.FORCE,
            classifyUpdateRequirement(
                installedVersionName = "1.0.2",
                installedVersionCode = 32,
                latestTag = "v1.6.3",
                minimumVersionCode = 32
            )
        )

        // Major version bump -> FORCE
        assertEquals(
            UpdateRequirement.FORCE,
            classifyUpdateRequirement(
                installedVersionName = "1.0.2",
                installedVersionCode = 32,
                latestTag = "v2.0.0",
                minimumVersionCode = 32
            )
        )

        // Explicit minimumVersionCode floor -> FORCE
        assertEquals(
            UpdateRequirement.FORCE,
            classifyUpdateRequirement(
                installedVersionName = "1.0.2",
                installedVersionCode = 32,
                latestTag = "v1.1.0",
                minimumVersionCode = 33
            )
        )

        // Same version at minimum floor -> NONE
        assertEquals(
            UpdateRequirement.NONE,
            classifyUpdateRequirement(
                installedVersionName = "1.1.0",
                installedVersionCode = 33,
                latestTag = "v1.1.0",
                minimumVersionCode = 33
            )
        )

        // Minor/patch update above floor (1.1.0 -> v1.1.1, min=33) -> OPTIONAL
        assertEquals(
            UpdateRequirement.OPTIONAL,
            classifyUpdateRequirement(
                installedVersionName = "1.1.0",
                installedVersionCode = 33,
                latestTag = "v1.1.1",
                minimumVersionCode = 33
            )
        )

        // Patch update above floor (1.1.1 -> v1.1.2, min=33) -> OPTIONAL
        assertEquals(
            UpdateRequirement.OPTIONAL,
            classifyUpdateRequirement(
                installedVersionName = "1.1.1",
                installedVersionCode = 34,
                latestTag = "v1.1.2",
                minimumVersionCode = 33
            )
        )

        // Beta suffix on installed version -> OPTIONAL on newer patch
        assertEquals(
            UpdateRequirement.OPTIONAL,
            classifyUpdateRequirement(
                installedVersionName = "1.0.2-beta",
                installedVersionCode = 32,
                latestTag = "v1.0.3",
                minimumVersionCode = 0
            )
        )
    }

    @Test
    fun parseAvailableUpdateAllowsOptionalWithoutMinVersionComment() {
        val assets = listOf(
            ReleaseAssetMeta(
                name = "Yonsound-v1.1.0.apk",
                state = "uploaded",
                size = 15_000_000L,
                digest = "sha256:" + "b".repeat(64)
            )
        )
        val body = "### Fitur Baru\n- Redesain Pengaturan"

        val optional = parseAvailableUpdateFromFields(
            tagName = "v1.1.0",
            body = body,
            draft = false,
            prerelease = false,
            assets = assets,
            installedVersionName = "1.0.2",
            installedVersionCode = 32
        )
        assertNotNull(optional)
        assertEquals(UpdateRequirement.OPTIONAL, optional?.requirement)
        assertEquals("v1.1.0", optional?.update?.tag)
        assertEquals(0, optional?.update?.minimumVersionCode)

        // Draft and prerelease must be ignored
        assertNull(
            parseAvailableUpdateFromFields(
                tagName = "v1.1.0",
                body = body,
                draft = true,
                prerelease = false,
                assets = assets,
                installedVersionName = "1.0.2",
                installedVersionCode = 32
            )
        )
        assertNull(
            parseAvailableUpdateFromFields(
                tagName = "v1.1.0",
                body = body,
                draft = false,
                prerelease = true,
                assets = assets,
                installedVersionName = "1.0.2",
                installedVersionCode = 32
            )
        )

        // Explicit minimumVersionCode promotes to FORCE
        val forced = parseAvailableUpdateFromFields(
            tagName = "v1.1.0",
            body = "<!-- yonsound-min-version-code: 33 -->\n$body",
            draft = false,
            prerelease = false,
            assets = assets,
            installedVersionName = "1.0.2",
            installedVersionCode = 32
        )
        assertEquals(UpdateRequirement.FORCE, forced?.requirement)
        assertEquals(33, forced?.update?.minimumVersionCode)
    }
}
