package dev.lima.limaboot

import android.app.Application
import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val WATCH_LIMIT = 240_000L
private enum class Watch { REACHED, OFF }

data class Confirmation(val host: Host, val action: String, val title: String, val detail: String, val room: String,
    val createdAt: Long = SystemClock.elapsedRealtime(), val playAfter: Boolean = false,
    /** What happens after the user confirms, in order. */
    val steps: List<String> = emptyList()) {
    fun validGamingAction() = when (action) {
        "switch" -> host.role == Role.FEDORA && room.isEmpty()
        "power_on", "restart" -> host.role == Role.PLUGS && room in rooms
        else -> false
    }

    fun current(now: Long) = now - createdAt in 0L until 30_000L
}

internal class Panel(application: Application) : AndroidViewModel(application), DashboardPort {
    override val configured get() = config.keys
    override fun waitForPc() = watch()
    private val vault = Vault(application)
    private val preferences = application.getSharedPreferences("display", 0)
    override var hostName by mutableStateOf(preferences.getString("nightjar", "").orEmpty())
        private set
    override var notice by mutableStateOf("")
    var config by mutableStateOf(runCatching { vault.load() }.getOrElse {
        notice = "Set up your connections again."
        emptyMap()
    })
        private set
    internal val outlets = Outlets(vault)
    override var linked by mutableStateOf(runCatching { outlets.linked() }.getOrDefault(false))
        private set
    internal var ids by mutableStateOf(runCatching { outlets.mapping() }.getOrDefault(emptyMap()))
        private set
    override var energy by mutableStateOf(emptyMap<String, EnergyWindow>())
        private set

    override var offerVpn by mutableStateOf(false)
        private set

    private val grid = Grid.create(application, outlets)
    private fun vpnConnected() = grid.vpn()

    private fun anySystemConfigured() = config.any { (role, access) ->
        role != Role.PLUGS && access.url.isNotBlank() && access.valid()
    }

    private var connectingVpn = false

    // Tailscale takes a few seconds to come up. Reading before that would offer the button again.
    override fun connecting() {
        connectingVpn = true
        offerVpn = false
        refresh()
    }

    private suspend fun awaitVpn() {
        if (!connectingVpn) return
        connectingVpn = false
        notice = "Connecting Tailscale…"
        kotlinx.coroutines.withTimeoutOrNull(15_000) { while (!vpnConnected()) delay(300) }
    }

    override fun connectIntent() = Intent("com.tailscale.ipn.CONNECT_VPN").setPackage("com.tailscale.ipn")

    fun reloadLink() {
        linked = outlets.linked()
        ids = outlets.mapping()
        energy = emptyMap()
        quiet = emptyMap()
        state = Snapshot()
        dismissReview()
    }

    // Kept outside the activity, so moving to the monitor cannot forget a boot in progress.
    private fun markBoot() = preferences.edit {
        putLong("boot", SystemClock.elapsedRealtime())
        putLong("bootWall", System.currentTimeMillis())
    }

    private fun inGrace() = booting(preferences.getLong("boot", -1), SystemClock.elapsedRealtime()) ||
        booting(preferences.getLong("bootWall", -1), System.currentTimeMillis())

    /** Time left in which a recent power request can still explain a silent PC. */
    override val guardLeft: Long get() = maxOf(
        left(preferences.getLong("boot", -1), SystemClock.elapsedRealtime()),
        left(preferences.getLong("bootWall", -1), System.currentTimeMillis()))

    private fun left(start: Long, now: Long) = if (booting(start, now)) BOOT_GRACE - (now - start) else 0L

    override var homeRoom by mutableStateOf(preferences.getString("home", null))
        private set
    override var quiet by mutableStateOf(emptyMap<String, Quiet>())
        private set

    private suspend fun read(probeStream: Boolean = false, pcOnly: Boolean = false,
                             onHost: (Host) -> Unit = {}): Snapshot {
        val mapping = ids
        val raw = if (pcOnly) grid.read(config - Role.PLUGS, emptyMap(), probeStream)
            else grid.read(config, mapping, probeStream, onHost)
        val connected = vpnConnected()
        offerVpn = raw.pc == null && !raw.conflict && anySystemConfigured() && !connected &&
            connectIntent().resolveActivity(getApplication<Application>().packageManager) != null
        if (pcOnly) {
            // This read says nothing about the outlets, but any answer ends the silence.
            if (raw.pc != null || raw.conflict || raw.errors.isNotEmpty()) quiet = emptyMap()
            return raw
        }
        val result = if (raw.hub?.direct == true) raw.copy(hosts = raw.hosts.map {
            if (it === raw.hub) it.guarded(connected, config.bothSystemsConfigured(), inGrace()) else it
        }) else raw
        quiet = result.quiet(quiet, SystemClock.elapsedRealtime())
        result.hostRoom()?.takeIf { it != homeRoom }?.let {
            homeRoom = it
            preferences.edit { putString("home", it) }
        }
        energy = result.hub?.takeIf { it.direct }?.plugs.orEmpty().mapNotNull { (room, plug) ->
            val sample = plug.watts?.takeIf { plug.relay == "on" } ?: return@mapNotNull null
            room to (energy[room]?.next(result.checkedAt, sample)
                ?: EnergyWindow(result.checkedAt, result.checkedAt, sample))
        }.toMap()
        return result
    }

    override var state by mutableStateOf(Snapshot())
        private set
    override var busy by mutableStateOf(false)
        private set
    override var waiting by mutableStateOf(false)
        private set
    var launchDesktop by mutableStateOf(false)
        private set
    override var shutdownReview by mutableStateOf<ShutdownReview?>(null)
        private set

    private var offlineObserved = false
    private var recovery: String? = null

    override fun dismissReview() {
        if (shutdownReview != null) notice = ""
        offlineObserved = false
        shutdownReview = null
    }

    override var confirmation by mutableStateOf<Confirmation?>(null)
    private var desktopDeadline = 0L
    private var monitor: Job? = null
    private var backgroundRead: Job? = null
    private var session = 0L

    fun leaveDashboard() {
        backgroundRead?.cancel()
        if (waiting) stopWatching()
        launchDesktop = false
        confirmation = null
        session++
    }

    fun refreshLive() {
        if ((config.isEmpty() && ids.isEmpty()) || busy || waiting || launchDesktop || confirmation != null || backgroundRead?.isActive == true) return
        backgroundRead = viewModelScope.launch {
            val silent = state.pc == null
            val result = read()
            if (confirmation == null) {
                publish(result)
                // An explanation of the silence is old news once a PC answers.
                if (silent && result.pc != null) notice = ""
            }
        }
    }

    fun save(values: Map<Role, Access>, host: String): Boolean {
        if (busy || waiting) return false
        leaveDashboard()
        if (runCatching { vault.save(values) }.isFailure) return false
        hostName = host.trim()
        preferences.edit {
            putString("nightjar", hostName)
            remove("gameTitle")
        }
        config = values.filterValues { it.url.isNotEmpty() }
        state = Snapshot()
        quiet = emptyMap()
        dismissReview()
        refresh()
        return true
    }

    // A failed diagnostic write must never interrupt a power sequence.
    private fun note(event: Milestone, watts: Double? = null) {
        runCatching { SessionReport.record(getApplication(), event, watts) }
    }

    private fun publish(result: Snapshot) {
        state = result
        result.idleWatts()?.let { note(Milestone.READING, it) }
        // A recovery hint stays until the room it names has power or a PC answers.
        if (recovery?.let { result.canTurnOn(it) } == false) {
            recovery = null
            notice = ""
        }
        val review = shutdownReview ?: return
        if (!review.retain(result, offlineObserved, result.looksOff(quiet))) {
            dismissReview()
            notice = ""
        } else if (result.pc == null) offlineObserved = true
    }

    override fun refresh() {
        if (busy || waiting || confirmation != null) return
        backgroundRead?.cancel()
        busy = true
        viewModelScope.launch {
            try {
                awaitVpn()
                val seen = mutableListOf<Host>()
                val result = read { host ->
                    seen.add(host)
                    // Keep the last timestamped reading visible while the other OS times out.
                    // Controls stay in place but disabled, and every command verifies the PC again.
                    state = Snapshot(seen + listOfNotNull(state.hub), checkedAt = state.checkedAt)
                }
                publish(result)
                if (recovery == null) notice = ""
            } finally {
                busy = false
            }
        }
    }

    override var countdown by mutableStateOf<Int?>(null)
        private set
    override var stepDetail by mutableStateOf("")
        private set
    override var steps by mutableStateOf<Steps?>(null)
        private set

    /** Only offered while nothing has been written yet. */
    override fun cancelCheck() {
        if (countdown != null) session++
    }

    // Two visible activities must not overlap relay commands or reuse a pre-cycle reading.
    private companion object { val commands = kotlinx.coroutines.sync.Mutex() }

    override fun confirm(item: Confirmation) {
        if (confirmation !== item) return
        confirmation = null
        val startSession = session
        if (busy || waiting) return
        if (item.action == "shutdown") {
            if (!item.playAfter && "shutdown" in item.host.actions)
                shutdown(ShutdownRequest(item.host.role, item.host.instance, item.createdAt))
            return
        }
        backgroundRead?.cancel()
        busy = true
        notice = "Checking PC…"
        viewModelScope.launch {
            if (!commands.tryLock()) {
                busy = false
                notice = "Another command is in progress. Refresh before retrying."
                return@launch
            }
            try {
                val fresh = read(pcOnly = item.action == "switch")
                state = fresh
                if (session != startSession || !item.current(SystemClock.elapsedRealtime())) {
                    notice = "Confirmation expired. Check the status and try again."
                    return@launch
                }
                val target = fresh.verifiedTarget(item.host, item.action, item.room)
                if (target == null || (item.playAfter && !item.validGamingAction())) {
                    notice = "Status changed. Check your PC."
                    return@launch
                }
                dismissReview()
                if (item.action in cuts) {
                    if (!cut(item, fresh, startSession)) return@launch
                } else if (target.direct) {
                    val mapping = ids
                    val name = roomTitle(item.room)
                    notice = "Turning on $name…"
                    markBoot()
                    note(Milestone.POWER)
                    grid.switch(mapping, item.room, true)
                    delay(1200)
                    val result = settle(item.room, true, fresh, { read() }) { delay(it) }
                    state = result.status
                    if (!result.completed) {
                        notice = "Could not confirm that $name is on. Check the outlet before retrying."
                        return@launch
                    }
                    recovery = null
                    note(Milestone.ON)
                } else {
                    notice = "Requesting restart…"
                    markBoot()
                    grid.send(config.getValue(target.role), target, item.action, item.room)
                    if (item.action == "switch") note(Milestone.SWITCH)
                }
                notice = "Request accepted. Waiting for an update."
                val goal = when (item.host.role) {
                    Role.FEDORA -> Role.WINDOWS
                    Role.WINDOWS -> Role.FEDORA
                    Role.PLUGS -> null
                }
                val targetRole = goal ?: Role.WINDOWS
                if (session != startSession) return@launch
                if (targetRole in config) watch(targetRole, item.playAfter)
                else notice = "Request accepted. Connect the " + targetRole.title + " service to track startup."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                state = read()
                explain(item.room, "Request unconfirmed. Refresh before trying again.")
            } finally {
                countdown = null
                stepDetail = ""
                steps = null
                commands.unlock()
                busy = false
            }
        }
    }

    /** Waits for lasting silence, then cuts the power. A restart also brings it back. True only after a verified restart. */
    private suspend fun cut(item: Confirmation, fresh: Snapshot, startSession: Long): Boolean {
        val room = item.room
        val name = roomTitle(room)
        val guard = RelayGuard(ids, { session == startSession }, { ids }, ::vpnConnected, { config }, ::inGrace) { quiet[it] }
        notice = "Making sure the PC is off…"
        steps = Steps(item.steps, 0)
        val checked = guard.verify(room, fresh, { read().also { state = it } }, { delay(it) }) {
            countdown = ((it + 999) / 1000).toInt()
        }
        countdown = null
        if (!checked.completed) {
            // The last reading can be older than the reason, such as a VPN that just dropped.
            val canceled = session != startSession
            state = if (canceled) checked.status else read()
            notice = state.stopped(room, canceled)
            return false
        }
        state = checked.status
        steps = steps?.copy(at = 1)
        val write: suspend (Map<String, String>, String, Boolean) -> Unit = { ids, target, on -> grid.switch(ids, target, on) }
        if (item.action == "turn_off") {
            notice = "Turning off $name…"
            note(Milestone.CUT)
            val result = guard.turnOff(room, checked.status, { read().also { state = it } }, write) { delay(it) }
            state = result.status
            if (result.completed) note(Milestone.OFF)
            notice = if (result.completed) "" else "Could not confirm that $name is off. Refresh before trying again."
            return false
        }
        notice = "Restarting $name…"
        stepDetail = "Power returns in 10 seconds. Leaving now keeps this outlet off."
        note(Milestone.RESTART)
        val result = guard.restart(room, checked.status, { read().also { state = it } }, markBoot = {
            notice = "Turning $name back on…"
            stepDetail = "Verified off. The PC starts when power returns."
            steps = steps?.copy(at = 2)
            note(Milestone.OFF)
            markBoot()
        }, write) { delay(it) }
        state = result.status
        if (result.completed) note(Milestone.ON) else explain(room, null)
        return result.completed
    }

    private fun explain(room: String, fallback: String?) {
        recovery = room.takeIf { it in rooms && state.canTurnOn(it) }
        notice = if (recovery == null && fallback != null) fallback else state.unfinished(room)
    }

    override var pendingGoal by mutableStateOf<Role?>(null)
        private set

    suspend fun checkDesktop(instance: String?): Boolean {
        if (busy || waiting || instance.isNullOrBlank() || Role.WINDOWS !in config) return false
        return read(probeStream = true, pcOnly = true).canResumeDesktop(instance)
    }

    fun stopSession(instance: String?) =
        shutdown(ShutdownRequest(Role.WINDOWS, instance, SystemClock.elapsedRealtime()))

    private fun shutdown(request: ShutdownRequest) {
        if (busy || waiting || confirmation != null || shutdownReview != null) return
        backgroundRead?.cancel()
        dismissReview()
        val token = session
        val mapping = ids
        busy = true
        notice = "Checking PC…"
        viewModelScope.launch {
            try {
                // Read optional outlet evidence first. A slow cloud must never age a challenge.
                val hub = if (mapping.isEmpty()) null else grid.read(emptyMap(), mapping, false).hub
                if (token != session) {
                    notice = "Shutdown canceled. Check the PC."
                    return@launch
                }
                val pc = read(pcOnly = true)
                val fresh = pc.copy(hosts = pc.hosts + listOfNotNull(hub))
                state = fresh
                val host = request.claim(fresh, SystemClock.elapsedRealtime())
                if (token != session || host == null) {
                    notice = "Could not verify the PC. No shutdown sent."
                    return@launch
                }
                shutdownReview = fresh.shutdownReview(false)
                notice = "Requesting shutdown…"
                grid.send(config.getValue(host.role), host, "shutdown", "")
                shutdownReview = shutdownReview?.copy(accepted = true, requestedAt = java.time.Instant.now())
                note(Milestone.SHUTDOWN)
                notice = "Request accepted. The outlet stays on."
                delay(2500)
                publish(read())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                note(Milestone.UNKNOWN)
                notice = "Shutdown unconfirmed. Outlet left on."
            } finally {
                busy = false
            }
        }
    }

    override var watchStarted by mutableLongStateOf(0L)
        private set

    fun watch(goal: Role? = null, play: Boolean = false) {
        if (waiting || config.keys.none { it != Role.PLUGS }) {
            if (!waiting) notice = "Connect a PC to monitor startup."
            return
        }
        backgroundRead?.cancel()
        pendingGoal = goal
        val playRequested = play && goal == Role.WINDOWS
        waiting = true
        launchDesktop = false
        notice = ""
        watchStarted = SystemClock.elapsedRealtime()
        monitor = viewModelScope.launch {
            try {
                val outcome = kotlinx.coroutines.withTimeoutOrNull(WATCH_LIMIT) {
                    var responded = false
                    var turn = 0
                    while (true) {
                        // A slow outlet service must not hold back Desktop once the PC answers.
                        val full = !playRequested || (state.pc == null && turn++ % 3 == 0)
                        val result = read(probeStream = playRequested, pcOnly = !full)
                        state = if (full) result else result.copy(hosts = result.hosts + listOfNotNull(state.hub),
                            checkedAt = state.checkedAt)
                        val pc = result.pc
                        // Right after a switch the previous system still answers for a moment.
                        if (pc != null && !responded && (goal == null || pc.role == goal)) {
                            responded = true
                            note(if (pc.role == Role.WINDOWS) Milestone.WINDOWS else Milestone.FEDORA)
                        }
                        if (pc != null && (goal == null || pc.role == goal) && (!playRequested || result.readyForDesktop())) {
                            notice = ""
                            desktopDeadline = SystemClock.elapsedRealtime() + 15_000
                            launchDesktop = playRequested
                            return@withTimeoutOrNull Watch.REACHED
                        }
                        // Nothing is starting, so waiting longer cannot help. Offer the restart instead.
                        if (full && result.looksOff(quiet)) return@withTimeoutOrNull Watch.OFF
                        delay(6000)
                    }
                    @Suppress("UNREACHABLE_CODE") Watch.OFF
                }
                if (outcome != Watch.REACHED) notice = when {
                    outcome == Watch.OFF -> "No system started and the outlets stayed idle."
                    offerVpn -> "Connect Tailscale and try again."
                    playRequested && state.pc?.role == Role.WINDOWS -> "Windows is online. Check Rubylight."
                    state.pc != null -> "${state.pc?.role?.title} is still running."
                    else -> "No answer in ${WATCH_LIMIT / 60_000} minutes. Check startup, sign-in and the network."
                }
            } finally {
                pendingGoal = null
                waiting = false
            }
        }
    }

    override fun stopWatching() {
        monitor?.cancel()
        notice = ""
    }

    fun desktopStillReady() = state.readyForDesktop() &&
        SystemClock.elapsedRealtime() <= desktopDeadline

    fun consumeDesktop(): Boolean {
        launchDesktop = false
        return SystemClock.elapsedRealtime() <= desktopDeadline
    }
}
