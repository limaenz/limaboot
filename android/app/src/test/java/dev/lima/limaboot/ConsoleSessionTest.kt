package dev.lima.limaboot

import android.content.pm.ApplicationInfo
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ConsoleSessionTest {
    @Test fun onlyThePausedFlagMeansThatAPhoneModeHoldsNightjar() {
        assertTrue(suspended(ApplicationInfo.FLAG_SUSPENDED or ApplicationInfo.FLAG_INSTALLED))
        assertFalse(suspended(ApplicationInfo.FLAG_INSTALLED))
        assertFalse(suspended(0))
    }

    @Test fun cancelAndReplacementInvalidateOldResultsEvenOnSameScreen() {
        val session = ConsoleSession()
        assertNull(session.begin(0))
        repeat(100) {
            val old = requireNotNull(session.begin(42))
            assertNull(session.begin(42))
            session.pause()
            val next = requireNotNull(session.begin(42))
            assertFalse(session.consume(old, 42))
            assertTrue(session.consume(next, 42))
            assertFalse(session.consume(next, 42))
            session.sync(false, false)
        }
    }

    @Test fun resumeNeverMigratesOrSurvivesProcessLoss() {
        val session = ConsoleSession()
        session.sync(true, true)
        val attempt = requireNotNull(session.begin(11, resume = true))
        assertFalse(session.consume(attempt, 12))
        assertFalse(ConsoleSession().consume(attempt, 11))
        session.pause()
        assertEquals(Phase.ACTIVE, session.phase)
        session.sync(false, true)
        assertNull(session.begin(11, resume = true))
        assertNull(session.begin(11))
        assertEquals(Phase.CLEANUP, session.phase)
    }

    @Test fun updateAndPromptTransitionsCannotAuthorizeASecondLaunch() {
        val session = ConsoleSession()
        val ticket = requireNotNull(session.begin(4))
        session.updating()
        assertEquals(Phase.UPDATING, session.phase)
        assertNull(session.begin(4))
        session.retry()
        assertTrue(session.consume(ticket, 4))
        session.sync(true, true)
        session.stopPrompt(true)
        assertNull(session.begin(4, resume = true))
        session.pause()
        assertEquals(Phase.ACTIVE, session.phase)
        assertNotNull(session.begin(4, resume = true))
    }

    @Test fun twoCyclesRequireNewConsentAndNoAutomaticRelayWrites() = kotlinx.coroutines.runBlocking {
        val windows = Host(Role.WINDOWS, "w", setOf("shutdown"), true, emptyMap(), "a".repeat(32))
        val now = Instant.EPOCH
        var sends = 0
        for (room in rooms) {
            fun hub(watts: Double) = Host(Role.PLUGS, "direct", setOf("power_on") + cuts, false, rooms.associateWith {
                if (it == room) Plug("on", watts, "") else Plug("off", null, "")
            }, direct = true)
            val status = Snapshot(listOf(windows, hub(90.0)), checkedAt = now)
            val command = ShutdownRequest(Role.WINDOWS, "w", 100)
            assertNull(command.claim(status.copy(hosts = listOf(windows.copy(instance = "new"))), 200))
            assertNull(command.claim(status, 201))
            val accepted = ShutdownRequest(Role.WINDOWS, "w", 100)
            if (accepted.claim(status, 400) != null) sends++
            assertNull(accepted.claim(status, 401))
            val low = Snapshot(listOf(hub(1.0)), checkedAt = now.plusSeconds(40))
            val review = requireNotNull(status.shutdownReview(true))
            assertNull(low.cutHold(room))
            assertTrue(review.retain(low, false, false))
            assertFalse(review.retain(low, true, true))
            assertFalse(review.retain(status, true, false))
            assertFalse(review.retain(Snapshot(checkedAt = now.minusSeconds(1)), false, false))
            assertFalse(review.retain(low.copy(checkedAt = now.plusSeconds(301)), false, false))
            assertTrue(review.expired(now.plusSeconds(301)))
            assertEquals(Hold.RUNNING, low.copy(hosts = listOf(hub(1.0), windows)).cutHold(room))
            assertNull(ShutdownRequest(Role.WINDOWS, "w", 100).claim(status, 30100))
            assertEquals(StartRoute.RESTART, low.startRoute(room))
            val writes = mutableListOf<Boolean>()
            val off = hub(0.0).copy(plugs = rooms.associateWith { Plug("off", 0.0, "") })
            assertFalse(restartOutlet(room, low, { false }, { error("No read") }, { writes.add(it) }, {}).completed)
            assertTrue(writes.isEmpty())
            val restarted = restartOutlet(room, low, { true }, {
                Snapshot(listOf(if (writes.last()) hub(80.0) else off))
            }, { writes.add(it) }, {})
            assertTrue(restarted.completed)
            assertEquals(listOf(false, true), writes)
            assertEquals(StartRoute.WAIT, restarted.status.startRoute(room))
        }
        assertEquals(2, sends)
    }

    @Test fun onlyADashboardThatLeftTheScreenCountsAsReturned() {
        val flow = ConsoleSession()
        assertFalse(flow.returned)
        val start = flow.begin(2)!!
        assertTrue(flow.consume(start, 2))
        flow.sync(true, true)
        assertFalse(flow.returned)
        flow.hide()
        assertTrue(flow.returned)

        val resume = flow.begin(2, resume = true)!!
        assertTrue(flow.consume(resume, 2))
        flow.sync(true, true)
        assertFalse(flow.returned)
        flow.hide()
        flow.sync(false, false)
        assertFalse(flow.returned)

        val recreated = ConsoleSession()
        recreated.sync(true, true)
        assertTrue(recreated.returned)
    }
}
