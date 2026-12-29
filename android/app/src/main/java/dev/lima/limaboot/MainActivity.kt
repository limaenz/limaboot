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
    private var inGame by mutableStateOf(false)
    private var needsCleanup by mutableStateOf(false)
    private val console get() = inGame || needsCleanup

    private var reconnect by mutableStateOf<Int?>(null)
    private var sessionMessage by mutableStateOf("")
    private var stopping by mutableStateOf(false)
    private var lastTarget: Int? = null
    private var launchDisplay: Int? = null
    private var dockRequested by mutableStateOf(false)

    private var pendingPlay by mutableStateOf(false)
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

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        foreground = true
        syncGaming()
        if (!settings && !console && !gaming.pending && !pendingPlay) panel.refresh()
        if (!gaming.pending && !Installer.running) {
            if (requestingAccess && packageManager.canRequestPackageInstalls()) enableUpdates()
            else if (!settings && !console && window.decorView.dockDisplay() != null) Installer.resume(this)
        }
        requestingAccess = false
    }

    override fun onPause() {
        reconnect = null
        stopping = false
        dockRequested = false
        Installer.pause()
        if (!Installer.committed) pendingPlay = false
        foreground = false
        panel.leaveDashboard()
        super.onPause()
    }

    private fun syncGaming() {
        inGame = gaming.reconcile()
        needsCleanup = !inGame && gaming.pending
        if (gaming.pending) {
            if (needsCleanup) panel.notice = "Restore Do Not Disturb access to finish cleanup."
        }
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
        if (!gaming.pending) panel.refresh()
    }

    private fun requestSilenceAccess() {
        if (runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }.isFailure) panel.notice = "Allow Do Not Disturb access in Settings."
    }

    private fun startDesktop() {
        if (!validDock() || gaming.pending || !panel.desktopStillReady()) return
        if (Installer.running) {
            pendingPlay = true
            return
        }
        panel.leaveDashboard()
        if (!gaming.allowed) return requestSilenceAccess()
        if (!gaming.start(panel.state.pc?.instance)) {
            syncGaming()
            panel.notice = "Check Do Not Disturb access."
            return
        }
        inGame = true
        launchClient(false)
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

    private fun launchClient(resume: Boolean) {
        val screen = window.decorView.display
        val launched = validDock() && screen != null && runCatching {
            sessionMessage = ""
            startActivity(desktopIntent(panel.hostName), displayOptions(screen).toBundle())
        }.isSuccess
        if (!launched) {
            if (!resume) {
                gaming.stop()
                syncGaming()
            }
            if (resume) sessionMessage = "Check the connected display and Nightjar."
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
                val displayId = if (foreground) currentDock(window.decorView) else null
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
                    LaunchedEffect(eligible, displayId, dockRequested, panel.busy, panel.waiting, panel.confirmation) {
                        // A modal can own focus, but it may never migrate to another display.
                        if (dockRequested && (!tv || launchDisplay != displayId)) {
                            dockRequested = false
                            panel.leaveDashboard()
                            panel.notice = "Display disconnected. Check the PC before retrying."
                            return@LaunchedEffect
                        }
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
                    LaunchedEffect(foreground, panel.launchDesktop, eligible, displayId,
                        pendingPlay, Installer.running, Installer.committed) {
                        if (panel.launchDesktop) {
                            val authorized = dockRequested && sameDock()
                            dockRequested = false
                            if (panel.consumeDesktop() && authorized) startDesktop()
                        } else if (pendingPlay && !Installer.committed) {
                            if (!sameDock()) pendingPlay = false
                            else if (!Installer.running) {
                                pendingPlay = false
                                if (panel.desktopStillReady()) startDesktop()
                                else {
                                    dockRequested = true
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
                        if (target != displayId || !foreground || !focused || !inGame || !validDock()) {
                            reconnect = null
                            return@LaunchedEffect
                        }
                        val ready = kotlinx.coroutines.withTimeoutOrNull(15_000) {
                            panel.checkDesktop(instance)
                        } == true
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        if (reconnect != target) return@LaunchedEffect
                        reconnect = null
                        if (ready && validDock() && gaming.instance == instance && gaming.reconcile()) {
                            launchClient(true)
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
                            panel.busy -> "Verifying request…"
                            pendingPlay -> "Preparing Nightjar…"
                            panel.state.pc?.role == Role.WINDOWS -> "Checking Rubylight…"
                            else -> "Waiting for Windows…"
                        }) {
                            dockRequested = false
                            pendingPlay = false
                            panel.leaveDashboard()
                        }
                    } else if (reconnect != null) {
                        Preparing(pads, panel.hostName, "Checking Desktop…") { reconnect = null }
                    } else if (console) {
                        BackHandler { moveTaskToBack(true) }
                        SessionControls(pads, tv && gaming.instance != null, gaming.instance != null, needsCleanup,
                            { if (inGame && gaming.instance != null) stopping = true else restorePhone() },
                            ::restorePhone, message = sessionMessage) {
                            if (reconnect == null && focused && tv) {
                                launchDisplay = displayId
                                reconnect = displayId
                            }
                        }
                    } else Dashboard(panel, tv, pads, windowed, fullscreenHint, { enterFullscreen(true) }, {
                        panel.leaveDashboard()
                        settings = true
                    }) { request ->
                        if (eligible && window.decorView.dockDisplay() == displayId && hasWindowFocus()) {
                            if (panel.busy || panel.waiting || dockRequested || panel.confirmation != null) return@Dashboard
                            if (!gaming.allowed) requestSilenceAccess()
                            else {
                                launchDisplay = displayId
                                dockRequested = true
                                if (request != null) panel.confirmation = request
                                else panel.watch(Role.WINDOWS, play = true)
                            }
                        }
                    }
                    ConfirmAction(panel)
                    if (stopping && inGame) ConfirmDialog(
                        "Stop gaming and shut down Windows?",
                        "Save your game first. The outlet will stay on.", "Shut down", { stopping = false }) {
                        stopping = false
                        val instance = gaming.instance
                        if (gaming.stop()) {
                            syncGaming()
                            panel.stopSession(instance)
                        } else syncGaming()
                    }
                }
            }
        }
    }
}
