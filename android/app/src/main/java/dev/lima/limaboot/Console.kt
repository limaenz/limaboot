package dev.lima.limaboot

import android.hardware.input.InputManager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.tween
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
                             cleanup: Boolean, stop: () -> Unit, endOnly: () -> Unit, message: String = "",
                             tv: Boolean = false, resume: () -> Unit) {
    val focus = remember { FocusRequester() }
    Frame(tv, { Brand(); Controllers(pads) }, side = {
        Column(Modifier.fillMaxWidth().glass().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Section("DURING THE GAME")
            Text("Press Start + Back + LB + RB together, then choose Leave. limaboot comes back by itself.")
            Text("Every option here leaves the outlet on.", color = ash)
        }
    }) {
        Headline(if (cleanup) "Restore sound" else "Gaming", when {
            cleanup -> "Restore Do Not Disturb access to clear the gaming rule."
            message.isNotBlank() -> message
            else -> null
        }, if (cleanup) Tone.ATTENTION else Tone.ON)
        if (canResume && !cleanup) {
            GamingButton("Resume Desktop", false, Modifier.focusRequester(focus), click = resume)
        }
        if (canShutdown && !cleanup) PlainButton("End session and keep PC on", click = endOnly)
        val label = when {
            cleanup -> "Restore access"
            canShutdown -> "Stop gaming"
            else -> "End session"
        }
        if (canResume && !cleanup) {
            PlainButton(label, click = stop)
        } else GamingButton(label, true, Modifier.focusRequester(focus), click = stop)
    }
    key(canResume, cleanup) { InitialFocus(focus, pads > 0) }
}

@Composable
private fun Controllers(pads: Int) {
    Glyph(Symbol.Pad, 22, ash)
    AnimatedContent(pads, label = "Controllers") {
        Text(when (it) { 0 -> "No controller"; 1 -> "1 controller"; else -> "$it controllers" }, color = ash)
    }
}

/** The one shape for every action that is not the main one. */
@Composable
internal fun PlainButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) {
    OutlinedButton(click, modifier.fillMaxWidth().heightIn(min = 56.dp).focusRing(CircleShape)
        .then(if (enabled) Modifier.padSelect(click) else Modifier), enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White, disabledContentColor = steel),
        border = BorderStroke(1.dp, if (enabled) steel else hairline)) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

/** A minor action beside other content. */
@Composable
internal fun LinkButton(label: String, enabled: Boolean = true, click: () -> Unit) {
    TextButton(click, Modifier.heightIn(min = 48.dp).focusRing(CircleShape)
        .then(if (enabled) Modifier.padSelect(click) else Modifier), enabled = enabled) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** The one next step of a screen. It takes the focus on a TV, so A always continues. */
@Composable
internal fun MainButton(label: String, focused: Boolean, enabled: Boolean = true, click: () -> Unit) {
    val focus = remember { FocusRequester() }
    Button(click, Modifier.fillMaxWidth().heightIn(min = 60.dp).focusRequester(focus).focusRing(CircleShape, true)
        .then(if (enabled) Modifier.padSelect(click) else Modifier), enabled = enabled) {
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
    if (focused && enabled) InitialFocus(focus, true)
}

@Composable
internal fun GamingButton(label: String, playing: Boolean, modifier: Modifier = Modifier,
                          enabled: Boolean = true, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .97f else 1f, tween(140), label = "Press")
    Button(click, modifier.fillMaxWidth().heightIn(min = 80.dp)
        .then(if (enabled) Modifier.padSelect(click) else Modifier)
        .focusRing(CircleShape, true)
        .graphicsLayer { scaleX = scale; scaleY = scale }, enabled = enabled, interactionSource = source) {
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
            if (Installer.running && !Installer.committed) LinkButton("Skip") { Installer.skip(context) }
        }
    } else if (Installer.permissionNeeded) Text("Allow Nightjar updates in Connections.", color = ash)
}

/** Keeps the dashboard's frame and its outlets, so starting a game never looks like a different app. */
@Composable
internal fun Preparing(panel: DashboardPort, pads: Int, stage: String, detail: String? = null,
                       manual: Boolean = false, tv: Boolean = false, cancel: () -> Unit) {
    BackHandler(onBack = cancel)
    val focus = remember { FocusRequester() }
    Frame(tv, { Brand(); Controllers(pads) }, side = { Power(panel) }) {
        Headline(stage.removeSuffix("…"), detail, Tone.WORKING)
        StepProgress(panel)
        DependencyStatus()
        if (manual) ExpandHint("If Nightjar opens in a window, select")
        PlainButton("Cancel", Modifier.focusRequester(focus), click = cancel)
    }
    InitialFocus(focus, pads > 0)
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
