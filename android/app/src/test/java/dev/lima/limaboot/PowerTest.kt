package dev.lima.limaboot

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Simulated outlets, PC and clock. No network and no real relay. */
class PowerTest {
    private class Lab(var office: String = "on", var living: String = "on") {
        var watts = mutableMapOf("office" to 0.0 as Double?, "living_room" to 0.0)
        var pc: Role? = null
        var errors = emptyList<String>()
        var cloud = true
        var vpn = true
        var current = true
        var grace = false
        var clock = 0L
        var quiet = emptyMap<String, Quiet>()
        val writes = mutableListOf<Pair<String, Boolean>>()
        var ignoreOff = false
        var ignoreOn = false
        var fail = false
        var tick: () -> Unit = {}
        private val ids = mapOf("office" to "outlet1", "living_room" to "outlet2")
        private val systems = mapOf(Role.WINDOWS to Access("https://win.example.ts.net", "a".repeat(32)),
            Role.FEDORA to Access("https://fedora.example.ts.net", "b".repeat(32)))
        private val guard = RelayGuard(ids, { current }, { ids }, { vpn }, { systems }, { grace }) { quiet[it] }

        fun read(): Snapshot {
            val relays = mapOf("office" to office, "living_room" to living)
            val hub = Host(Role.PLUGS, "direct", setOf("power_on") + cuts, false,
                rooms.associateWith { Plug(relays.getValue(it), watts[it], "", cloud = true) }, direct = true).guarded(vpn, true, grace)
            val host = pc?.let { Host(it, "pc", emptySet(), true, emptyMap()) }
            return Snapshot(listOfNotNull(host, hub.takeIf { cloud }), errors + listOfNotNull(OUTLETS_DOWN.takeIf { !cloud }))
                .also { quiet = it.quiet(quiet, clock) }
        }

        private fun write(room: String, on: Boolean) {
            writes += room to on
            if (fail) throw IOException("lost")
            if (if (on) ignoreOn else ignoreOff) return
            if (room == "office") office = if (on) "on" else "off" else living = if (on) "on" else "off"
        }

        private fun pause(time: Long) { clock += time; tick() }
        fun verify(room: String) = runBlocking { guard.verify(room, read(), { read() }, { pause(it) }) }
        fun turnOff(room: String) = runBlocking {
            guard.turnOff(room, read(), { read() }, { _, target, on -> write(target, on) }) { pause(it) }
        }
        fun restart(room: String) = runBlocking {
            guard.restart(room, read(), { read() }, { grace = true }, { _, target, on -> write(target, on) }) { pause(it) }
        }
    }

    /** Reported on December 30, 2026: a normal OS shutdown left both outlets on at 0.0 W. */
    @Test fun bothOutletsOnAfterShutdownIsNotADeadEnd() {
        val state = Lab().read()
        assertEquals(StartRoute.CHOOSE, state.startRoute(null))
        for (room in rooms) assertEquals(StartRoute.RESTART, state.startRoute(room))
        assertEquals("living_room", state.suggestedRoom("living_room"))
        assertNull(state.suggestedRoom(null))
    }

    @Test fun eachRoomStartsWithoutTouchingTheOtherOutlet() {
        for (room in rooms) for (other in listOf("on", "off", "unavailable")) {
            val lab = if (room == "office") Lab(living = other) else Lab(office = other)
            assertTrue("$room $other", lab.verify(room).completed)
            assertTrue("$room $other", lab.restart(room).completed)
            assertEquals(listOf(room to false, room to true), lab.writes)
            assertEquals(other, if (room == "office") lab.living else lab.office)
        }
    }

    @Test fun turningOffWritesOnceAndStaysOff() {
        for (room in rooms) with(Lab()) {
            assertTrue(verify(room).completed)
            val result = turnOff(room)
            assertTrue(result.completed)
            assertEquals(listOf(room to false), writes)
            assertTrue(result.status.canTurnOn(room))
            assertFalse(grace)
        }
    }

    @Test fun oneZeroReadingNeverCutsPower() {
        with(Lab()) {
            assertFalse(turnOff("office").completed)
            assertFalse(restart("office").completed)
            assertTrue(writes.isEmpty())
            verify("office")
            assertTrue(clock >= QUIET_MILLIS)
        }
    }

    @Test fun silenceMustBeContinuous() {
        var window = Quiet(0, 0)
        for (at in listOf(15_000L, 29_999L)) { window = window.next(at); assertFalse(window.settled) }
        assertTrue(window.next(30_000).settled)
        assertFalse(window.next(29_999 + QUIET_GAP + 1).settled)
        assertFalse(window.next(10_000).settled)
        assertEquals(QUIET_MILLIS, Quiet(5, 5).left)
        with(Lab()) {
            read(); clock = 40_000; read()
            assertTrue(quiet.getValue("office").settled)
            pc = Role.FEDORA; read()
            assertTrue(quiet.isEmpty())
        }
    }

    @Test fun anySignOfLifeDuringTheCheckVetoesTheCut() {
        val signs = mapOf<String, Lab.() -> Unit>(
            "windows" to { pc = Role.WINDOWS }, "fedora" to { pc = Role.FEDORA },
            "load" to { watts["office"] = 60.0 }, "unread" to { watts["office"] = null },
            "error" to { errors = listOf("Windows 11 · $NO_SERVICE") }, "vpn" to { vpn = false },
            "cancel" to { current = false }, "grace" to { grace = true }, "offline" to { office = "unavailable" })
        for ((name, sign) in signs) with(Lab()) {
            tick = { if (clock >= 12_000) sign() }
            val result = verify("office")
            assertFalse(name, result.completed)
            assertTrue(name, result.status.stopped("office", !current).endsWith(POWER_KEPT))
            assertFalse(name, turnOff("office").completed)
            assertTrue(name, writes.isEmpty())
        }
    }

    @Test fun aCloudBlipRestartsTheCountButDoesNotFailIt() {
        with(Lab()) {
            tick = { cloud = clock !in 9_000..21_000 }
            assertTrue(verify("office").completed)
            assertTrue(clock >= 21_000 + QUIET_MILLIS)
        }
        with(Lab()) {
            cloud = false
            assertFalse(verify("office").completed)
            assertTrue("bounded", clock <= 61_000)
        }
    }

    @Test fun failuresNeverRepeatAWriteAndStayRecoverable() {
        with(Lab()) {
            verify("office"); ignoreOff = true
            assertFalse(restart("office").completed)
            assertEquals(listOf("office" to false), writes)
        }
        with(Lab()) {
            verify("office"); ignoreOn = true
            val result = restart("office")
            assertFalse(result.completed)
            assertEquals(listOf("office" to false, "office" to true), writes)
            assertEquals(StartRoute.OUTLET, result.status.startRoute("office"))
            assertEquals("Office is off. Turn it on to start the PC.", result.status.unfinished("office"))
        }
        with(Lab()) {
            verify("office"); fail = true
            assertThrows(IOException::class.java) { restart("office") }
            assertEquals(1, writes.size)
        }
    }

    @Test fun leavingDuringTheRestKeepsOnlyThatOutletOff() {
        with(Lab()) {
            verify("living_room")
            tick = { if ("living_room" to false in writes) current = false }
            assertFalse(restart("living_room").completed)
            assertEquals(listOf("living_room" to false), writes)
            assertEquals("on", office)
            assertTrue(read().canTurnOn("living_room"))
        }
    }

    @Test fun aChangeOnTheOtherOutletStopsTheSequence() {
        with(Lab()) {
            verify("office")
            tick = { if (writes.isNotEmpty()) living = "off" }
            assertFalse(restart("office").completed)
            assertEquals(1, writes.size)
        }
    }

    @Test fun everyPoweredOutletMustStayIdleBeforeThePcLooksOff() {
        with(Lab()) {
            read(); clock = 31_000
            assertTrue(read().looksOff(quiet))
            watts["living_room"] = 70.0
            assertFalse(read().looksOff(quiet))
            assertEquals("living_room", read().suggestedRoom("office"))
            assertEquals(StartRoute.WAIT, read().startRoute("living_room"))
        }
        with(Lab("off", "off")) { read(); clock = 31_000; assertFalse(read().looksOff(quiet)) }
        assertFalse(Snapshot().looksOff(emptyMap()))
    }

    @Test fun outletFailuresWaitWhileServiceFailuresBlock() {
        with(Lab()) {
            cloud = false
            assertEquals(StartRoute.WAIT, read().startRoute(null))
            errors = listOf("Windows 11 · key rejected")
            assertEquals(StartRoute.BLOCKED, read().startRoute("office"))
            cloud = true; errors = emptyList(); pc = Role.WINDOWS
            assertEquals(StartRoute.DESKTOP, read().startRoute(null))
            assertTrue(read().choices().isEmpty())
        }
    }

    @Test fun tvTextGrowsWithTheWindow() {
        assertEquals(1.5f, tvScale(1920f, 1080f), .001f)
        assertEquals(1f, tvScale(960f, 540f), .001f)
        assertEquals(2f, tvScale(3840f, 2160f), .001f)
        assertEquals(1f, tvScale(600f, 1080f), .001f)
    }
}
