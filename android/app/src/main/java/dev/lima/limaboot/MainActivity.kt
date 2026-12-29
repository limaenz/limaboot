package dev.lima.limaboot

import android.app.ActivityOptions
import android.graphics.Rect
import android.view.Display
import androidx.compose.ui.platform.LocalWindowInfo
import android.content.Intent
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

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

    private var fullscreenDisplay: Int? = null
    private var windowed by mutableStateOf(false)
    private var fullscreenHint by mutableStateOf(false)

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        windowed = isInMultiWindowMode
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

    private fun holdingBoot() = (dockRequested || pendingPlay) &&
        (panel.waiting || panel.launchDesktop || pendingPlay) && panel.confirmation == null &&
        launchDisplay != null && launchDisplay == window.decorView.dockDisplay()

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        foreground = true
        if (holdingBoot()) return
        syncGaming()
        if (inGame) SessionReport.record(this, Milestone.RETURNED)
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
        // A visible but unfocused DeX window may keep checking. A hidden task cannot.
        if (dockRequested || pendingPlay) {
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
        if (!desktopAvailable(panel.hostName)) {
            flow.pause()
            panel.notice = "Check the official Nightjar installation."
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
            startActivity(intent, displayOptions(target).toBundle())
            finishAndRemoveTask()
        }.isSuccess

    private fun launchClient(ticket: Attempt) {
        val screen = window.decorView.display
        val launched = validDock() && screen != null && desktopAvailable(panel.hostName) &&
            flow.consume(ticket, screen.displayId) && runCatching {
                sessionMessage = ""
                startActivity(desktopIntent(panel.hostName), displayOptions(screen).toBundle())
            }.isSuccess
        if (launched) {
            flow.sync(true, true)
            SessionReport.record(this, Milestone.REQUESTED)
        } else {
            if (!ticket.resume) gaming.stop()
            syncGaming()
            if (ticket.resume) sessionMessage = "Check the connected display and Nightjar."
            else panel.notice = "Check the connected display and Nightjar."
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
                val displayId = currentDock(window.decorView)
                val navigation = if (displayId != null) Modifier.padBack {
                    onBackPressedDispatcher.onBackPressed()
                } else Modifier
                Surface(color = stationColors.background, modifier = Modifier.fillMaxSize().then(navigation)) {
                    val focused = LocalWindowInfo.current.isWindowFocused
                    LaunchedEffect(foreground, settings, console, focused) {
                        if (foreground && focused && !settings && !console) {
                            while (true) {
                                delay(15_000)
                                panel.refreshLive()
                            }
                        }
                    }
                    val tv = displayId != null && gaming.supported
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
                        Preparing(pads, panel.hostName, when {
                            panel.busy -> panel.notice.ifBlank { "Verifying request…" }
                            panel.launchDesktop && !focused -> "Windows is ready. Select this window to continue."
                            pendingPlay -> "Preparing Nightjar…"
                            panel.state.pc?.role == Role.WINDOWS -> "Checking Rubylight…"
                            else -> "Waiting for Windows…"
                        }) {
                            flow.pause()
                            panel.leaveDashboard()
                        }
                    } else if (reconnect != null) {
                        Preparing(pads, panel.hostName, "Checking Desktop…") { flow.pause() }
                    } else if (console) {
                        BackHandler { moveTaskToBack(true) }
                        SessionControls(pads, tv && gaming.instance != null, gaming.instance != null, needsCleanup,
                            {
                                if (inGame && gaming.instance != null) {
                                    promptDisplay = displayId
                                    flow.stopPrompt(true)
                                } else restorePhone()
                            },
                            ::restorePhone, message = sessionMessage) {
                            if (reconnect == null && focused && tv) {
                                if (desktopAvailable(panel.hostName)) {
                                    flow.begin(displayId, resume = true)
                                    SessionReport.record(this@MainActivity, Milestone.RESUME)
                                } else sessionMessage = "Check the official Nightjar installation."
                            }
                        }
                    } else Dashboard(panel, tv, pads, windowed, fullscreenHint, { enterFullscreen(true) }, {
                        panel.leaveDashboard()
                        settings = true
                    }) { request ->
                        if (eligible && window.decorView.dockDisplay() == displayId && hasWindowFocus()) {
                            if (panel.busy || panel.waiting || flow.phase != Phase.IDLE || panel.confirmation != null) return@Dashboard
                            if (!gaming.allowed) requestSilenceAccess()
                            else if (Installer.committed) panel.notice = "Finish the Nightjar update first."
                            else if (!desktopAvailable(panel.hostName)) panel.notice = "Check the official Nightjar installation."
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
                }
            }
        }
    }
}
