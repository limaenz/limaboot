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
            assertEquals(a == "off", state.canTurnOn("office"))
            assertEquals(b == "off", state.canTurnOn("living_room"))
            assertFalse(state.canTurnOn("unknown"))
            assertFalse(state.copy(hosts = listOf(source, windows)).canTurnOn("office"))
            assertFalse(state.copy(errors = listOf("unavailable")).canTurnOn("office"))
            assertFalse(state.copy(hosts = listOf(source, source)).canStart)
            assertFalse(state.copy(hosts = listOf(source, windows)).canStart)
            assertFalse(state.copy(errors = listOf("unavailable")).canStart)
        }
        assertFalse(Snapshot(listOf(hub.copy(plugs = mapOf("office" to plug, "other" to plug)))).canStart)
    }

    @Test fun onlyAnIdlePoweredOutletCanLosePowerAndTheOtherOneNeverMatters() {
        val direct = hub.copy(actions = setOf("power_on") + cuts)
        val watts = listOf(null, -1.0, Double.NaN, 0.0, 1.8, 5.0, 5.1, 64.4)
        for (a in listOf("off", "on", "unavailable")) for (b in listOf("off", "on", "unavailable")) for (load in watts) {
            val source = direct.copy(plugs = mapOf("office" to Plug(a, load, ""), "living_room" to Plug(b, 64.4, "")))
            val state = Snapshot(listOf(source))
            val allowed = a == "on" && load in listOf(0.0, 1.8, 5.0)
            assertEquals("$a $b $load", allowed, state.cutHold("office") == null)
            assertNotNull(state.cutHold("living_room"))
            assertEquals(allowed, state.startRoute("office") == StartRoute.RESTART)
            for (action in cuts) {
                assertEquals(allowed, state.verifiedTarget(source, action, "office") != null)
                assertNull(state.verifiedTarget(source, action, "living_room"))
            }
            for (veto in listOf(state.copy(errors = listOf("error")), state.copy(hosts = listOf(source, windows)),
                state.copy(hosts = listOf(source.copy(direct = false))),
                state.copy(hosts = listOf(source.guarded(true, true, true))))) assertNotNull(veto.cutHold("office"))
        }
        assertEquals(Hold.CLOUD, Snapshot().cutHold("office"))
        assertTrue(parseHost(Role.PLUGS, JSONObject().put("role", "plugs").put("instance", "p")
            .put("actions", org.json.JSONArray(listOf("restart", "turn_off"))).put("challenge", "f".repeat(32))
            .put("plugs", JSONObject(rooms.associateWith { mapOf("relay" to "on", "watts" to 0, "updated" to "") })))
            .actions.isEmpty())
    }

    @Test fun restartRequiresBothValidSystemConnections() {
        val valid = mapOf(Role.WINDOWS to Access("https://windows.example.ts.net", "a".repeat(32)),
            Role.FEDORA to Access("https://fedora.example.ts.net", "b".repeat(32)))
        assertTrue(valid.bothSystemsConfigured())
        for (role in valid.keys) {
            assertFalse((valid - role).bothSystemsConfigured())
            assertFalse((valid + (role to Access())).bothSystemsConfigured())
            assertFalse((valid + (role to valid.getValue(role).copy(key = "bad"))).bothSystemsConfigured())
        }
    }

    @Test fun cuttingPowerRequiresAllPrerequisites() {
        val direct = hub.copy(actions = setOf("power_on") + cuts)
        for (vpn in bits) for (both in bits) for (grace in bits) {
            val gated = direct.guarded(vpn, both, grace)
            val hold = when { !vpn -> Hold.VPN; !both -> Hold.SETUP; grace -> Hold.GRACE; else -> null }
            assertEquals(hold, gated.hold)
            for (action in cuts) assertEquals(hold == null, action in gated.actions)
            assertTrue("power_on" in gated.actions)
        }
    }

    @Test fun watcherCompletionCannotRaceCancellationOrLaunch() {
        for (focus in bits) for (fresh in bits) for (ready in bits) for (installing in bits) {
            assertEquals(Handoff.HOLD, bootDecision(true, focus, fresh, true, ready, installing))
            assertEquals(Handoff.CANCEL, bootDecision(false, focus, fresh, true, ready, installing))
            assertEquals(Handoff.CANCEL, bootDecision(true, focus, fresh, false, false, installing))
            assertEquals(Handoff.HOLD, bootDecision(true, focus, fresh, false, true, true))
        }
    }

    @Test fun bootGraceExpiresAndSurvivesClockReset() {
        assertFalse(booting(-1, 10))
        assertTrue(booting(10, 10))
        assertTrue(booting(10, 9 + BOOT_GRACE))
        assertFalse(booting(10, 10 + BOOT_GRACE))
        assertFalse(booting(500, 10))
    }

    @Test fun lostFocusWaitsButLostDisplayCancels() {
        for (display in bits) for (focus in bits) for (fresh in bits) {
            val expected = when {
                !display -> Handoff.CANCEL
                !focus -> Handoff.HOLD
                fresh -> Handoff.LAUNCH
                else -> Handoff.CHECK
            }
            assertEquals(expected, bootDecision(display, focus, fresh, false, true, false))
        }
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
            for (action in listOf("power_on", "restart", "turn_off", "switch", "shutdown", "unknown")) {
                for (room in listOf("", "other", "office", "living_room")) {
                    val request = Confirmation(host, action, "", "", room, 0, true)
                    val allowed = host.role == Role.FEDORA && room == "" && action == "switch" ||
                        host.role == Role.PLUGS && room in rooms && action in setOf("power_on", "restart")
                    assertEquals(allowed, request.validGamingAction())
                }
            }
        }
    }
}
