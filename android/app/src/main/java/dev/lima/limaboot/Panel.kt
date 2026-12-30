package dev.lima.limaboot

import android.app.Application
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class Confirmation(val host: Host, val action: String, val title: String, val detail: String, val room: String,
    val createdAt: Long = SystemClock.elapsedRealtime(), val playAfter: Boolean = false) {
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

    private fun vpnConnected(): Boolean {
        val network = getApplication<Application>().getSystemService(ConnectivityManager::class.java) ?: return false
        return network.getNetworkCapabilities(network.activeNetwork)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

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

    private suspend fun read(probeStream: Boolean = false, pcOnly: Boolean = false,
                             onHost: (Host) -> Unit = {}): Snapshot {
        val mapping = ids
        val raw = if (pcOnly) Station.read(config - Role.PLUGS, probeStream = probeStream)
            else Station.read(config, if (mapping.isEmpty()) null else ({ outlets.read(mapping) }), probeStream, onHost)
        val connected = vpnConnected()
        offerVpn = raw.pc == null && !raw.conflict && anySystemConfigured() && !connected &&
            connectIntent().resolveActivity(getApplication<Application>().packageManager) != null
        val result = if (raw.hub?.direct == true) raw.copy(hosts = raw.hosts.map {
            if (it === raw.hub) it.allowRestart(connected, config.bothSystemsConfigured(), inGrace()) else it
        }) else raw
        if (pcOnly) return result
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
            val result = read()
            if (confirmation == null) {
                publish(result)
                if (result.pc != null && notice.startsWith("Still unreachable")) notice = ""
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
        if (notice == RESTART_OFF && !result.canStart) notice = ""
        val review = shutdownReview ?: return
        if (!review.retain(result, offlineObserved)) {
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
                if (notice != RESTART_OFF) notice = ""
            } finally {
                busy = false
            }
        }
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
                val target = if (item.action == "disconnect") {
                    fresh.hub?.takeIf { it.direct && shutdownReview?.eligible(fresh, item.room) == true }
                } else fresh.verifiedTarget(item.host, item.action, item.room)

                if (target == null || (item.playAfter && !item.validGamingAction())) {
                    if (item.action == "disconnect") dismissReview()
                    notice = "Status changed. Check your PC."
                    return@launch
                }
                if (item.action == "disconnect") dismissReview()
                if (item.action == "restart") {
                    val mapping = ids
                    notice = "Restarting outlet…"
                    note(Milestone.RESTART)
                    val executor = PanelRestart(mapping, { session == startSession }, { ids },
                        ::vpnConnected, { config }, ::inGrace)
                    val result = executor.run(item.room, fresh, read = { read() }, markBoot = {
                        notice = "Restoring power…"
                        note(Milestone.OFF)
                        markBoot()
                    }, switch = { fixed, room, on ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            outlets.switch(fixed, room, on)
                        }
                    }, pause = { delay(it) })
                    state = result.status
                    if (!result.completed) {
                        notice = result.status.restartNotice()
                        return@launch
                    }
                    note(Milestone.ON)
                } else if (target.direct) {
                    val mapping = ids
                    notice = if (item.action == "power_on") "Turning on the outlet…" else "Disconnecting outlet…"
                    if (item.action == "power_on") {
                        markBoot()
                        note(Milestone.POWER)
                    }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        outlets.switch(mapping, item.room, item.action == "power_on")
                    }
                    delay(1200)
                    state = read()
                    if (item.action == "power_on" && !state.confirmedPowerOn(item.room)) {
                        notice = "Power on unconfirmed. Check the outlet before retrying."
                        return@launch
                    }
                    if (item.action == "disconnect") {
                        if (state.hub?.plugs?.get(item.room)?.relay == "off") {
                            dismissReview()
                            notice = ""
                            note(Milestone.OFF)
                        } else notice = "Outlet change unconfirmed."
                        return@launch
                    }
                    note(Milestone.ON)
                } else {
                    notice = "Requesting restart…"
                    markBoot()
                    Station.send(config.getValue(target.role), target, item.action, item.room)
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
                notice = "Request unconfirmed. Refresh before trying again."
                state = read()
                if (item.action == "restart") notice = state.restartNotice()
            } finally {
                commands.unlock()
                busy = false
            }
        }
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
                val hub = if (mapping.isEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { outlets.read(mapping) }.getOrNull()
                }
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
                Station.send(config.getValue(host.role), host, "shutdown", "")
                shutdownReview = shutdownReview?.copy(accepted = true, requestedAt = java.time.Instant.now())
                note(Milestone.SHUTDOWN)
                notice = "Shutdown accepted. Outlet left on."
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
        monitor = viewModelScope.launch {
            try {
                val reached = kotlinx.coroutines.withTimeoutOrNull(240_000) {
                    var responded = false
                    while (true) {
                        val checkingStream = playRequested
                        val result = read(probeStream = checkingStream, pcOnly = checkingStream)
                        state = result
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
                            return@withTimeoutOrNull true
                        }
                        delay(6000)
                    }
                }
                if (reached == null) notice = when {
                    offerVpn -> "Connect Tailscale and try again."
                    playRequested && state.pc?.role == Role.WINDOWS -> "Windows is online. Check Rubylight."
                    playRequested -> "Windows is unavailable. Check startup and sign-in."
                    else -> "Still unreachable. Check Wi-Fi or Tailscale."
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

// Only the confirmed mapping is fixed. Recheck every veto before each relay command.
internal class PanelRestart(
    private val confirmed: Map<String, String>,
    private val current: () -> Boolean,
    private val mapping: () -> Map<String, String>,
    private val vpn: () -> Boolean,
    private val systems: () -> Map<Role, Access>,
    private val grace: () -> Boolean
) {
    suspend fun run(room: String, fresh: Snapshot, read: suspend () -> Snapshot, markBoot: () -> Unit,
                    switch: suspend (Map<String, String>, String, Boolean) -> Unit,
                    pause: suspend (Long) -> Unit) = restartOutlet(room, fresh, authorized = {
        current() && confirmed == mapping() && vpn() && systems().bothSystemsConfigured() && !grace()
    }, read = read, switch = { on ->
        if (on) markBoot()
        switch(confirmed, room, on)
    }, pause = pause)
}
