package dev.lima.limaboot

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** A simulated outlet only. No network and no real relay. */
class RestartTest {
    @Test fun recoveryRequiresVerifiedOffState() {
        val outlet = Outlet("office")
        val recovery = "Office is off. Turn it on to start the PC."
        assertNotEquals(recovery, outlet.status().unfinished("office"))
        outlet.on = false
        assertEquals(recovery, outlet.status().unfinished("office"))
        outlet.pc = true
        assertNotEquals(recovery, outlet.status().unfinished("office"))
        assertNotEquals(recovery, Snapshot().unfinished("office"))
    }

    private class Outlet(val room: String) {
        val log = mutableListOf<String>()
        var on = true
        var ignoreOff = false
        var ignoreOn = false
        var staleReads = 0
        var pc = false

        fun status(): Snapshot {
            log += "read"
            val shown = if (staleReads-- > 0) !on else on
            val hub = Host(Role.PLUGS, "direct", setOf("power_on") + cuts, false,
                rooms.associateWith { Plug(if (it == room && shown) "on" else "off", 0.0, "") }, direct = true)
            val host = Host(Role.WINDOWS, "w", emptySet(), true, emptyMap())
            return Snapshot(listOfNotNull(hub, host.takeIf { pc }))
        }

        fun switch(value: Boolean) {
            log += if (value) "on" else "off"
            if (if (value) !ignoreOn else !ignoreOff) on = value
        }

        val writes get() = log.filter { it != "read" }
        fun run(verified: Snapshot = status(), authorized: () -> Boolean = { true }) = runBlocking {
            restartOutlet(room, verified, authorized, { status() }, { switch(it) }, { paused += it })
        }
        val paused = mutableListOf<Long>()
    }

    @Test fun nextDayStartReturnsPowerToTheSameRoom() {
        for (room in rooms) with(Outlet(room)) {
            assertEquals(StartRoute.RESTART, status().startRoute(room))
            val result = run()
            assertTrue(result.completed)
            assertTrue(result.status.hub!!.plugs.getValue(room).relay == "on")
            assertEquals(listOf("off", "on"), writes)
            assertEquals(OUTLET_REST, paused.first())
        }
    }

    @Test fun staleReadIsRepeatedWithoutRepeatingAWrite() {
        with(Outlet("office")) {
            val before = status()
            staleReads = 2
            assertTrue(run(before).completed)
            assertEquals(listOf("off", "on"), writes)
        }
    }

    @Test fun unconfirmedOffNeverSendsOn() {
        with(Outlet("office")) {
            ignoreOff = true
            assertFalse(run().completed)
            assertEquals(listOf("off"), writes)
        }
        with(Outlet("office")) {
            val before = status()
            pc = true
            assertFalse(run(before).completed)
            assertEquals(listOf("off"), writes)
        }
    }

    @Test fun failedReturnFallsBackToExplicitPowerOn() {
        with(Outlet("living_room")) {
            ignoreOn = true
            val result = run()
            assertFalse(result.completed)
            assertEquals(listOf("off", "on"), writes)
            assertEquals(StartRoute.OUTLET, result.status.startRoute(room))
        }
    }

    @Test fun stalePreflightAndMissingAuthorizationSendNothing() {
        with(Outlet("office")) {
            val valid = status()
            assertFalse(run(valid) { false }.completed)
            assertFalse(run(Outlet("living_room").status()).completed)
            assertFalse(run(valid.copy(errors = listOf("invalid"))).completed)
            pc = true
            assertFalse(run().completed)
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun interruptedCycleRequiresANewExplicitStart() {
        for (room in rooms) with(Outlet(room)) {
            assertFalse(run { writes.isEmpty() }.completed)
            assertEquals(listOf("off"), writes)
            assertEquals(StartRoute.OUTLET, status().startRoute(room))
        }
    }

    @Test fun noPowerReturnOnIndirectOrDifferentHub() = runBlocking {
        for (other in listOf(false, true)) {
            val outlet = Outlet("office")
            val result = restartOutlet("office", outlet.status(), { true }, {
                val hub = outlet.status().hub!!
                Snapshot(listOf(if (other) hub.copy(instance = "different") else hub.copy(direct = false)))
            }, outlet::switch, {})
            assertFalse(result.completed)
            assertEquals(listOf("off"), outlet.writes)
        }
    }

    @Test fun transientVetoCannotBeErasedByLaterRead() = runBlocking {
        for (problem in listOf("pc", "error", "room", "unavailable")) {
            val outlet = Outlet("office")
            var reads = 0
            val result = restartOutlet("office", outlet.status(), { true }, {
                val status = outlet.status()
                if (reads++ > 0) status else when (problem) {
                    "pc" -> status.copy(hosts = status.hosts + Host(Role.FEDORA, "f", emptySet(), false, emptyMap()))
                    "error" -> status.copy(errors = listOf("offline"))
                    "room" -> Outlet("living_room").status()
                    else -> Snapshot()
                }
            }, outlet::switch, {})
            assertFalse(result.completed)
            assertEquals(1, reads)
            assertEquals(listOf("off"), outlet.writes)
        }
    }

    @Test fun lostAcknowledgementStopsAtOnce() {
        var writes = 0
        val outcome = runCatching {
            runBlocking {
                restartOutlet("office", Outlet("office").status(), { true }, { error("No read expected") }, { writes++; throw java.io.IOException() }, {})
            }
        }
        assertTrue(outcome.exceptionOrNull() is java.io.IOException)
        assertEquals(1, writes)
        assertTrue(runCatching { runBlocking { restartOutlet("other", Snapshot(), { true }, { Snapshot() }, { writes++ }, {}) } }.isFailure)
        assertEquals(1, writes)
    }
}
