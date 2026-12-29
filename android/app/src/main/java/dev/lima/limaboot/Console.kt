package dev.lima.limaboot

import android.hardware.input.InputManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.ui.draw.clipToBounds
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
            count = padCount(input.inputDeviceIds.toList().mapNotNull { input.getInputDevice(it)?.asPad() })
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
                     playing: Boolean, cleanup: Boolean, shutdownAvailable: Boolean, endOnly: () -> Unit, move: (Int) -> Unit, toggle: (Boolean) -> Unit,
                     launch: (Boolean) -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    val focus = remember { FocusRequester() }
    if (active) {
        Immersive(window)
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
    ConsoleFrame(pads, if (playing) "Gaming" else panel.gameTitle.ifBlank { "Desktop" },
        panel.hostName, if (playing || cleanup) null else close) {
            val monitor = if (active && !playing && !cleanup) currentDock(window.decorView, monitor = true) else null
            if (!playing) DependencyStatus()
            if (panel.notice.isNotEmpty()) Text(panel.notice, color = ash)
            if (supported && !allowed) Text("Allow Do Not Disturb to silence calls and notifications. Media and alarms stay on.", color = ash)
            val label = when {
                !supported -> "Open Nightjar"
                !allowed -> "Allow Do Not Disturb"
                cleanup -> "Finish cleanup"
                playing -> "Stop gaming"
                else -> "Start gaming"
            }
            GamingButton(label, playing, Modifier.focusRequester(focus)) { toggle(false) }
            if (playing && shutdownAvailable) {
                Text("Stop gaming requests a Windows shutdown. The outlet stays on.", color = ash)
                TextButton(endOnly) { Text("End session and keep PC on") }
            }
            if (monitor != null) {
                OutlinedButton({ move(monitor) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    enabled = !Installer.running && !panel.busy && !panel.waiting) {
                    Glyph(Symbol.Monitor, 20)
                    Spacer(Modifier.width(10.dp))
                    Text("Open on connected display")
                }
            }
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

@Composable
internal fun GamingButton(label: String, playing: Boolean, modifier: Modifier = Modifier,
                          enabled: Boolean = true, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) .97f else 1f, tween(140), label = "Press")
    Button(click, modifier.fillMaxWidth().heightIn(min = 80.dp)
        .then(if (focused) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
        .padding(5.dp).graphicsLayer { scaleX = scale; scaleY = scale }, enabled = enabled, interactionSource = source) {
        Glyph(if (playing) Symbol.Power else Symbol.Pad, 26, Color.Black)
        Spacer(Modifier.width(12.dp))
        AnimatedContent(label, label = "Gaming session") {
            Text(it, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.Black)
        }
    }
}

internal fun Snapshot.readyForDesktop() = pc?.role == Role.WINDOWS && pc.streamPort && errors.isEmpty()

@Composable
internal fun DependencyStatus() {
    val context = LocalContext.current
    if (Installer.status.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (Installer.running) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            AnimatedContent(Installer.status, Modifier.weight(1f), label = "Dependencies") {
                Text(it, color = ash)
            }
            if (Installer.running && !Installer.committed) TextButton({ Installer.skip(context) }) { Text("Skip") }
        }
    } else if (Installer.permissionNeeded) Text("Allow Nightjar updates in Connections.", color = ash)
}

@Composable
private fun ConsoleFrame(pads: Int, title: String, host: String, back: (() -> Unit)?,
                         content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = maxWidth >= 680.dp && maxWidth > maxHeight
        val inset = maxWidth * .06f
        val vertical = maxHeight * .05f
        val gap = maxHeight * if (wide) .12f else .18f
        Contours(wide)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(inset, vertical)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (back != null) RoundControl(Symbol.Back, "Exit console", click = back)
                else Glyph(Symbol.Logo)
                Spacer(Modifier.width(8.dp))
                Text("limaboot", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Glyph(Symbol.Pad, 22, ash)
                Spacer(Modifier.width(8.dp))
                AnimatedContent(pads, label = "Controllers") {
                    Text(when (it) { 0 -> "Touch"; 1 -> "1 controller"; else -> "$it controllers" }, color = ash)
                }
            }
            Spacer(Modifier.height(gap))
            Column(Modifier.widthIn(max = if (wide) 420.dp else 460.dp)
                .fillMaxWidth(if (wide) .94f else 1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (host.isNotBlank()) Text(host.uppercase(java.util.Locale.US), color = ash,
                    fontSize = 14.sp, letterSpacing = 2.sp)
                Text(title, fontSize = if (wide) 64.sp else 44.sp, lineHeight = if (wide) 72.sp else 52.sp,
                    fontWeight = FontWeight.Medium)
                content()
            }
        }
    }
}

@Composable
internal fun Preparing(pads: Int, host: String, stage: String, cancel: () -> Unit) {
    BackHandler(onBack = cancel)
    val focus = remember { FocusRequester() }
    ConsoleFrame(pads, "Desktop", host, null) {
        AnimatedContent(stage, label = "Startup") { Text(it, color = ash) }
        DependencyStatus()
        OutlinedButton(cancel, Modifier.focusRequester(focus).heightIn(min = 52.dp)) { Text("Cancel") }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
internal fun Contours(wide: Boolean) {
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val radius = if (wide) size.width * .43f else size.width * .56f
        val pivot = Offset(size.width * .98f, size.height * if (wide) .45f else .14f)
        val stroke = Stroke((radius / 440f).coerceAtLeast(.8f))
        repeat(74) {
            val t = it / 74f
            val fade = (1 - t) * (1 - t)
            val x = radius * (1 - .52f * t)
            val y = radius * (.9f - .25f * t)
            rotate(-60 + 68 * t, pivot) {
                drawOval(Color.White.copy(alpha = .1f + .65f * fade * fade),
                    pivot + Offset(.24f * t * radius - x, .14f * t * radius - y),
                    Size(x * 2, y * 2), style = stroke)
            }
        }
        drawRect(Brush.horizontalGradient(0f to Color.Black, .46f to Color.Black,
            1f to Color.Transparent))
        drawRect(Brush.verticalGradient(0f to Color.Black,
            .24f to Color.Transparent, (if (wide) 1f else .44f) to Color.Black))
    }
}

@Composable
internal fun Immersive(window: Window) {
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
}
