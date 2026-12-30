package dev.lima.limaboot

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BootLifecycleTest {
    private class Rig {
        val flow = ConsoleSession()
        val ticket = requireNotNull(flow.begin(7))
        val original = mapOf("office" to "office01", "living_room" to "lounge01")
        var mapping = original
        var vpn = true
        var systems = mapOf(Role.WINDOWS to Access("https://win.example.ts.net", "a".repeat(32)),
            Role.FEDORA to Access("https://fedora.example.ts.net", "b".repeat(32)))
        var current = true
        var grace = false
        var on = true
        var ignoreOff = false
        var loseAck = false
        val events = mutableListOf<String>()

        fun cancel() {
            flow.pause()
            current = false
        }

        fun snapshot() = Snapshot(listOf(Host(Role.PLUGS, "direct", setOf("power_on") + cuts, false,
            rooms.associateWith { Plug(if (it == "office" && on) "on" else "off", 1.0, "") }, direct = true)))

        fun cycle(duringRest: () -> Unit = {}) = runBlocking {
            val executor = RelayGuard(original, { current }, { mapping }, { vpn }, { systems }, { grace }, { Quiet(0, QUIET_MILLIS) })
            executor.restart("office", snapshot(), read = {
                events += if (on) "read-on" else "read-off"
                snapshot()
            }, markBoot = {
                events += "boot"
                grace = true
            }, switch = { ids, room, value ->
                assertSame(original, ids)
                assertEquals("office", room)
                events += if (value) "on" else "off"
                if (value || !ignoreOff) on = value
                if (value && loseAck) throw IOException("lost acknowledgment")
            }, pause = { if (it == OUTLET_REST) duringRest() })
        }
    }

    @Test fun eachPrerequisiteIsLiveAtBothWrites() {
        val revocations = mapOf<String, Rig.() -> Unit>(
            "vpn" to { vpn = false },
            "windows" to { systems = systems - Role.WINDOWS },
            "fedora" to { systems = systems - Role.FEDORA },
            "session" to { current = false },
            "mapping" to { mapping = original + ("office" to "replacement") },
            "grace" to { grace = true }
        )
        for ((reason, revoke) in revocations) {
            with(Rig()) {
                revoke()
                assertFalse(reason, cycle().completed)
                assertTrue(reason, events.isEmpty())
            }
            with(Rig()) {
                assertFalse(reason, cycle { revoke() }.completed)
                assertEquals(reason, listOf("off", "read-off"), events)
            }
        }
    }

    @Test fun graceStartsOnlyAfterVerifiedOffAndBeforeEvenAnUnacknowledgedOn() {
        val sequence = listOf("off", "read-off", "boot", "on")
        with(Rig()) {
            assertTrue(cycle().completed)
            assertEquals(sequence + "read-on", events)
        }
        with(Rig()) {
            loseAck = true
            assertThrows(IOException::class.java) { cycle() }
            assertEquals(sequence, events)
            assertTrue(grace)
        }
        with(Rig()) {
            ignoreOff = true
            assertFalse(cycle().completed)
            assertFalse(grace)
            assertFalse("on" in events)
        }
    }

    @Test fun cancellationDuringRestLeavesBothRelaysOffAndInvalidatesLaunch() {
        for (reason in listOf("cancel", "pause", "replace", "unplug", "stop")) with(Rig()) {
            val result = cycle {
                when (reason) {
                    "replace", "unplug" -> assertEquals(Handoff.CANCEL,
                        bootDecision(ticket.display == (if (reason == "replace") 8 else null), false, true, true, false, false))
                    "pause" -> assertFalse(flow.holdingBoot(7, waiting = false, ready = false, confirming = false))
                    "stop" -> assertTrue(flow.cancelOnStop)
                }
                cancel()
            }
            assertEquals(reason, "Office is off. Turn it on to start the PC.", result.status.unfinished("office"))
            assertEquals(reason, listOf("off", "read-off"), events)
            assertFalse(flow.consume(ticket, 7))
        }
    }

    @Test fun focusLossKeepsVisibleWaitButStopWithdrawsIt() {
        for (updating in listOf(false, true)) for (ready in listOf(false, true)) with(Rig()) {
            if (updating) flow.updating()
            fun hold(display: Int?, confirming: Boolean = false) =
                flow.holdingBoot(display, waiting = !ready && !updating, ready = ready, confirming = confirming)
            assertTrue(hold(7))
            assertFalse(hold(7, true))
            assertFalse(hold(null))
            assertFalse(hold(8))
            assertEquals(Handoff.HOLD, bootDecision(true, false, true, false, true, false))
            assertTrue(hold(7))
            assertEquals(Handoff.CHECK, bootDecision(true, true, false, false, true, false))
            assertSame(ticket, flow.attempt)
            assertTrue(flow.cancelOnStop)
            cancel()
            assertFalse(hold(7))
            assertFalse(flow.consume(ticket, 7))
        }
    }

    @Test fun activeSessionSurvivesPauseAndStop() {
        val flow = ConsoleSession()
        flow.sync(true, true)
        assertFalse(flow.holdingBoot(7, false, false, false))
        flow.pause()
        assertFalse(flow.cancelOnStop)
        assertEquals(Phase.ACTIVE, flow.phase)
    }
}
