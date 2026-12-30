package dev.lima.limaboot

// Every decision about one outlet lives here. The other outlet is never part of a write.

/** Shutdown reached 0.0 W within 32 seconds in every measured session. */
internal const val QUIET_MILLIS = 30_000L
/** A longer pause between readings proves nothing about the time in between. */
internal const val QUIET_GAP = 45_000L

/** Consecutive readings of a powered, idle outlet while no system answered. One low reading is never enough. */
internal data class Quiet(val start: Long, val end: Long) {
    val settled get() = end - start >= QUIET_MILLIS
    val left get() = (QUIET_MILLIS - (end - start)).coerceAtLeast(0L)
    fun next(at: Long) = if (at - end in 0..QUIET_GAP) copy(end = at) else Quiet(at, at)
}

/** Why limaboot will not cut the power of an outlet. */
enum class Hold { CONFLICT, RUNNING, SERVICE, CLOUD, INDIRECT, OFF, OFFLINE, VPN, SETUP, UNREAD, LOADED, GRACE }

/** The actions that remove power from an outlet. */
internal val cuts = setOf("restart", "turn_off")

/** No answer only counts as silence with the VPN up, both systems configured and no boot in progress. */
internal fun Host.guarded(connected: Boolean, configured: Boolean, inGrace: Boolean): Host {
    val hold = when {
        !connected -> Hold.VPN
        !configured -> Hold.SETUP
        inGrace -> Hold.GRACE
        else -> return this
    }
    return copy(actions = actions - cuts, hold = hold)
}

/** Only the outlets are out of reach. An error from a system means that the PC is up. */
internal val Snapshot.cloudDown get() = hub == null && errors == listOf(OUTLETS_DOWN)

internal fun Snapshot.cutHold(room: String): Hold? {
    if (conflict) return Hold.CONFLICT
    if (pc != null) return Hold.RUNNING
    if (errors.any { it != OUTLETS_DOWN }) return Hold.SERVICE
    val hub = hub ?: return Hold.CLOUD
    if (!hub.direct) return Hold.INDIRECT
    val plug = hub.plugs[room]?.takeIf { hub.plugs.keys == rooms.toSet() } ?: return Hold.OFFLINE
    return when {
        plug.relay == "off" -> Hold.OFF
        plug.relay != "on" -> Hold.OFFLINE
        hub.hold == Hold.VPN || hub.hold == Hold.SETUP -> hub.hold
        plug.watts == null || !plug.watts.isFinite() || plug.watts < 0 -> Hold.UNREAD
        !plug.watts.resting() -> Hold.LOADED
        hub.hold != null -> hub.hold
        !hub.actions.containsAll(cuts) -> Hold.INDIRECT
        else -> null
    }
}

/** Power can return to an outlet whatever the other one does. The PC then starts by itself. */
internal fun Snapshot.canTurnOn(room: String): Boolean {
    val hub = hub ?: return false
    return pc == null && !conflict && errors.isEmpty() && "power_on" in hub.actions &&
        hub.plugs.keys == rooms.toSet() && hub.plugs[room]?.relay == "off" && (hub.direct || canStart)
}

internal fun Snapshot.quiet(previous: Map<String, Quiet>, at: Long): Map<String, Quiet> =
    rooms.filter { cutHold(it) == null }.associateWith { previous[it]?.next(at) ?: Quiet(at, at) }

/** Every powered outlet stayed idle and nothing answered. A sleeping PC can look the same. */
internal fun Snapshot.looksOff(quiet: Map<String, Quiet>): Boolean {
    val on = hub?.plugs.orEmpty().filterValues { it.relay == "on" }.keys
    return on.isNotEmpty() && on.all { cutHold(it) == null && quiet[it]?.settled == true }
}

internal const val HOST_WATTS = 10.0

/** A responding PC and a single loaded outlet show where the PC is. It only ever preselects a room. */
internal fun Snapshot.hostRoom(): String? = hub?.takeIf { pc != null && it.direct }?.plugs
    ?.filterValues { it.relay == "on" && (it.watts ?: 0.0) > HOST_WATTS }?.keys?.singleOrNull()

/** The rooms where the PC could be started now or could already be starting. */
internal fun Snapshot.choices(): List<String> = when {
    pc != null || conflict || errors.isNotEmpty() -> emptyList()
    else -> rooms.filter { canTurnOn(it) || (hub?.direct == true && hub.plugs[it]?.relay == "on") }
}

internal fun Snapshot.suggestedRoom(home: String?): String? {
    val choices = choices()
    return choices.singleOrNull { room ->
        hub?.plugs?.get(room)?.let { it.relay == "on" && (it.watts ?: 0.0) > HOST_WATTS } == true
    } ?: home?.takeIf { it in choices } ?: poweredRoom?.takeIf { it in choices }
}

internal enum class StartRoute { DESKTOP, SWITCH, OUTLET, RESTART, CHOOSE, WAIT, BLOCKED }

internal fun Snapshot.startRoute(room: String?): StartRoute = when {
    conflict -> StartRoute.BLOCKED
    pc?.role == Role.WINDOWS -> StartRoute.DESKTOP
    pc?.role == Role.FEDORA && "switch" in pc.actions -> StartRoute.SWITCH
    pc != null -> StartRoute.BLOCKED
    cloudDown -> StartRoute.WAIT
    errors.isNotEmpty() -> StartRoute.BLOCKED
    choices().isEmpty() -> StartRoute.WAIT
    room == null || room !in choices() -> StartRoute.CHOOSE
    canTurnOn(room) -> StartRoute.OUTLET
    cutHold(room) == null -> StartRoute.RESTART
    else -> StartRoute.WAIT
}

/** The result of a relay request. [status] is the last reading, whether or not it confirmed the request. */
internal class Relay(val status: Snapshot, val completed: Boolean)

// The other outlet can drop off the network. If it changes state, the request reached the wrong one.
private fun Snapshot.sameOutlets(before: Snapshot, room: String): Boolean {
    val was = before.hub ?: return false
    val now = hub ?: return false
    if (!now.direct || now.instance != was.instance || now.plugs.keys != rooms.toSet()) return false
    val other = rooms.single { it != room }
    val states = listOf(was, now).map { it.plugs[other]?.relay }
    return states.any { it != "on" && it != "off" } || states[0] == states[1]
}

/** Reads until the outlet reports the requested state. Only reads repeat. */
internal suspend fun settle(room: String, on: Boolean, before: Snapshot, read: suspend () -> Snapshot,
                            pause: suspend (Long) -> Unit): Relay {
    var retries = 4
    while (true) {
        val status = read()
        val relay = status.hub?.plugs?.get(room)?.relay
        val lagging = when {
            status.cloudDown || (on && status.hub == null && !status.conflict) -> true
            status.conflict || !status.sameOutlets(before, room) -> return Relay(status, false)
            // A booting PC may answer or fail while its outlet turns on. Neither is allowed while it turns off.
            !on && (status.pc != null || status.errors.isNotEmpty()) -> return Relay(status, false)
            relay == (if (on) "on" else "off") -> return Relay(status, true)
            on -> relay == "off"
            else -> status.cutHold(room) == null
        }
        if (!lagging || retries-- == 0) return Relay(status, false)
        pause(2_000)
    }
}

/** Minimum time without power before the board starts again. */
internal const val OUTLET_REST = 10_000L

/** Removes power from one idle outlet and verifies it. */
internal suspend fun cutOutlet(room: String, verified: Snapshot, authorized: () -> Boolean,
                               read: suspend () -> Snapshot, switch: suspend (Boolean) -> Unit,
                               pause: suspend (Long) -> Unit, rest: Long = 1_200): Relay {
    require(room in rooms)
    if (verified.cutHold(room) != null || !authorized()) return Relay(verified, false)
    switch(false)
    pause(rest)
    return settle(room, false, verified, read, pause)
}

/** One off write, then one on write. Stopping halfway leaves this outlet off, and Turn on recovers it. */
internal suspend fun restartOutlet(room: String, verified: Snapshot, authorized: () -> Boolean,
                                   read: suspend () -> Snapshot, switch: suspend (Boolean) -> Unit,
                                   pause: suspend (Long) -> Unit): Relay {
    val off = cutOutlet(room, verified, authorized, read, switch, pause, OUTLET_REST)
    if (!off.completed || !authorized()) return Relay(off.status, false)
    switch(true)
    pause(1_200)
    return settle(room, true, verified, read, pause)
}

/** Checks everything again before each write. Only the confirmed outlet mapping is fixed. */
internal class RelayGuard(
    private val confirmed: Map<String, String>,
    private val current: () -> Boolean,
    private val mapping: () -> Map<String, String>,
    private val vpn: () -> Boolean,
    private val systems: () -> Map<Role, Access>,
    private val grace: () -> Boolean,
    private val quiet: (String) -> Quiet?
) {
    private fun authorized() = current() && confirmed == mapping() && vpn() &&
        systems().bothSystemsConfigured() && !grace()

    /** The user already said that the PC is off. Keep watching until the readings have agreed for long enough. */
    suspend fun verify(room: String, fresh: Snapshot, read: suspend () -> Snapshot,
                       pause: suspend (Long) -> Unit, left: (Long) -> Unit = {}): Relay {
        var status = fresh
        repeat(12) {
            val hold = status.cutHold(room)
            if ((hold != null && hold != Hold.CLOUD) || !authorized()) return Relay(status, false)
            val window = quiet(room)
            if (hold == null && window?.settled == true) return Relay(status, true)
            val remaining = window?.left ?: QUIET_MILLIS
            repeat(5) { second ->
                left((remaining - second * 1_000).coerceAtLeast(0))
                pause(1_000)
                if (!authorized()) return Relay(status, false)
            }
            status = read()
        }
        return Relay(status, false)
    }

    private fun cleared(room: String) = quiet(room)?.settled == true && authorized()

    suspend fun turnOff(room: String, verified: Snapshot, read: suspend () -> Snapshot,
                        switch: suspend (Map<String, String>, String, Boolean) -> Unit,
                        pause: suspend (Long) -> Unit) =
        cutOutlet(room, verified, { cleared(room) }, read, { switch(confirmed, room, it) }, pause)

    suspend fun restart(room: String, verified: Snapshot, read: suspend () -> Snapshot, markBoot: () -> Unit,
                        switch: suspend (Map<String, String>, String, Boolean) -> Unit,
                        pause: suspend (Long) -> Unit): Relay {
        var off = false
        return restartOutlet(room, verified, { if (off) authorized() else cleared(room) }, read, { on ->
            if (on) markBoot() else off = true
            switch(confirmed, room, on)
        }, pause)
    }
}

/** What happened to a request that did not finish. [room] can now be off and needs an explicit Turn on. */
internal fun Snapshot.unfinished(room: String) = if (canTurnOn(room))
    "${roomTitle(room)} is off. Turn it on to start the PC."
else "Not confirmed. Refresh before trying again."

internal const val POWER_KEPT = "Power was not changed."

/** Why a check stopped before any write. */
internal fun Snapshot.stopped(room: String, canceled: Boolean) = when {
    canceled -> "Canceled."
    conflict -> "Two systems responded."
    pc != null -> "${pc.role.title} responded."
    cutHold(room) == Hold.LOADED -> "${roomTitle(room)} started drawing power."
    cutHold(room) == Hold.VPN -> "The VPN disconnected."
    else -> "Could not confirm that the PC is off."
} + " " + POWER_KEPT
