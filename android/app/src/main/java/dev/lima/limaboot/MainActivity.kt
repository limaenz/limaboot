package dev.lima.limaboot

import android.app.ActivityOptions
import android.view.Display
import androidx.compose.ui.platform.LocalWindowInfo
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val panel by viewModels<Panel>()
    private var foreground by mutableStateOf(false)
    private var settings by mutableStateOf(false)

    private val gaming by lazy { Gaming(this) }
    private val flow = ConsoleSession()
    private val inGame get() = flow.active
    private val needsCleanup get() = flow.cleanup
    private val console get() = inGame || needsCleanup
    private val reconnect get() = flow.attempt?.takeIf { it.resume }
    private val stopping get() = flow.phase == Phase.STOPPING
    private val dockRequested get() = flow.phase == Phase.PREPARING
    private val pendingPlay get() = flow.phase == Phase.UPDATING
    private val launchDisplay get() = flow.attempt?.display
    private var sessionMessage by mutableStateOf("")
    private var promptDisplay: Int? = null
    private var lastTarget: Int? = null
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

    private fun holdingBoot() = flow.holdingBoot(window.decorView.dockDisplay(),
        panel.waiting, panel.launchDesktop, panel.confirmation != null)

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        foreground = true
        if (holdingBoot()) return
        syncGaming()
        if (flow.returned) {
            SessionReport.record(this, Milestone.RETURNED)
            // A window recreated during the game has no display until it is attached.
            window.decorView.post {
                if (foreground && placing?.isActive != true)
                    window.decorView.dockDisplay()?.let { followPlayer(it, launched = false) }
            }
        }
        if (!settings && !console && !gaming.pending && !pendingPlay) panel.refresh()
        if (!gaming.pending && !Installer.running) {
            if (requestingAccess && packageManager.canRequestPackageInstalls()) enableUpdates()
            else if (!settings && !console && window.decorView.dockDisplay() != null) Installer.resume(this)
        }
        requestingAccess = false
    }

    override fun onPause() {
        foreground = false
        Installer.pause()
        if (!holdingBoot()) {
            flow.pause()
            panel.leaveDashboard()
        }
        super.onPause()
    }

    override fun onStop() {
        if (placing?.isActive != true) flow.hide()
        // A visible but unfocused DeX window may keep checking. A hidden task cannot.
        if (flow.cancelOnStop) {
            flow.pause()
            panel.leaveDashboard()
        }
        super.onStop()
    }

    private fun syncGaming() {
        val live = gaming.reconcile()
        flow.sync(live, gaming.pending)
        if (needsCleanup) panel.notice = "Restore Do Not Disturb access to finish cleanup."
    }

    private fun validDock() = canHandoff(launchDisplay, window.decorView.dockDisplay(),
        gaming.supported,
        foreground, hasWindowFocus())

    private fun restorePhone() {
        if (!gaming.allowed) {
            requestSilenceAccess()
            return
        }
        gaming.stop()
        syncGaming()
        if (!gaming.pending) {
            SessionReport.record(this, Milestone.END)
            panel.refresh()
        }
    }

    private fun requestSilenceAccess() {
        if (runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }.isFailure) panel.notice = "Allow Do Not Disturb access in Settings."
    }

    private fun startDesktop() {
        val ticket = flow.attempt ?: return
        if (!validDock() || gaming.pending || !panel.desktopStillReady()) {
            flow.pause()
            return
        }
        if (Installer.running) {
            flow.updating()
            return
        }
        desktopProblem(panel.hostName)?.let {
            flow.pause()
            panel.notice = it
            return
        }
        panel.leaveDashboard()
        if (!gaming.allowed) {
            flow.pause()
            return requestSilenceAccess()
        }
        if (!gaming.start(panel.state.pc?.instance)) {
            syncGaming()
            panel.notice = "Check Do Not Disturb access."
            return
        }
        launchClient(ticket)
    }

    private fun displayOptions(screen: Display) =
        ActivityOptions.makeBasic().setLaunchDisplayId(screen.displayId).toBundle()

    private fun moveToMonitor(id: Int) {
        val target = window.decorView.availableMonitor()
        if (!foreground || target == null || target.displayId != id || needsCleanup || stopping ||
            panel.busy || panel.waiting || Installer.running) {
            panel.notice = "Display unavailable. Try again."
            return
        }
        lastTarget = id
        if (!openDashboard(target)) panel.notice = "Open limaboot on the connected display."
    }

    private fun openDashboard(target: Display): Boolean =
        runCatching {
            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra("target", target.displayId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            startActivity(intent, displayOptions(target))
            finishAndRemoveTask()
        }.isSuccess

    private fun launchClient(ticket: Attempt) {
        val screen = window.decorView.display
        val launched = validDock() && screen != null && desktopProblem(panel.hostName) == null &&
            flow.consume(ticket, screen.displayId) && runCatching {
                sessionMessage = ""
                startActivity(desktopIntent(panel.hostName), displayOptions(screen))
            }.isSuccess
        if (launched) {
            flow.sync(true, true)
            SessionReport.record(this, Milestone.REQUESTED)
            followPlayer(ticket.display, launched = true)
        } else {
            if (!ticket.resume) gaming.stop()
            syncGaming()
            if (ticket.resume) sessionMessage = "Check the connected display and Nightjar."
            else panel.notice = "Check the connected display and Nightjar."
        }
    }

    private var placing: Job? = null
    private var filling: Job? = null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) leaveWindow()
    }

    // DeX can also change the window mode while limaboot keeps the focus.
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (isInMultiWindowMode) leaveWindow()
    }

    private fun leaveWindow() {
        if (filling?.isActive == true || window.decorView.dockDisplay() == null ||
            !isInMultiWindowMode || !canFillDisplay()) return
        filling = lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                fillOwnDisplay(taskId, { foreground && isInMultiWindowMode }, ::dumpsys) { delay(it) }
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    /**
     * Resuming does not cancel this. DeX resumes the dashboard while the player opens in front of it.
     * After a lost connection Nightjar closes the player and opens another one, again in a small window.
     */
    private fun followPlayer(display: Int, launched: Boolean) {
        placing?.cancel()
        if (!canFillDisplay()) return
        placing = lifecycleScope.launch(Dispatchers.IO) {
            var reads = if (launched) LAUNCH_READS else RETURN_READS
            var opened = false
            var player: PlayerWindow?
            do {
                player = checked { fillDisplay(display, taskId, reads, ::dumpsys) { delay(it) } }
                val event = when {
                    player == null -> Milestone.MISSED.takeIf { launched && !opened }
                    player.fullscreen -> if (launched && !opened) Milestone.FILLED else Milestone.REOPENED
                    else -> Milestone.WINDOWED
                }
                if (event != null) SessionReport.record(applicationContext, event)
                if (player?.fullscreen != true) break
                opened = true
                reads = RETURN_READS
                val settled = checked { settle(display, taskId, ::dumpsys) { delay(it) } }
                if (settled == Settled.BURIED) keepReturn(display, player.task)
            } while (settled == Settled.CHANGED)
            withContext(Dispatchers.Main) {
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) flow.hide()
                else if (opened && player == null && inGame) SessionReport.record(applicationContext, Milestone.RETURNED)
            }
        }
    }

    private suspend fun <T> checked(block: suspend () -> T): T? =
        runCatching { block() }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    // Leaving the game must show limaboot, not the DeX home screen.
    private suspend fun keepReturn(display: Int, player: Int) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        // Finish even if this activity closes, or limaboot could stay in front and invisible.
        withContext(NonCancellable) {
            val ordered = try {
                withContext(Dispatchers.Main) {
                    setTranslucent(true)
                    window.decorView.alpha = 0f
                }
                runCatching { uncoverReturn(display, taskId, player, ::dumpsys) { delay(it) } }.getOrDefault(false)
            } finally {
                withContext(Dispatchers.Main) {
                    window.decorView.alpha = 1f
                    setTranslucent(false)
                }
            }
            SessionReport.record(applicationContext, if (ordered) Milestone.ORDERED else Milestone.BURIED)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastTarget = intent.getIntExtra("target", -1).takeIf { it > 0 }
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
        enableEdgeToEdge()
        runCatching { scheduleChecks() }
        setContent {
            MaterialTheme(colorScheme = stationColors) {
                val displayId = currentDock(window.decorView)
                val tv = displayId != null && gaming.supported
                val navigation = if (displayId != null) Modifier.padBack {
                    onBackPressedDispatcher.onBackPressed()
                } else Modifier
                Surface(color = stationColors.background, modifier = Modifier.fillMaxSize().then(navigation)) { TvScale(tv) {
                    val focused = LocalWindowInfo.current.isWindowFocused
                    LaunchedEffect(foreground, settings, console, focused) {
                        if (foreground && focused && !settings && !console) {
                            while (true) {
                                delay(15_000)
                                panel.refreshLive()
                            }
                        }
                    }
                    val vpn = vpnState()
                    LaunchedEffect(vpn) {
                        // The first value is the one that the opening read already used.
                        if (vpn != null && foreground && !settings && !console) panel.refreshLive()
                    }
                    val pads = if (tv) controllerCount() else 0
                    val external = tv && focused
                    val monitor = if (foreground && displayId == null) currentDock(window.decorView, monitor = true) else null
                    LaunchedEffect(monitor, focused, panel.busy, panel.waiting, Installer.running, settings, console) {
                        if (monitor != null && focused && !settings && !needsCleanup && !stopping &&
                            monitor != lastTarget &&
                            panel.confirmation == null && panel.shutdownReview == null &&
                            shouldMoveToTv(panel.hostName, !Installer.running &&
                                Role.WINDOWS in panel.config && !panel.busy && !panel.waiting)) {
                            moveToMonitor(monitor)
                        }
                    }
                    val eligible = foreground && external && !settings && !console &&
                        panel.shutdownReview == null && Role.WINDOWS in panel.config && !gaming.pending
                    fun sameDock() = eligible && launchDisplay != null && launchDisplay == displayId &&
                        window.decorView.hasWindowFocus() && window.decorView.dockDisplay() == launchDisplay
                    LaunchedEffect(foreground, Installer.approval) {
                        val request = Installer.approval
                        if (foreground && request != null) {
                            if (runCatching { startActivity(request) }.isFailure) Installer.failedApproval(this@MainActivity)
                            Installer.approval = null
                        }
                    }
                    // A single effect owns both cancellation and launch. Never consume readiness
                    // until the watcher has finished publishing the matching snapshot.
                    LaunchedEffect(flow.attempt, flow.phase, displayId, eligible, panel.confirmation,
                        panel.busy, panel.waiting, panel.launchDesktop, Installer.running, Installer.committed) {
                        if (!dockRequested && !pendingPlay) return@LaunchedEffect
                        val decision = bootDecision(
                            tv && launchDisplay == displayId, sameDock(), panel.desktopStillReady(),
                            panel.busy || panel.waiting || panel.confirmation != null,
                            panel.launchDesktop || pendingPlay, Installer.running || Installer.committed)
                        when (decision) {
                            Handoff.HOLD -> Unit
                            Handoff.CANCEL -> {
                                val lost = !tv || launchDisplay != displayId
                                flow.pause()
                                panel.leaveDashboard()
                                if (lost) panel.notice = "Display disconnected. Check the PC before retrying."
                            }
                            Handoff.CHECK -> {
                                flow.retry()
                                panel.watch(Role.WINDOWS, play = true)
                            }
                            Handoff.LAUNCH -> {
                                if (panel.consumeDesktop()) {
                                    SessionReport.record(this@MainActivity, Milestone.READY)
                                    startDesktop()
                                } else {
                                    flow.retry()
                                    panel.watch(Role.WINDOWS, play = true)
                                }
                            }
                        }
                    }
                    LaunchedEffect(foreground, inGame) {
                        if (foreground && inGame) {
                            delay(gaming.remaining())
                            syncGaming()
                        }
                    }
                    LaunchedEffect(reconnect, displayId, focused, foreground, inGame) {
                        val target = reconnect ?: return@LaunchedEffect
                        val instance = gaming.instance
                        if (target.display != displayId || !foreground || !focused || !inGame || !validDock()) {
                            flow.pause()
                            return@LaunchedEffect
                        }
                        val ready = kotlinx.coroutines.withTimeoutOrNull(15_000) {
                            panel.checkDesktop(instance)
                        } == true
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        if (reconnect != target) return@LaunchedEffect
                        if (ready && validDock() && gaming.instance == instance && gaming.reconcile()) {
                            launchClient(target)
                        } else {
                            syncGaming()
                            sessionMessage = "Could not verify this Windows session. Check the PC and connection."
                        }
                    }
                    val close = { settings = false; panel.refresh() }
                    DisposableEffect(settings) {
                        if (settings) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                    }
                    BackHandler(settings, close)
                    if (tv) Immersive(window)
                    if (settings) Connections(panel, close, ::enableUpdates)
                    else if ((dockRequested && panel.confirmation == null) || pendingPlay) {
                        val (stage, detail) = when {
                            panel.busy -> (panel.progress() ?: "Checking the request") to panel.progressDetail()
                            panel.launchDesktop && !focused -> "Windows is ready" to "Select this window to continue."
                            pendingPlay -> "Preparing Nightjar" to null
                            panel.state.pc?.role == Role.WINDOWS -> "Checking Rubylight" to
                                "${panel.hostName} is on. Desktop opens when streaming is ready."
                            panel.state.pc != null -> "Restarting into Windows" to waitingFor(panel.watchStarted)
                            else -> "Starting Windows 11" to waitingFor(panel.watchStarted)
                        }
                        Preparing(panel, pads, stage, detail, manual = tv && !canFillDisplay(), tv = tv) {
                            flow.pause()
                            panel.leaveDashboard()
                        }
                    } else if (reconnect != null) {
                        Preparing(panel, pads, "Checking Desktop", panel.hostName, tv = tv) { flow.pause() }
                    } else if (console) {
                        BackHandler { moveTaskToBack(true) }
                        SessionControls(pads, tv && gaming.instance != null, gaming.instance != null, needsCleanup,
                            {
                                if (inGame && gaming.instance != null) {
                                    promptDisplay = displayId
                                    flow.stopPrompt(true)
                                } else restorePhone()
                            },
                            ::restorePhone, message = sessionMessage, tv = tv) {
                            if (reconnect == null && focused && tv) {
                                val problem = desktopProblem(panel.hostName)
                                if (problem == null) {
                                    flow.begin(displayId, resume = true)
                                    SessionReport.record(this@MainActivity, Milestone.RESUME)
                                } else sessionMessage = problem
                            }
                        }
                    } else Dashboard(panel, tv, pads, {
                        panel.leaveDashboard()
                        settings = true
                    }) { request ->
                        if (eligible && window.decorView.dockDisplay() == displayId && hasWindowFocus()) {
                            if (panel.busy || panel.waiting || flow.phase != Phase.IDLE || panel.confirmation != null) return@Dashboard
                            val problem = desktopProblem(panel.hostName)
                            if (!gaming.allowed) requestSilenceAccess()
                            else if (Installer.committed) panel.notice = "Finish the Nightjar update first."
                            else if (problem != null) panel.notice = problem
                            else if (flow.begin(displayId) != null) {
                                if (Installer.running) Installer.pause()
                                SessionReport.record(this@MainActivity, Milestone.START)
                                if (request != null) panel.confirmation = request
                                else panel.watch(Role.WINDOWS, play = true)
                            }
                        }
                    }
                    ConfirmAction(panel)
                    LaunchedEffect(stopping, displayId) {
                        if (stopping) {
                            if (promptDisplay == displayId) delay(30_000)
                            flow.stopPrompt(false)
                        }
                    }
                    if (stopping && inGame) ConfirmDialog(
                        "Stop gaming and shut down Windows?",
                        "Save your game first. The outlet will stay on.", "Shut down", { flow.stopPrompt(false) }) {
                        if (!stopping || promptDisplay != window.decorView.dockDisplay()) return@ConfirmDialog
                        flow.stopPrompt(false)
                        val instance = gaming.instance
                        if (gaming.stop()) {
                            syncGaming()
                            SessionReport.record(this@MainActivity, Milestone.END)
                            panel.stopSession(instance)
                        } else syncGaming()
                    }
                } }
            }
        }
    }
}
