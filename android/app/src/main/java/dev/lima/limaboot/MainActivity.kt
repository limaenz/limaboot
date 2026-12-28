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

data class Confirmation(val host: Host, val action: String, val title: String, val detail: String, val room: String)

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
    private var desktopDeadline = 0L
    private var monitor: Job? = null
    var confirmation by mutableStateOf<Confirmation?>(null)

    fun save(values: Map<Role, Access>, host: String): Boolean {
        if (runCatching { vault.save(values) }.isFailure) return false
        hostName = host.trim()
        preferences.edit { putString("nightjar", hostName) }
        config = values.filterValues { it.url.isNotEmpty() }
        state = Snapshot()
        refresh()
        return true
    }

    fun refresh() {
        if (busy || waiting) return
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
        confirmation = null
        if (busy || waiting) return
        busy = true
        viewModelScope.launch {
            try {
                val fresh = Station.read(config)
                state = fresh
                val target = if (item.action == "power_on" && fresh.canStart) fresh.hub else fresh.pc
                if (target?.role != item.host.role || target.instance != item.host.instance ||
                    item.action !in target.actions) {
                    notice = "Status changed. Check your PC."
                    return@launch
                }
                Station.send(config.getValue(target.role), target, item.action, item.room)
                notice = "Request accepted. Waiting for an update."
                if (item.action == "shutdown") {
                    delay(2500)
                    state = Station.read(config)
                    notice = "Shutdown requested. Verify the PC is off before disconnecting power."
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
                notice = "Request unconfirmed. Refresh before trying again."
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
                    else Dashboard(panel, pads, { settings = true }, ::play) {
                        openApp("com.tuya.smartlife", "com.tuya.smart")
                    }
                }
            }
        }
    }
}
