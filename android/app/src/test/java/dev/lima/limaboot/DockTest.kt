package dev.lima.limaboot

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DockTest {
    private val windows = Host(Role.WINDOWS, "pc", emptySet(), true, emptyMap())
    private val fedora = windows.copy(role = Role.FEDORA)

    @Test fun externalLandscapeNeedsAControllerAndAPairing() {
        assertTrue(docked(true, true, 1, "pc"))
        assertTrue(docked(true, true, 2, "pc"))
        assertFalse(docked(false, true, 1, "pc"))
        assertFalse(docked(true, false, 1, "pc"))
        assertFalse(docked(true, true, 0, "pc"))
        assertFalse(docked(true, true, 1, " "))
    }

    @Test fun identicalControllersAndCompositeInterfaces() {
        for (count in 1..8) {
            val pads = (1..count).map { Pad(it, it) }
            assertEquals(count, padCount(pads + Pad(99, 1)))
            assertEquals(count, padCount(pads.map { it.copy(number = 0) }))
            assertTrue(docked(true, true, count, "pc"))
        }
        assertEquals(0, padCount(emptyList()))
    }

    @Test fun automaticDisplayTransferNeedsAConfiguredIdleHostAndAPad() {
        assertFalse(shouldMoveToTv(0, "pc", true))
        assertFalse(shouldMoveToTv(1, " ", true))
        assertFalse(shouldMoveToTv(2, "pc", false))
        for (count in 1..8) assertTrue(shouldMoveToTv(count, "pc", true))
    }

    @Test fun tvHomeOffersManualPlayOnlyWhenWindowsIsAvailable() {
        val pc = Snapshot(listOf(windows))
        assertTrue(pc.canPlayOnTv(false, false))
        assertFalse(pc.canPlayOnTv(true, false))
        assertFalse(pc.canPlayOnTv(false, true))
        assertFalse(Snapshot(listOf(fedora)).canPlayOnTv(false, false))
        assertFalse(Snapshot(listOf(fedora, windows)).canPlayOnTv(false, false))
        assertFalse(Snapshot().canPlayOnTv(false, false))
    }

    @Test fun onlyOneVerifiedWindowsStreamCanLaunch() {
        assertTrue(Snapshot(listOf(windows)).readyForDesktop())
        assertFalse(Snapshot(listOf(windows.copy(streamPort = false))).readyForDesktop())
        assertFalse(Snapshot(listOf(fedora)).readyForDesktop())
        assertFalse(Snapshot(listOf(fedora, windows)).readyForDesktop())
        assertFalse(Snapshot(listOf(windows), listOf("invalid response")).readyForDesktop())
        assertFalse(Snapshot().readyForDesktop())
    }

    @Test fun compareStableVersionsNumerically() {
        assertTrue(newerVersion("8.1.9", "8.1.10"))
        assertFalse(newerVersion("8.1.10", "8.1.9"))
        assertFalse(newerVersion("8.1.7", "8.1.7"))
        assertFalse(newerVersion("8.1.7", "9.0.0-rc1"))
        assertFalse(newerVersion("8.1.7", "8.1.8/other"))
    }

    @Test fun requirePublishedAndroidArtifact() {
        val release = JSONObject("""{"draft":false,"prerelease":false,"tag_name":"v8.1.7","assets":[{"name":"nightjar-8.1.7.apk"}]}""")
        assertEquals("8.1.7", androidRelease(release))
        assertNull(androidRelease(release.put("draft", true)))
        assertNull(androidRelease(release.put("draft", false).put("prerelease", true)))
        assertNull(androidRelease(release.put("prerelease", false).put("tag_name","v8.1.8")))
    }
}
