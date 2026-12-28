package dev.lima.limaboot

import android.app.ActivityOptions
import android.app.Application
import android.content.Intent
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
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
    val createdAt: Long = SystemClock.elapsedRealtime()) {
    fun current(now: Long) = now - createdAt in 0L until 30_000L
}

class Panel(application: Application) : AndroidViewModel(application) {
    private val vault = Vault(application)
    private val preferences = application.getSharedPreferences("display", 0)
    var hostName by mutableStateOf(preferences.getString("nightjar", "").orEmpty())
        private set
    var notice by mutableStateOf("")
    var config by mutableStateOf(runCatching { vault.load() }.getOrElse {
        notice = "Set up your connections again."
        emptyMap()
    })
        private set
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
        confirmation = null
        session++
    }

    fun refreshLive() {
        if (config.isEmpty() || busy || waiting || confirmation != null || backgroundRead?.isActive == true) return
        backgroundRead = viewModelScope.launch {
            val result = Station.read(config)
            if (confirmation == null) state = result
        }
    }

    fun save(values: Map<Role, Access>, host: String): Boolean {
        if (busy || waiting) return false
        leaveDashboard()
        if (runCatching { vault.save(values) }.isFailure) return false
        hostName = host.trim()
        preferences.edit { putString("nightjar", hostName) }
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
                state = Station.read(config)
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
                val fresh = Station.read(config)
                state = fresh
                if (session != startSession || !item.current(SystemClock.elapsedRealtime())) {
                    notice = "Confirmation expired. Check the status and try again."
                    return@launch
                }
                val target = fresh.verifiedTarget(item.host, item.action, item.room)
                if (target == null) {
                    notice = "Status changed. Check your PC."
                    return@launch
                }
                if (item.action == "shutdown") shutdownReview = fresh.shutdownReview(false)
                Station.send(config.getValue(target.role), target, item.action, item.room)
                notice = "Request accepted. Waiting for an update."
                if (item.action == "shutdown") {
                    shutdownReview = fresh.shutdownReview(true)
                    delay(2500)
                    state = Station.read(config)
                    notice = ""
                } else {
                    val goal = when (item.host.role) {
                        Role.FEDORA -> Role.WINDOWS
                        Role.WINDOWS -> Role.FEDORA
                        Role.PLUGS -> null
                    }
                    val targetRole = goal ?: Role.WINDOWS
                    if (targetRole in config) watch(targetRole)
                    else notice = "Request accepted. Connect the " + targetRole.title + " service to track startup."
                }
            } catch (_: Exception) {
                notice = if (shutdownReview == null) "Request unconfirmed. Refresh before trying again." else ""
                state = Station.read(config)
            } finally {
                busy = false
            }
        }
    }

    fun watch(goal: Role? = null, playWhenReady: Boolean = false) {
        if (waiting || config.keys.none { it != Role.PLUGS }) {
            if (!waiting) notice = "Connect a PC to monitor startup."
            return
        }
        backgroundRead?.cancel()
        waiting = true
        launchDesktop = false
        notice = if (playWhenReady) "Waiting for Windows and Rubylight…" else "Waiting for startup…"
        monitor = viewModelScope.launch {
            try {
                val reached = kotlinx.coroutines.withTimeoutOrNull(150_000) {
                    while (true) {
                        state = Station.read(config)
                        val pc = state.pc
                        if (playWhenReady && pc?.role == Role.FEDORA) {
                            notice = "Fedora started. Confirm a restart into Windows to play."
                            return@withTimeoutOrNull true
                        }
                        if (pc != null && (goal == null || pc.role == goal) && (!playWhenReady || pc.streamPort)) {
                            notice = pc.role.title + " responded."
                            desktopDeadline = SystemClock.elapsedRealtime() + 15_000
                            launchDesktop = playWhenReady
                            return@withTimeoutOrNull true
                        }
                        delay(4000)
                    }
                }
                if (reached == null) notice = "Timed out. Check Tailscale."
            } finally {
                waiting = false
            }
        }
    }

    fun stopWatching() {
        monitor?.cancel()
        notice = "Monitoring stopped."
    }

    fun consumeDesktop(): Boolean {
        launchDesktop = false
        return SystemClock.elapsedRealtime() <= desktopDeadline
    }
}

class MainActivity : ComponentActivity(), InputManager.InputDeviceListener {
    private val panel by viewModels<Panel>()
    private val scenes by lazy { Scenes(this) }

    override fun onStart() {
        super.onStart()
        scenes.start()
    }

    override fun onStop() {
        scenes.stop()
        super.onStop()
    }

    @Deprecated("Required for AppWidgetHost configuration results")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        scenes.result(requestCode, resultCode)
    }

    private val inputs by lazy { getSystemService(InputManager::class.java) }
    private var pads by mutableIntStateOf(0)
    private var foreground by mutableStateOf(false)

    private fun countPads() {
        pads = inputs.inputDeviceIds.asSequence().mapNotNull { inputs.getInputDevice(it) }.count {
            !it.isVirtual && (it.supportsSource(InputDevice.SOURCE_GAMEPAD) || it.supportsSource(InputDevice.SOURCE_JOYSTICK))
        }
    }

    override fun onInputDeviceAdded(deviceId: Int) = countPads()
    override fun onInputDeviceRemoved(deviceId: Int) = countPads()
    override fun onInputDeviceChanged(deviceId: Int) = countPads()

    override fun onResume() {
        super.onResume()
        foreground = true
        inputs.registerInputDeviceListener(this, null)
        countPads()
        panel.refresh()
    }

    override fun onPause() {
        foreground = false
        panel.leaveDashboard()
        inputs.unregisterInputDeviceListener(this)
        super.onPause()
    }

    private fun openApp(vararg packages: String) {
        val intent = packages.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (intent == null || runCatching { startActivity(intent) }.isFailure)
            panel.notice = "App unavailable in this Android profile."
    }

    private fun play() {
        if (panel.hostName.isBlank()) return openApp("com.butterpollo.client")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setClassName("com.butterpollo.client", "com.limelight.ShortcutTrampoline")
            putExtra("Name", panel.hostName)
            putExtra("AppName", "Desktop")
        }
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(window.decorView.display.displayId)
        if (runCatching { startActivity(intent, options.toBundle()) }.isFailure)
            openApp("com.butterpollo.client")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = stationColors) {
                Surface(color = stationColors.background, modifier = Modifier.fillMaxSize()) {
                    var settings by remember { mutableStateOf(false) }
                    LaunchedEffect(foreground, settings) {
                        if (foreground && !settings) {
                            while (true) {
                                delay(15_000)
                                panel.refreshLive()
                            }
                        }
                    }
                    LaunchedEffect(foreground, panel.launchDesktop) {
                        if (foreground && panel.launchDesktop && panel.consumeDesktop()) {
                            play()
                        }
                    }
                    val close = { settings = false }
                    DisposableEffect(settings) {
                        if (settings) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                    }
                    BackHandler(settings, close)
                    if (settings) Connections(panel, close)
                    else {
                        val smartLife = { openApp("com.tuya.smartlife", "com.tuya.smart") }
                        Dashboard(panel, pads, { panel.leaveDashboard(); settings = true }, ::play, scenes::open, smartLife)
                        scenes.Sheet(smartLife)
                    }
                }
            }
        }
    }
}
