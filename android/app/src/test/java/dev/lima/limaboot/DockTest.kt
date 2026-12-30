package dev.lima.limaboot

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DockTest {
    private val windows = Host(Role.WINDOWS, "pc", emptySet(), true, emptyMap())
    private val fedora = windows.copy(role = Role.FEDORA)

    @Test fun identicalControllersAndCompositeInterfaces() {
        for (count in 1..8) {
            val pads = (1..count).map { Pad(it, it) }
            assertEquals(count, padCount(pads + Pad(99, 1)))
            assertEquals(count, padCount(pads.map { it.copy(number = 0) }))
        }
        assertEquals(0, padCount(emptyList()))
    }

    @Test fun displayTransferDoesNotDependOnControllerTiming() {
        assertFalse(shouldMoveToTv(" ", true))
        assertFalse(shouldMoveToTv("pc", false))
        assertTrue(shouldMoveToTv("pc", true))
    }

    @Test fun startRoutesNeverInferPowerFromOfflineStatus() {
        val hub = Host(Role.PLUGS, "plug", setOf("power_on"), false,
            rooms.associateWith { Plug("off", null, "") }, direct = true)
        assertEquals(StartRoute.OUTLET, Snapshot(listOf(hub)).startRoute("office"))
        assertEquals(StartRoute.DESKTOP, Snapshot(listOf(windows)).startRoute("office"))
        assertEquals(StartRoute.SWITCH, Snapshot(listOf(fedora.copy(actions = setOf("switch")))).startRoute("office"))
        assertEquals(StartRoute.BLOCKED, Snapshot(listOf(fedora)).startRoute("office"))
        assertEquals(StartRoute.BLOCKED, Snapshot(listOf(windows, fedora)).startRoute("office"))
        assertEquals(StartRoute.BLOCKED, Snapshot(listOf(hub), listOf("error")).startRoute("office"))
        assertEquals(StartRoute.WAIT, Snapshot().startRoute("office"))
        assertEquals(StartRoute.WAIT, Snapshot(listOf(hub.copy(
            plugs = hub.plugs + ("office" to Plug("on", 0.0, ""))))).startRoute("office"))
    }

    @Test fun stopRequiresSameVerifiedWindowsInstance() {
        val target = windows.copy(actions = setOf("shutdown"), challenge = "a".repeat(32))
        val live = Snapshot(listOf(target))
        assertEquals(target, live.sessionShutdown("pc"))
        assertNull(live.sessionShutdown("previous"))
        assertNull(live.sessionShutdown(null))
        assertNull(Snapshot().sessionShutdown("pc"))
        assertNull(live.copy(errors = listOf("invalid")).sessionShutdown("pc"))
        assertNull(Snapshot(listOf(target, fedora)).sessionShutdown("pc"))
        for (other in listOf(target.copy(role = Role.FEDORA), target.copy(challenge = null),
            target.copy(actions = emptySet()), target.copy(direct = true))) {
            assertNull(Snapshot(listOf(other)).sessionShutdown("pc"))
        }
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
