package dev.lima.limaboot

import android.content.Context
import android.text.format.DateFormat
import androidx.core.content.edit
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Fixed labels and outlet watts only. No free-form strings from the network, device or user.
internal enum class Milestone(val label: String) {
    START("Start requested"), READY("Desktop service ready"), REQUESTED("Player requested"),
    FILLED("Player in full screen"), WINDOWED("Player left in a window"), MISSED("Player did not open"), REOPENED("Player reopened in full screen"),
    ORDERED("limaboot placed behind player"), BURIED("DeX home left behind player"),
    RETURNED("Back in limaboot"), RESUME("Resume requested"), END("Session ended"),
    SHUTDOWN("Shutdown accepted"), UNKNOWN("Shutdown unconfirmed"),
    SWITCH("Switch accepted"), RESTART("Outlet restart confirmed"), CUT("Outlet turn-off confirmed"), OFF("Outlet verified off"),
    POWER("Power on requested"), ON("Power on verified"), WINDOWS("Windows responded"), FEDORA("Fedora responded"),
    READING("Outlet reading with no PC")
}

internal const val REPORT_LIMIT = 60
internal const val READING_RUN = 12
internal const val REPORT_AGE = 48 * 60 * 60 * 1000L

internal data class ReportEntry(val at: Long, val event: Milestone, val watts: Double? = null) {
    fun store() = listOf(at, event.name, watts ?: "").joinToString("|")
    fun line(zone: ZoneId = ZoneId.systemDefault(), clock: String = "h:mm:ss a") = Instant.ofEpochMilli(at).atZone(zone)
        .format(DateTimeFormatter.ofPattern("MMM d, $clock", Locale.US)) + "   " + event.label +
        watts?.let { String.format(Locale.US, " · %.1f W", it) }.orEmpty()

    companion object {
        fun parse(raw: String): ReportEntry? = runCatching {
            val (at, name, watts) = raw.split("|").also { require(it.size == 3) }
            ReportEntry(at.toLong(), Milestone.valueOf(name), watts.toDoubleOrNull())
        }.getOrNull()
    }
}

// An unchanged event adds nothing. A long idle wait keeps its first reading and the latest ones,
// so it cannot push the session milestones out of the report.
internal fun List<ReportEntry>.append(next: ReportEntry): List<ReportEntry> {
    val recent = filter { next.at - it.at in 0 until REPORT_AGE }
    if (recent.lastOrNull()?.let { it.event == next.event && it.watts == next.watts } == true) return recent
    val run = recent.takeLastWhile { it.event == Milestone.READING }.size
    val kept = if (next.event == Milestone.READING && run >= READING_RUN)
        recent.filterIndexed { index, _ -> index != recent.size - run + 1 } else recent
    return (kept + next).takeLast(REPORT_LIMIT)
}

/** A draw is only informative while a single outlet is on and nothing answers or conflicts. */
internal fun Snapshot.idleWatts(): Double? =
    if (pc != null || conflict || errors.isNotEmpty()) null
    else poweredRoom?.let { hub?.plugs?.get(it)?.watts }

internal object SessionReport {
    private fun prefs(context: Context) = context.getSharedPreferences("session_summary", Context.MODE_PRIVATE)

    private fun entries(context: Context) =
        prefs(context).getString("log", null)?.lines().orEmpty().mapNotNull(ReportEntry::parse)

    @Synchronized fun record(context: Context, event: Milestone, watts: Double? = null) {
        val updated = entries(context).append(ReportEntry(System.currentTimeMillis(), event, watts))
        prefs(context).edit {
            // Drop the elapsed-time format used before 0.21.
            remove("start"); remove("events")
            putString("log", updated.joinToString("\n") { it.store() })
        }
    }

    fun lines(context: Context): List<String> = entries(context).map {
        it.line(clock = if (DateFormat.is24HourFormat(context)) "HH:mm:ss" else "h:mm:ss a")
    }

    fun clear(context: Context) = prefs(context).edit { clear() }
}
