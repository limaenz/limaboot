package dev.lima.limaboot

import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal data class StreamTarget(val host: String, val app: String?) {
    val libraryOnly get() = app == null
}

internal fun streamTarget(host: String, title: String, library: Boolean): StreamTarget? {
    val name = host.trim().ifEmpty { return null }
    return StreamTarget(name, if (library) null else title.trim().ifEmpty { "Desktop" })
}

@Composable
internal fun controllerCount(): Int {
    val input = LocalContext.current.getSystemService(InputManager::class.java) ?: return 0
    var count by remember { mutableIntStateOf(0) }
    DisposableEffect(input) {
        fun update() {
            count = input.inputDeviceIds.toList().mapNotNull { input.getInputDevice(it) }
                .filter { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_GAMEPAD) }
                .distinctBy { it.descriptor }.size
        }
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) = update()
            override fun onInputDeviceRemoved(id: Int) = update()
            override fun onInputDeviceChanged(id: Int) = update()
        }
        input.registerInputDeviceListener(listener, null)
        update()
        onDispose { input.unregisterInputDeviceListener(listener) }
    }
    return count
}

@Composable
internal fun Console(window: Window, panel: Panel, pads: Int, active: Boolean, supported: Boolean, allowed: Boolean,
                     playing: Boolean, cleanup: Boolean, toggle: (Boolean) -> Unit,
                     launch: (Boolean) -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    val focus = remember { FocusRequester() }
    if (active) {
        DisposableEffect(window) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val previous = bars.systemBarsBehavior
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                bars.show(WindowInsetsCompat.Type.systemBars())
                bars.systemBarsBehavior = previous
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!playing && !cleanup) RoundControl(Symbol.Back, "Exit console", click = close)
                Spacer(Modifier.weight(1f))
                Glyph(Symbol.Pad, 22, ash)
                Spacer(Modifier.width(8.dp))
                AnimatedContent(pads, label = "Connected controllers") {
                    Text(when (it) { 0 -> "Touch"; 1 -> "1 controller"; else -> "$it controllers" }, color = ash)
                }
            }
            Text(panel.hostName.ifEmpty { "Nightjar" }, fontSize = 32.sp, lineHeight = 38.sp,
                fontWeight = FontWeight.Medium)
            if (!playing) DependencyStatus()
            if (panel.notice.isNotEmpty()) Text(panel.notice, color = ash)
            if (supported && !allowed) Text("Allow Do Not Disturb to silence calls and notifications. Media and alarms stay on.", color = ash)
            if (playing) Text("Gaming on · Media and alarms allowed", color = ash)
            val label = when {
                !supported -> "Open Nightjar"
                !allowed -> "Allow Do Not Disturb"
                cleanup -> "Finish cleanup"
                playing -> "Stop gaming"
                else -> "Start gaming"
            }
            GamingButton(label, playing, Modifier.focusRequester(focus)) { toggle(false) }
            if (!cleanup && (playing || (supported && !allowed) || panel.hostName.isNotBlank())) {
                OutlinedButton({
                    if (playing || (supported && !allowed)) launch(false) else toggle(true)
                }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(when {
                        playing -> "Return to Nightjar"
                        supported && !allowed -> "Play without silence"
                        else -> "Browse library"
                    })
                }
            }
        }
    }
}

@Composable
internal fun GamingButton(label: String, playing: Boolean, modifier: Modifier = Modifier,
                          enabled: Boolean = true, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .95f else 1f, label = "Press")
    Button(click, modifier.fillMaxWidth().heightIn(min = 80.dp)
        .graphicsLayer { scaleX = scale; scaleY = scale }, enabled = enabled, interactionSource = source) {
        Glyph(if (playing) Symbol.Power else Symbol.Pad, 26, Color.Black)
        Spacer(Modifier.width(12.dp))
        AnimatedContent(label, label = "Gaming session") {
            Text(it, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.Black)
        }
    }
}

internal fun docked(secondary: Boolean, landscape: Boolean, controllers: Int, host: String) =
    secondary && landscape && controllers > 0 && host.isNotBlank()

internal fun Snapshot.readyForDesktop() = pc?.role == Role.WINDOWS && pc.streamPort && errors.isEmpty()

@Composable
internal fun DependencyStatus() {
    if (Installer.status.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (Installer.running) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            AnimatedContent(Installer.status, Modifier.weight(1f), label = "Dependencies") {
                Text(it, color = ash)
            }
            if (Installer.running && !Installer.committed) TextButton(Installer::skip) { Text("Skip") }
        }
    } else if (Installer.permissionNeeded) Text("Allow Nightjar updates in Connections.", color = ash)
}
