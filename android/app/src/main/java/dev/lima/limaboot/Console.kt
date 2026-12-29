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
internal fun SessionControls(pads: Int, canResume: Boolean, canShutdown: Boolean,
                             cleanup: Boolean, stop: () -> Unit, endOnly: () -> Unit, message: String = "", resume: () -> Unit) {
    val focus = remember { FocusRequester() }
    ConsoleFrame(pads, if (cleanup) "Restore sound" else "Gaming", "") {
        if (message.isNotBlank() && !cleanup) Text(message, color = ash)
        if (cleanup) Text("Restore Do Not Disturb access to clear the gaming rule.", color = ash)
        if (canResume && !cleanup) {
            GamingButton("Resume Desktop", false, Modifier.focusRequester(focus), click = resume)
        }
        if (canShutdown && !cleanup) {
            PlainButton("End session and keep PC on", click = endOnly)
        }
        val label = when {
            cleanup -> "Restore access"
            canShutdown -> "Stop gaming"
            else -> "End session"
        }
        if (canResume && !cleanup) {
            TextButton(stop, Modifier.fillMaxWidth().heightIn(min = 52.dp).padSelect(stop)) {
                Glyph(Symbol.Power, 18)
                Spacer(Modifier.width(10.dp))
                Text(label)
            }
        } else GamingButton(label, true, Modifier.focusRequester(focus), click = stop)
    }
    key(canResume, cleanup) { InitialFocus(focus, pads > 0) }
}

/** The one shape for every action that is not the main one. */
@Composable
internal fun PlainButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) {
    OutlinedButton(click, modifier.fillMaxWidth().heightIn(min = 56.dp)
        .then(if (enabled) Modifier.padSelect(click) else Modifier), enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White, disabledContentColor = steel),
        border = BorderStroke(1.dp, if (enabled) steel else hairline)) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun GamingButton(label: String, playing: Boolean, modifier: Modifier = Modifier,
                          enabled: Boolean = true, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(when {
        pressed -> .97f
        focused -> 1.012f
        else -> 1f
    }, tween(140), label = "Press")
    Button(click, modifier.fillMaxWidth().heightIn(min = 80.dp)
        .then(if (enabled) Modifier.padSelect(click) else Modifier)
        .then(if (focused) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
        .padding(5.dp).graphicsLayer { scaleX = scale; scaleY = scale }, enabled = enabled, interactionSource = source) {
        val ink = if (enabled) Color.Black else ash
        Glyph(if (playing) Symbol.Power else Symbol.Pad, 26, ink)
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ink)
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
private fun ConsoleFrame(pads: Int, title: String, host: String,
                         content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = maxWidth >= 680.dp && maxWidth > maxHeight
        val inset = maxWidth * .06f
        val vertical = maxHeight * .05f
        val gap = if (maxHeight < 520.dp) 8.dp else maxHeight * .10f
        if (wide) VantaBackdrop() else Contours()
        Column(Modifier.fillMaxSize().enterPanel().verticalScroll(rememberScrollState()).padding(inset, vertical)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Symbol.Logo)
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
internal fun Preparing(pads: Int, host: String, stage: String, manual: Boolean = false, cancel: () -> Unit) {
    BackHandler(onBack = cancel)
    val focus = remember { FocusRequester() }
    ConsoleFrame(pads, "Desktop", host) {
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        AnimatedContent(stage, label = "Startup") { Text(it, color = ash) }
        DependencyStatus()
        if (manual) ExpandHint("If Nightjar opens in a window, select")
        PlainButton("Cancel", Modifier.focusRequester(focus), click = cancel)
    }
    InitialFocus(focus, pads > 0)
}

@Composable
private fun Contours() {
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val radius = size.width * .56f
        val pivot = Offset(size.width * .98f, size.height * .14f)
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
            .24f to Color.Transparent, .44f to Color.Black))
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
