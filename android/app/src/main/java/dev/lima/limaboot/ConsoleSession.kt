package dev.lima.limaboot

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class Phase { IDLE, PREPARING, UPDATING, OPENING, ACTIVE, RESUMING, STOPPING, CLEANUP }

// Identity is intentionally ephemeral. A recreated activity may recover an active
// interruption rule, never permission to launch a player or send a command.
internal class Attempt(val display: Int, val resume: Boolean)

internal enum class Handoff { CANCEL, HOLD, CHECK, LAUNCH }

// Losing the display withdraws the request. Losing focus only delays it, since Windows can take
// minutes to boot. The player never opens over another window or on evidence that has expired.
internal fun bootDecision(sameDisplay: Boolean, focused: Boolean, fresh: Boolean,
                          working: Boolean, ready: Boolean, installing: Boolean) = when {
    !sameDisplay -> Handoff.CANCEL
    working -> Handoff.HOLD
    !ready -> Handoff.CANCEL
    !focused || installing -> Handoff.HOLD
    !fresh -> Handoff.CHECK
    else -> Handoff.LAUNCH
}

internal class ConsoleSession {
    var phase by mutableStateOf(Phase.IDLE)
        private set
    var attempt by mutableStateOf<Attempt?>(null)
        private set
    val active get() = phase in setOf(Phase.ACTIVE, Phase.RESUMING, Phase.STOPPING)
    val cleanup get() = phase == Phase.CLEANUP

    // DeX stops and resumes the dashboard while the player opens. Only a dashboard that left the screen
    // after that has come back. A recreated activity left it by definition.
    private var hidden = true
    val returned get() = active && hidden

    fun hide() {
        hidden = true
    }

    val cancelOnStop get() = phase == Phase.PREPARING || phase == Phase.UPDATING

    // Only a visible wait can survive focus loss. A relay cycle alone never qualifies.
    fun holdingBoot(display: Int?, waiting: Boolean, ready: Boolean, confirming: Boolean) =
        cancelOnStop && (waiting || ready || phase == Phase.UPDATING) && !confirming &&
            display != null && attempt?.display == display

    fun begin(display: Int?, resume: Boolean = false): Attempt? {
        if (display == null || display <= 0 || phase != (if (resume) Phase.ACTIVE else Phase.IDLE)) return null
        phase = if (resume) Phase.RESUMING else Phase.PREPARING
        return Attempt(display, resume).also { attempt = it }
    }

    fun updating() {
        if (phase == Phase.PREPARING) phase = Phase.UPDATING
    }

    fun retry() {
        if (phase == Phase.UPDATING) phase = Phase.PREPARING
    }

    fun consume(ticket: Attempt, display: Int?): Boolean {
        if (ticket !== attempt) return false
        if (ticket.display != display) {
            pause()
            return false
        }
        attempt = null
        hidden = false
        phase = Phase.OPENING
        return true
    }

    fun stopPrompt(show: Boolean) {
        if (phase == Phase.ACTIVE && show) phase = Phase.STOPPING
        else if (phase == Phase.STOPPING && !show) phase = Phase.ACTIVE
    }

    fun sync(live: Boolean, pending: Boolean) {
        attempt = null
        phase = when {
            live -> Phase.ACTIVE
            pending -> Phase.CLEANUP
            else -> Phase.IDLE
        }
    }

    fun pause() {
        attempt = null
        phase = when {
            active -> Phase.ACTIVE
            cleanup -> Phase.CLEANUP
            else -> Phase.IDLE
        }
    }
}

internal class ShutdownRequest(private val role: Role, private val instance: String?, private val created: Long) {
    private var consumed = false

    fun claim(status: Snapshot, now: Long): Host? {
        if (consumed) return null
        consumed = true
        if (now - created !in 0L until 30_000L) return null
        return status.sessionShutdown(instance, role)
    }
}
