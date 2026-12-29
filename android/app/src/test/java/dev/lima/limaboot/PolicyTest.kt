package dev.lima.limaboot

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PolicyTest {
    private val bits = listOf(false, true)
    private val windows = Host(Role.WINDOWS, "w", setOf("shutdown"), true, emptyMap(), "a".repeat(32))
    private val plug = Plug("off", null, "")
    private val hub = Host(Role.PLUGS, "direct", setOf("power_on"), false,
        rooms.associateWith { plug }, direct = true)

    @Test fun onlyActivePublicPhysicalSecondarySamsungDisplaysQualify() {
        var allowed = 0
        for (mask in 0..31) for (id in listOf(-1, 0, 1, 241)) {
            fun bit(n: Int) = mask and (1 shl n) != 0
            val match = supportsDock(bit(0), bit(1), id, bit(2), bit(3), bit(4))
            if (match) allowed++
            assertEquals("mask=$mask display=$id", mask == 15 && id > 0, match)
        }
        assertEquals(2, allowed)
    }

    @Test fun handoffRejectsUnsupportedDisconnectReplacementAndBackground() {
        val ids = listOf(null, -1, 0, 11, 12)
        for (old in ids) for (new in ids) for (supported in bits) for (active in bits) for (focus in bits) {
            val allowed = old in listOf(11, 12) && old == new && supported && active && focus
            assertEquals(allowed, canHandoff(old, new, supported, active, focus))
        }
    }

    @Test fun reconnectRequiresOriginalWindowsAndFreshStream() {
        for (instance in listOf(null, "", "other", "w")) for (stream in bits) for (errors in bits) {
            val result = Snapshot(listOf(windows.copy(streamPort = stream)),
                if (errors) listOf("error") else emptyList())
            assertEquals(instance == "w" && stream && !errors, result.canResumeDesktop(instance))
        }
        assertFalse(Snapshot(listOf(windows, windows.copy(role = Role.FEDORA))).canResumeDesktop("w"))
        assertFalse(Snapshot().canResumeDesktop("w"))
    }

    @Test fun verticalAndSquareWindowsStackControls() {
        assertFalse(useColumns(900f, 1600f))
        assertFalse(useColumns(1080f, 1080f))
        assertTrue(useColumns(1280f, 720f))
    }

    @Test fun relayTruthTableIncludesBrokenAndDuplicateData() {
        val states = listOf("off", "on", "", "unknown", "unavailable", "OFF")
        for (a in states) for (b in states) {
            val source = hub.copy(plugs = mapOf("office" to plug.copy(relay = a),
                "living_room" to plug.copy(relay = b)))
            val state = Snapshot(listOf(source))
            assertEquals(a == "off" && b == "off", state.canStart)
            assertEquals(a == "on" && b == "off", state.confirmedPowerOn("office"))
            assertEquals(b == "on" && a == "off", state.confirmedPowerOn("living_room"))
            assertFalse(state.confirmedPowerOn("unknown"))
            assertFalse(state.copy(hosts = listOf(source, source)).canStart)
            assertFalse(state.copy(hosts = listOf(source, windows)).canStart)
            assertFalse(state.copy(errors = listOf("unavailable")).canStart)
        }
        assertFalse(Snapshot(listOf(hub.copy(plugs = mapOf("office" to plug, "other" to plug)))).canStart)
    }

    @Test fun foreignActionsAndInvalidChallengesCannotBeSent() {
        val data = JSONObject().put("role", "windows").put("instance", "w")
            .put("actions", org.json.JSONArray(listOf("power_on", "shutdown", "disconnect")))
        for (token in listOf("0".repeat(31), "0".repeat(33), "g".repeat(32), "")) {
            assertTrue(parseHost(Role.WINDOWS, data.put("challenge", token)).actions.isEmpty())
        }
        val host = parseHost(Role.WINDOWS, data.put("challenge", "f".repeat(32)))
        assertEquals(setOf("shutdown"), host.actions)
        assertFalse(Station.command(host, "shutdown", "office").has("room"))
        assertTrue(runCatching { Station.command(host, "power_on", "office") }.isFailure)
        assertTrue(runCatching { parseHost(Role.WINDOWS, data.put("instance", "")) }.isFailure)
    }

    @Test fun onlyWindowsBoundTransitionsCanQueuePlay() {
        for (host in listOf(hub, windows, windows.copy(role = Role.FEDORA))) {
            for (action in listOf("power_on", "disconnect", "switch", "shutdown", "unknown")) {
                for (room in listOf("", "other", "office", "living_room")) {
                    val request = Confirmation(host, action, "", "", room, 0, true)
                    val allowed = host.role == Role.FEDORA && room == "" && action == "switch" ||
                        host.role == Role.PLUGS && room in rooms && action == "power_on"
                    assertEquals(allowed, request.validGamingAction())
                }
            }
        }
    }
}
