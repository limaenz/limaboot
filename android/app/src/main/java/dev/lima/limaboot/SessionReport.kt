package dev.lima.limaboot

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit

// One local session only. No free-form strings from the network, device or user.
internal enum class Milestone(val label: String) {
    START("Start requested"), READY("Desktop service ready"), REQUESTED("Player requested"),
    RETURNED("Back in limaboot"), RESUME("Resume requested"), END("Session ended"),
    SHUTDOWN("Shutdown accepted"), UNKNOWN("Shutdown unconfirmed")
}

internal object SessionReport {
    private fun prefs(context: Context) = context.getSharedPreferences("session_summary", Context.MODE_PRIVATE)
    fun record(context: Context, event: Milestone) {
        val store = prefs(context)
        val now = SystemClock.elapsedRealtime()
        val start = store.getLong("start", -1)
        val reset = event == Milestone.START || !sessionLive(start, now)
        val elapsed = if (reset) 0 else (now - start) / 1000
        val previous = if (reset) emptyList() else lines(context)
        val entry = "$elapsed s   ${event.label}"
        if (previous.lastOrNull()?.endsWith("   " + event.label) == true) return
        store.edit {
            if (reset) putLong("start", now)
            putString("events", (previous + entry).takeLast(12).joinToString("\n"))
        }
    }

    fun lines(context: Context): List<String> =
        prefs(context).getString("events", null)?.lines().orEmpty()

    fun clear(context: Context) = prefs(context).edit { clear() }
}
