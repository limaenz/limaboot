package dev.lima.limaboot

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionReportTest {
    private val now = Instant.parse("2026-12-29T18:26:10Z").toEpochMilli()
    private fun entry(at: Long, event: Milestone, watts: Double? = null) = ReportEntry(now + at, event, watts)

    @Test fun formatsLocalTimeAndWatts() {
        assertEquals("Dec 29, 6:26:10 PM   Windows responded", entry(0, Milestone.WINDOWS).line(ZoneOffset.UTC))
        assertEquals("Dec 29, 6:26:10 PM   Outlet reading with no PC · 1.4 W",
            entry(0, Milestone.READING, 1.42).line(ZoneOffset.UTC))
    }

    @Test fun storageRoundTripsAndIgnoresDamage() {
        for (item in listOf(entry(0, Milestone.OFF), entry(0, Milestone.READING, 0.0)))
            assertEquals(item, ReportEntry.parse(item.store()))
        for (raw in listOf("", "x", "1|NOPE|", "a|START|", "1|START", "1|START||")) assertNull(raw, ReportEntry.parse(raw))
    }

    @Test fun unchangedEventsAddNothing() {
        var log = emptyList<ReportEntry>().append(entry(0, Milestone.READING, 1.4))
        log = log.append(entry(15_000, Milestone.READING, 1.4))
        assertEquals(1, log.size)
        assertEquals(2, log.append(entry(30_000, Milestone.READING, 1.5)).size)
        assertEquals(3, log.append(entry(30_000, Milestone.START)).append(entry(45_000, Milestone.READING, 1.4)).size)
    }

    @Test fun longWaitKeepsMilestonesFirstReadingAndLatest() {
        var log = emptyList<ReportEntry>().append(entry(0, Milestone.SHUTDOWN))
        repeat(500) { log = log.append(entry(it + 1L, Milestone.READING, it.toDouble())) }
        assertEquals(1 + READING_RUN, log.size)
        assertEquals(Milestone.SHUTDOWN, log[0].event)
        assertEquals(0.0, log[1].watts!!, 0.0)
        assertEquals((501L - (READING_RUN - 1)..500L).map { it - 1.0 }, log.drop(2).map { it.watts })
    }

    @Test fun boundedByCountAndAge() {
        var log = emptyList<ReportEntry>()
        repeat(200) { log = log.append(entry(it.toLong(), if (it % 2 == 0) Milestone.START else Milestone.END)) }
        assertEquals(REPORT_LIMIT, log.size)
        assertEquals(1, log.append(entry(REPORT_AGE + 1000, Milestone.START)).size)
        // A clock moved back must not strand entries from the future.
        assertTrue(log.append(entry(-1000, Milestone.START)).single().event == Milestone.START)
    }

    @Test fun readingsNeedASilentVerifiedSetup() {
        fun hub(office: String, living: String, watts: Double? = 1.4) = Host(Role.PLUGS, "cloud", emptySet(), false,
            mapOf("office" to Plug(office, watts, ""), "living_room" to Plug(living, 0.0, "")), direct = true)
        val pc = Host(Role.WINDOWS, "one", emptySet(), false, emptyMap())
        assertEquals(1.4, Snapshot(listOf(hub("on", "off"))).idleWatts()!!, 0.0)
        assertNull(Snapshot(listOf(hub("on", "off"), pc)).idleWatts())
        assertNull(Snapshot(listOf(hub("on", "off")), listOf("Windows 11 · key rejected")).idleWatts())
        assertNull(Snapshot(listOf(hub("on", "on"))).idleWatts())
        assertNull(Snapshot(listOf(hub("off", "off"))).idleWatts())
        assertNull(Snapshot(listOf(hub("on", "off", null))).idleWatts())
        assertNull(Snapshot(listOf(pc)).idleWatts())
    }
}
