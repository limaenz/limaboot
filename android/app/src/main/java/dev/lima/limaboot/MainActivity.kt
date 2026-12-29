package dev.lima.limaboot

import android.app.ActivityOptions
import android.app.Application
import android.graphics.Rect
import android.view.Display
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class Confirmation(val host: Host, val action: String, val title: String, val detail: String, val room: String,
    val createdAt: Long = SystemClock.elapsedRealtime(), val playAfter: Boolean = false) {
    fun current(now: Long) = now - createdAt in 0L until 30_000L
}

class Panel(application: Application) : AndroidViewModel(application) {
    private val vault = Vault(application)
    private val preferences = application.getSharedPreferences("display", 0)
    var hostName by mutableStateOf(preferences.getString("nightjar", "").orEmpty())
        private set
    var gameTitle by mutableStateOf(preferences.getString("gameTitle", "").orEmpty())
        private set
    var notice by mutableStateOf("")
    var config by mutableStateOf(runCatching { vault.load() }.getOrElse {
        notice = "Set up your connections again."
        emptyMap()
    })
        private set
    internal val outlets = Outlets(vault)
    internal var linked by mutableStateOf(runCatching { outlets.linked() }.getOrDefault(false))
        private set
    internal var ids by mutableStateOf(runCatching { outlets.mapping() }.getOrDefault(emptyMap()))
        private set
    internal var energy by mutableStateOf(emptyMap<String, EnergyWindow>())
        private set

    var offerVpn by mutableStateOf(false)
        private set

    private fun vpnMissing(): Boolean {
        val app = getApplication<Application>()
        val network = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = network.getNetworkCapabilities(network.activeNetwork) ?: return false
        return !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            connectIntent().resolveActivity(app.packageManager) != null
    }

    fun connectIntent() = Intent("com.tailscale.ipn.CONNECT_VPN").setPackage("com.tailscale.ipn")

    fun reloadLink() {
        linked = outlets.linked()
        ids = outlets.mapping()
        energy = emptyMap()
        state = Snapshot()
        dismissReview()
    }

    private suspend fun read(probeStream: Boolean = false, pcOnly: Boolean = false,
                             onHost: (Host) -> Unit = {}): Snapshot {
        val mapping = ids
        val result = if (pcOnly) Station.read(config - Role.PLUGS, probeStream = probeStream)
            else Station.read(config, if (mapping.isEmpty()) null else ({ outlets.read(mapping) }), probeStream, onHost)
        offerVpn = result.pc == null && !result.conflict && config.keys.any { it != Role.PLUGS } && vpnMissing()
        if (pcOnly) return result
        energy = result.hub?.takeIf { it.direct }?.plugs.orEmpty().mapNotNull { (room, plug) ->
            val sample = plug.watts?.takeIf { plug.relay == "on" } ?: return@mapNotNull null
            room to (energy[room]?.next(result.checkedAt, sample)
                ?: EnergyWindow(result.checkedAt, result.checkedAt, sample))
        }.toMap()
        return result
    }

    var state by mutableStateOf(Snapshot())
        private set
    var busy by mutableStateOf(false)
        private set
    var waiting by mutableStateOf(false)
        private set
    var launchDesktop by mutableStateOf(false)
        private set
    var shutdownReview by mutableStateOf<ShutdownReview?>(null)
        private set

    fun dismissReview() {
        shutdownReview = null
    }

    var confirmation by mutableStateOf<Confirmation?>(null)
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
        if ((config.isEmpty() && ids.isEmpty()) || busy || waiting || confirmation != null || backgroundRead?.isActive == true) return
        backgroundRead = viewModelScope.launch {
            val result = read()
            if (confirmation == null) {
                state = result
                if (result.pc != null && notice.startsWith("Still unreachable")) notice = ""
            }
        }
    }

    fun save(values: Map<Role, Access>, host: String, title: String): Boolean {
        if (busy || waiting) return false
        leaveDashboard()
        if (runCatching { vault.save(values) }.isFailure) return false
        hostName = host.trim()
        gameTitle = title.trim()
        preferences.edit {
            putString("nightjar", hostName)
            putString("gameTitle", gameTitle)
        }
        config = values.filterValues { it.url.isNotEmpty() }
        state = Snapshot()
        dismissReview()
        refresh()
        return true
    }

    fun refresh() {
        if (busy || waiting || confirmation != null) return
        backgroundRead?.cancel()
        busy = true
        viewModelScope.launch {
            try {
                val seen = mutableListOf<Host>()
                state = read { host ->
                    seen.add(host.copy(actions = emptySet()))
                    // Keep the last timestamped reading visible while the other OS times out.
                    state = Snapshot(seen + listOfNotNull(state.hub), checkedAt = state.checkedAt)
                }
                notice = ""
            } finally {
                busy = false
            }
        }
    }

    fun confirm(item: Confirmation) {
        if (confirmation !== item) return
        confirmation = null
        val startSession = session
        if (busy || waiting) return
        backgroundRead?.cancel()
        busy = true
        viewModelScope.launch {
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
                if (target == null) {
                    notice = "Status changed. Check your PC."
                    return@launch
                }
                if (item.action == "shutdown") shutdownReview = fresh.shutdownReview(false)
                if (target.direct) {
                    val mapping = ids
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        outlets.switch(mapping, item.room, item.action == "power_on")
                    }
                    delay(1200)
                    state = read()
                    if (item.action == "disconnect") {
                        if (state.hub?.plugs?.get(item.room)?.relay == "off") dismissReview()
                        else notice = "Outlet change unconfirmed."
                        return@launch
                    }
                } else Station.send(config.getValue(target.role), target, item.action, item.room)
                notice = "Request accepted. Waiting for an update."
                if (item.action == "shutdown") {
                    shutdownReview = fresh.shutdownReview(true)
                    delay(2500)
                    state = read()
                    notice = ""
                } else {
                    val goal = when (item.host.role) {
                        Role.FEDORA -> Role.WINDOWS
                        Role.WINDOWS -> Role.FEDORA
                        Role.PLUGS -> null
                    }
                    val targetRole = goal ?: Role.WINDOWS
                    if (session != startSession) return@launch
                    if (targetRole in config) watch(targetRole, item.playAfter)
                    else notice = "Request accepted. Connect the " + targetRole.title + " service to track startup."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = "Request unconfirmed. Refresh before trying again."
                state = read()
            } finally {
                busy = false
            }
        }
    }

    var pendingGoal by mutableStateOf<Role?>(null)
        private set
    var playRequested by mutableStateOf(false)
        private set

    fun stopSession(instance: String?) {
        if (busy || waiting) return
        backgroundRead?.cancel()
        val token = session
        busy = true
        notice = "Checking Windows…"
        viewModelScope.launch {
            try {
                val fresh = read(pcOnly = true)
                state = fresh
                val host = fresh.sessionShutdown(instance)
                if (token != session || host == null) {
                    notice = "Session ended. Windows could not be verified. No shutdown sent."
                    return@launch
                }
                Station.send(config.getValue(Role.WINDOWS), host, "shutdown", "")
                notice = "Windows accepted shutdown. Outlet left on."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = "Shutdown unconfirmed. Outlet left on."
            } finally {
                busy = false
            }
        }
    }

    fun queuePlay() {
        if (waiting && pendingGoal == Role.WINDOWS) playRequested = true
    }

    fun watch(goal: Role? = null, play: Boolean = false) {
        if (waiting || config.keys.none { it != Role.PLUGS }) {
            if (!waiting) notice = "Connect a PC to monitor startup."
            return
        }
        backgroundRead?.cancel()
        pendingGoal = goal
        playRequested = play && goal == Role.WINDOWS
        waiting = true
        launchDesktop = false
        notice = ""
        monitor = viewModelScope.launch {
            try {
                val reached = kotlinx.coroutines.withTimeoutOrNull(240_000) {
                    while (true) {
                        val checkingStream = playRequested
                        val result = read(probeStream = checkingStream, pcOnly = checkingStream)
                        if (checkingStream != playRequested) continue
                        state = result
                        val pc = result.pc
                        if (pc != null && (goal == null || pc.role == goal) && (!playRequested || result.readyForDesktop())) {
                            notice = ""
                            desktopDeadline = SystemClock.elapsedRealtime() + 15_000
                            launchDesktop = playRequested
                            return@withTimeoutOrNull true
                        }
                        delay(6000)
                    }
                }
                if (reached == null) notice = "Still unreachable. Check Wi-Fi or Tailscale."
            } finally {
                pendingGoal = null
                playRequested = false
                waiting = false
            }
        }
    }

    fun stopWatching() {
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

class MainActivity : ComponentActivity() {
    private val panel by viewModels<Panel>()
    private var foreground by mutableStateOf(false)
    private var settings by mutableStateOf(false)

    private val gaming by lazy { Gaming(this) }
    private var inGame by mutableStateOf(false)
    private var needsCleanup by mutableStateOf(false)
    private var controls by mutableStateOf(false)
    private var console by mutableStateOf(false)

    private var stopping by mutableStateOf(false)
    private var launchDisplay: Int? = null
    private var dockRequested by mutableStateOf(false)

    private data class PlayRequest(val library: Boolean, val desktop: Boolean, val withoutSilence: Boolean)
    private var pendingPlay by mutableStateOf<PlayRequest?>(null)
    private var requestingAccess = false

    private fun enableUpdates() {
        if (packageManager.canRequestPackageInstalls()) {
            Installer.resume(this, setup = !managesClient())
            return
        }
        requestingAccess = true
        if (runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.fromParts("package", packageName, null)))
        }.isFailure) requestingAccess = false
    }

    private var fullscreenDisplay: Int? = null
    private var windowed by mutableStateOf(false)
    private var fullscreenHint by mutableStateOf(false)

    override fun onMultiWindowModeChanged(inMultiWindow: Boolean, config: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(inMultiWindow, config)
        windowed = inMultiWindow
        fullscreenHint = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !foreground || isFinishing || android.os.Build.VERSION.SDK_INT < 34) return
        windowed = isInMultiWindowMode
        val id = window.decorView.dockDisplay()
        if (id == null) {
            fullscreenDisplay = null
            return
        }
        if (fullscreenDisplay == id || !isInMultiWindowMode) return
        fullscreenDisplay = id
        // Request once per display. Respect a subsequent manual window resize.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            val transparent = android.view.WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
            window.insetsController?.setSystemBarsAppearance(transparent, transparent or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS)
        }
        enterFullscreen(false)
    }

    private fun enterFullscreen(interactive: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 34 || !foreground || !hasWindowFocus() ||
            window.decorView.dockDisplay() == null || !isInMultiWindowMode) return
        runCatching {
            requestFullscreenMode(FULLSCREEN_MODE_REQUEST_ENTER, object : android.os.OutcomeReceiver<Void?, Throwable> {
                override fun onResult(result: Void?) {
                    if (interactive) window.decorView.postDelayed({
                        if (!isDestroyed) fullscreenHint = isInMultiWindowMode
                    }, 600)
                }
                override fun onError(error: Throwable) {
                    if (interactive) runOnUiThread { fullscreenHint = isInMultiWindowMode }
                }
            })
        }.onFailure { if (interactive) fullscreenHint = true }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        foreground = true
        syncGaming()
        if (!settings && !console && !gaming.pending && pendingPlay == null) panel.refresh()
        if (!gaming.pending && !Installer.running) {
            if (requestingAccess && packageManager.canRequestPackageInstalls()) enableUpdates()
            else if (!settings && !console) Installer.resume(this)
        }
        requestingAccess = false
    }

    override fun onPause() {
        stopping = false
        dockRequested = false
        Installer.pause()
        if (!Installer.committed) pendingPlay = null
        foreground = false
        panel.leaveDashboard()
        super.onPause()
    }

    private fun syncGaming() {
        inGame = gaming.reconcile()
        needsCleanup = !inGame && gaming.pending
        if (gaming.pending) {
            console = true
            if (needsCleanup) panel.notice = "Restore Do Not Disturb access to finish cleanup."
        }
    }

    private fun toggleGaming(library: Boolean = false, desktop: Boolean = false) {
        dockRequested = false
        if (!foreground) return
        if (Installer.running && !gaming.pending) {
            pendingPlay = PlayRequest(library, desktop, withoutSilence = false)
            return
        }
        console = true
        panel.leaveDashboard()
        panel.notice = ""
        if (!gaming.supported) return play(library, desktop = desktop)
        if (!gaming.allowed) {
            val intent = Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            if (runCatching { startActivity(intent) }.isFailure)
                panel.notice = "Allow Do Not Disturb access in Android settings."
            return
        }
        if (gaming.pending) {
            val ended = gaming.stop()
            syncGaming()
            if (ended) {
                console = false
                panel.refresh()
            }
            return
        }
        if (!gaming.start(panel.state.pc?.takeIf { it.role == Role.WINDOWS && !library }?.instance)) {
            syncGaming()
            panel.notice = "Could not enable gaming. Check Do Not Disturb access."
            return
        }
        inGame = true
        play(library, desktop = desktop)
    }

    private fun displayOptions(screen: Display): ActivityOptions {
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(screen.displayId)
        if (screen.displayId != Display.DEFAULT_DISPLAY) {
            options.launchBounds = if (android.os.Build.VERSION.SDK_INT >= 30) {
                val ui = if (window.decorView.display?.displayId == screen.displayId) this
                    else createDisplayContext(screen).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null)
                ui.getSystemService(WindowManager::class.java)
                    ?.maximumWindowMetrics?.bounds ?: Rect()
            } else Rect()
        }
        return options
    }

    private fun moveToMonitor(id: Int) {
        val target = window.decorView.availableMonitor()
        if (!foreground || target == null || target.displayId != id || gaming.pending ||
            panel.busy || panel.waiting || Installer.running) {
            panel.notice = "Display unavailable. Try again."
            return
        }
        if (!openDashboard(target)) panel.notice = "Open limaboot on the connected display."
    }

    private fun openDashboard(target: Display): Boolean =
        runCatching {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            startActivity(intent, displayOptions(target).toBundle())
            finishAndRemoveTask()
        }.isSuccess

    private fun play(library: Boolean = false, resume: Boolean = false, desktop: Boolean = false) {
        if (!foreground) return
        if (Installer.running) {
            pendingPlay = PlayRequest(library, desktop, withoutSilence = true)
            return
        }
        val client = NIGHTJAR_PACKAGE
        val target = streamTarget(panel.hostName, if (desktop) "Desktop" else panel.gameTitle, library)
        val screen = window.decorView.display
        if (screen == null) {
            gaming.stop()
            syncGaming()
            panel.notice = "Display disconnected. Reconnect and try again."
            return
        }
        fun launch(intent: Intent?) = intent != null && runCatching {
            startActivity(intent, displayOptions(screen).toBundle())
        }.isSuccess
        panel.notice = ""
        if (!resume && target != null && launch(Intent(Intent.ACTION_VIEW).apply {
            setClassName(client, "com.limelight.ShortcutTrampoline")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("Name", target.host)
            if (target.libraryOnly) putExtra("LibraryOnly", true)
            else putExtra("AppName", target.app)
        })) return
        if (!launch(packageManager.getLaunchIntentForPackage(client))) {
            gaming.stop()
            syncGaming()
            panel.notice = "Nightjar is unavailable in this Android profile."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Route only a fresh launcher entry. Returning from Nightjar or editing settings
        // must never move a session to a newly connected display.
        if (android.os.Build.VERSION.SDK_INT >= 30 && display?.displayId == Display.DEFAULT_DISPLAY &&
            savedInstanceState == null && intent.action == Intent.ACTION_MAIN && isTaskRoot) {
            val manager = getSystemService(android.hardware.display.DisplayManager::class.java)
            val monitor = manager?.getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
                ?.singleOrNull { it.dockId() != null }
            if (monitor != null) {
                if (shouldMoveToTv(panel.hostName, !gaming.pending && !Installer.running && Role.WINDOWS in panel.config) &&
                    openDashboard(monitor)) return
            }
        }
        // DeX can ignore manifest sizing. Retry only a fresh launcher entry.
        // The explicit dashboard intent has no MAIN action and cannot recurse.
        if (android.os.Build.VERSION.SDK_INT >= 30 && savedInstanceState == null &&
            intent.action == Intent.ACTION_MAIN && isTaskRoot && !gaming.pending) {
            val screen = display
            if (screen?.dockId() != null && windowManager.currentWindowMetrics.bounds !=
                windowManager.maximumWindowMetrics.bounds && openDashboard(screen)) return
        }
        enableEdgeToEdge()
        runCatching { scheduleChecks() }
        setContent {
            MaterialTheme(colorScheme = stationColors) {
                Surface(color = stationColors.background, modifier = Modifier.fillMaxSize()) {
                    val focused = LocalWindowInfo.current.isWindowFocused
                    LaunchedEffect(foreground, settings, console, focused) {
                        if (foreground && focused && !settings && !console) {
                            while (true) {
                                delay(15_000)
                                panel.refreshLive()
                            }
                        }
                    }
                    val pads = if (foreground) controllerCount() else 0
                    val configuration = LocalConfiguration.current
                    val displayId = if (foreground) currentDock(window.decorView) else null
                    val external = displayId != null && focused
                    val monitor = if (foreground && displayId == null) currentDock(window.decorView, monitor = true) else null
                    LaunchedEffect(monitor, focused, panel.busy, Installer.running) {
                        if (monitor != null && focused && !settings && !controls && !console &&
                            panel.confirmation == null && panel.shutdownReview == null &&
                            shouldMoveToTv(panel.hostName, !gaming.pending && !Installer.running &&
                                Role.WINDOWS in panel.config && !panel.busy && !panel.waiting)) {
                            moveToMonitor(monitor)
                        }
                    }
                    val eligible = foreground && external && !settings && !console &&
                        panel.shutdownReview == null && Role.WINDOWS in panel.config && !gaming.pending
                    fun sameDock() = eligible && launchDisplay != null && launchDisplay == displayId &&
                        window.decorView.hasWindowFocus() && window.decorView.dockDisplay() == launchDisplay
                    LaunchedEffect(eligible, displayId, dockRequested, panel.busy, panel.waiting, panel.confirmation) {
                        if (dockRequested && panel.confirmation == null && !panel.busy &&
                            (!sameDock() || (!panel.launchDesktop && !panel.waiting))) {
                            dockRequested = false
                            if (panel.waiting || panel.launchDesktop) panel.leaveDashboard()
                        }
                    }
                    LaunchedEffect(foreground, Installer.approval) {
                        val request = Installer.approval
                        if (foreground && request != null) {
                            if (runCatching { startActivity(request) }.isFailure) Installer.failedApproval(this@MainActivity)
                            Installer.approval = null
                        }
                    }
                    LaunchedEffect(panel.confirmation, settings) {
                        if (settings || panel.confirmation != null) pendingPlay = null
                    }
                    LaunchedEffect(eligible, displayId, pendingPlay, Installer.committed) {
                        if (pendingPlay?.desktop == true && !Installer.committed && !sameDock()) pendingPlay = null
                    }
                    LaunchedEffect(foreground, Installer.running, pendingPlay) {
                        val next = pendingPlay
                        if (foreground && !Installer.running && next != null) {
                            pendingPlay = null
                            if ((!next.desktop || sameDock()) && !settings && panel.confirmation == null &&
                                panel.shutdownReview == null && !panel.busy && !panel.waiting) {
                                if (next.desktop && !panel.desktopStillReady()) {
                                    // Recheck Rubylight only if the prior probe expired.
                                    dockRequested = true
                                    panel.watch(Role.WINDOWS, play = true)
                                } else if (next.withoutSilence) play(next.library)
                                else toggleGaming(next.library, next.desktop)
                            }
                        }
                    }
                    LaunchedEffect(foreground, panel.launchDesktop) {
                        if (foreground && panel.launchDesktop && panel.consumeDesktop()) {
                            val fromDock = dockRequested
                            dockRequested = false
                            if (!fromDock || sameDock()) toggleGaming(desktop = fromDock)
                        }
                    }
                    LaunchedEffect(foreground, inGame) {
                        if (foreground && inGame) {
                            delay(gaming.remaining())
                            syncGaming()
                        }
                    }
                    val close = { settings = false; panel.refresh() }
                    DisposableEffect(settings) {
                        if (settings) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                    }
                    BackHandler(settings, close)
                    val tv = displayId != null && configuration.orientation ==
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    if (tv && !console) Immersive(window)
                    BackHandler(tv && controls && !settings && !console && panel.confirmation == null &&
                        !panel.waiting && !panel.busy && panel.shutdownReview == null) { controls = false }
                    if (settings) Connections(panel, close, ::enableUpdates)
                    else if ((dockRequested && panel.confirmation == null) || pendingPlay?.desktop == true)
                        Preparing(pads, panel.hostName, when {
                            panel.busy -> "Verifying power request…"
                            pendingPlay != null -> "Preparing Nightjar…"
                            panel.state.pc?.role == Role.WINDOWS -> "Checking Rubylight…"
                            else -> "Waiting for Windows…"
                        }) {
                        dockRequested = false
                        pendingPlay = null
                        panel.leaveDashboard()
                    }
                    else if (console) Console(window, panel, pads, foreground, gaming.supported, gaming.allowed,
                        inGame, needsCleanup, gaming.instance != null, { toggleGaming() }, ::moveToMonitor,
                        { if (inGame && gaming.instance != null) stopping = true else toggleGaming(it) }, { play(it, resume = inGame) }) {
                        if (gaming.pending) moveTaskToBack(true)
                        else {
                            pendingPlay = null
                            console = false
                            panel.refresh()
                        }
                    } else if (tv && !controls && !panel.waiting && panel.shutdownReview == null) {
                        TvHome(panel, pads, windowed && android.os.Build.VERSION.SDK_INT >= 34,
                            fullscreenHint, { enterFullscreen(true) }, { controls = true }) { request ->
                            if (request?.playAfter == true || request == null) {
                                launchDisplay = displayId
                                dockRequested = true
                            }
                            if (request != null) panel.confirmation = request
                            else panel.watch(Role.WINDOWS, play = true)
                        }
                    } else Dashboard(panel, { pendingPlay = null; panel.leaveDashboard(); settings = true }, { toggleGaming() }) {
                        pendingPlay = null
                        panel.leaveDashboard()
                        panel.notice = ""
                        console = true
                    }
                    ConfirmAction(panel)
                    if (stopping && inGame) AlertDialog(
                        onDismissRequest = { stopping = false },
                        title = { Text("Stop gaming and shut down Windows?") },
                        text = { Text("Save your game first. The outlet will stay on.") },
                        confirmButton = { Button({
                            stopping = false
                            val instance = gaming.instance
                            if (gaming.stop()) {
                                syncGaming()
                                console = false
                                controls = false
                                panel.stopSession(instance)
                            } else syncGaming()
                        }) { Text("Shut down") } },
                        dismissButton = { TextButton({ stopping = false }) { Text("Cancel") } })
                }
            }
        }
    }
}
