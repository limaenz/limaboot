package dev.lima.limaboot

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role as ButtonRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.SystemClock
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.time.ZoneId

fun Modifier.glass() = clip(RoundedCornerShape(22.dp))
    .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .095f), Color.White.copy(alpha = .043f))))
    .border(1.dp, hairline, RoundedCornerShape(22.dp))

@Composable
fun RoundControl(icon: Symbol, label: String, enabled: Boolean = true, click: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .055f))
        .border(1.dp, hairline, CircleShape)
        .clickable(enabled = enabled, role = ButtonRole.Button, onClickLabel = label, onClick = click)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Glyph(icon, 21, if (enabled) Color.White else steel)
    }
}

@Composable
private fun Shortcut(icon: Symbol, title: String, detail: String, enabled: Boolean, external: Boolean = false,
                     click: () -> Unit) {
    Row(Modifier.fillMaxWidth().glass().clickable(enabled = enabled, role = ButtonRole.Button, onClick = click)
        .heightIn(min = 82.dp).padding(horizontal = 21.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Glyph(icon, 27, if (enabled) Color.White else steel)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                color = if (enabled) Color.White else steel)
            Text(detail, fontSize = 14.sp, color = ash, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (external) Glyph(Symbol.External, 19, ash)
    }
}

@Composable
fun Section(title: String, detail: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, fontSize = 11.sp, letterSpacing = 2.sp, color = ash, fontWeight = FontWeight.Medium)
        HorizontalDivider(Modifier.weight(1f))
        if (detail != null) Text(detail, fontSize = 12.sp, color = ash)
    }
}

@Composable
fun Dashboard(panel: Panel, pads: Int, settings: () -> Unit, play: () -> Unit, scenes: () -> Unit, smartLife: () -> Unit) {
    val enabled = !panel.busy && !panel.waiting
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = useColumns(maxWidth.value, maxHeight.value)
        val waveHeight = when {
            wide -> (maxHeight * .30f).coerceIn(64.dp, 230.dp)
            panel.state.pc != null -> (maxHeight * .16f).coerceIn(92.dp, 176.dp)
            else -> (maxHeight * .28f).coerceIn(124.dp, 260.dp)
        }
        Column(Modifier.widthIn(max = if (wide) 1080.dp else 560.dp).fillMaxWidth().align(Alignment.TopCenter)
            .then(if (wide) Modifier.fillMaxHeight() else Modifier.verticalScroll(rememberScrollState()))
            .padding(top = if (wide) 4.dp else 14.dp, bottom = if (wide) 4.dp else 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(Symbol.Logo, 26)
                Spacer(Modifier.width(11.dp))
                Text("limaboot", Modifier.weight(1f), fontSize = 23.sp, letterSpacing = (-.8).sp,
                    fontWeight = FontWeight.SemiBold)
                RoundControl(Symbol.Settings, "Connections", enabled, settings)
            }
            val info = @Composable {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Signal(Modifier.fillMaxWidth().height(waveHeight))
                    Status(panel, settings)
                }
            }
            val controls = @Composable {
                Actions(panel, pads, play, scenes, smartLife)
            }
            if (wide) {
                Row(Modifier.weight(1f).padding(top = 8.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center) { info() }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center) { controls() }
                }
            } else {
                info()
                Spacer(Modifier.height(38.dp))
                controls()
            }
        }
    }
    panel.confirmation?.let { item ->
        val dismiss = { panel.confirmation = null }
        LaunchedEffect(item) {
            delay((item.createdAt + 30_000L - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if (panel.confirmation === item) {
                dismiss()
                panel.notice = "Confirmation expired."
            }
        }
        AlertDialog(onDismissRequest = dismiss, title = { Text(item.title) }, text = { Text(item.detail) },
            confirmButton = { Button({ panel.confirm(item) }) { Text("Confirm") } },
            dismissButton = { TextButton(dismiss) { Text("Cancel") } })
    }
}

@Composable
private fun Status(panel: Panel, settings: () -> Unit) {
    val state = panel.state
    val pc = state.pc
    val title = when {
        state.conflict -> "Two systems detected"
        panel.waiting -> "Waiting for PC"
        pc != null -> pc.role.title
        panel.config.isEmpty() -> "Manual mode"
        panel.busy -> "Checking…"
        state.canStart -> "Plugs off"
        panel.config.keys.all { it == Role.PLUGS } -> "Power"
        else -> "PC unavailable"
    }
    val detail = when {
        state.conflict -> "Check the addresses in Connections."
        panel.waiting -> ""
        pc?.streamPort == true -> "Streaming port ready"
        pc?.role == Role.WINDOWS -> "Check Rubylight"
        pc?.role == Role.FEDORA -> "Work and personal  ·  Default boot: Windows 11"
        panel.config.isEmpty() -> "Windows 11 starts by default."
        else -> ""
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-1.1).sp,
            fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (detail.isNotEmpty()) Text(detail, Modifier.padding(top = 6.dp), fontSize = 15.sp,
            textAlign = TextAlign.Center, color = ash)
        if (panel.notice.isNotBlank()) Text(panel.notice, Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
        state.errors.forEach { Text(it, fontSize = 13.sp, color = ash) }
        Spacer(Modifier.height(20.dp))
        if (panel.busy || panel.waiting) LinearProgressIndicator(Modifier.width(112.dp), trackColor = hairline)
        if (panel.waiting) TextButton(panel::stopWatching) { Text("Stop") }
        else if (panel.config.isEmpty()) {
            Button(settings, Modifier.heightIn(min = 50.dp), enabled = !panel.busy) {
                Glyph(Symbol.Plus, 18, Color.Black)
                Spacer(Modifier.width(9.dp))
                Text("Connect PC", fontSize = 16.sp)
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                Button(panel::refresh, enabled = !panel.busy) {
                    Glyph(Symbol.Refresh, 16, Color.Black)
                    Spacer(Modifier.width(8.dp))
                    Text("Refresh")
                }
                if (pc == null && !state.conflict && panel.shutdownReview == null && Role.WINDOWS in panel.config)
                    TextButton({ panel.watch(Role.WINDOWS) }, enabled = !panel.busy) { Text("Wait for Windows") }
            }
        }
    }
}

@Composable
private fun Actions(panel: Panel, pads: Int, play: () -> Unit, scenes: () -> Unit, smartLife: () -> Unit) {
    val state = panel.state
    val pc = state.pc
    val enabled = !panel.busy && !panel.waiting
    val review = panel.shutdownReview
    val games = pc?.role != Role.FEDORA && !state.conflict && review == null
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (review != null) {
            Section("SHUTDOWN CHECK")
            Column(Modifier.fillMaxWidth().glass().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(review.system.title + if (review.accepted) " · Shutdown requested" else " · Shutdown unconfirmed",
                    fontWeight = FontWeight.Medium)
                review.lastRoom?.let { Text("Last powered plug: $it", color = ash) }
                Text(review.guidance(state))
                Text("A low-power alert can also mean sleep. Turn off the plug manually only after verification.", color = ash)
                FlowRow {
                    Button(smartLife, enabled = enabled) { Text("Check Smart Life") }
                    TextButton(panel::dismissReview, enabled = enabled) { Text("Dismiss") }
                }
            }
            return@Column
        }
        if (pc != null && pc.actions.isNotEmpty()) {
            Section("SYSTEM")
            if ("switch" in pc.actions) {
                val goal = if (pc.role == Role.FEDORA) "Windows 11" else "Fedora"
                Shortcut(Symbol.Refresh, "Switch to $goal", "Restart computer", enabled) {
                    panel.confirmation = Confirmation(pc, "switch", "Restart into $goal?",
                        "Save your work. This will end the current session.", "")
                }
            }
            if ("shutdown" in pc.actions) {
                Shortcut(Symbol.Power, "Shut down " + pc.role.title, "Review the plug afterward", enabled) {
                    panel.confirmation = Confirmation(pc, "shutdown", "Shut down this PC?",
                        "Save your work. The plug stays on. Check for a full shutdown before turning it off in Smart Life.", "")
                }
            }
        }
        state.telemetry?.let { hub ->
            val zone = ZoneId.systemDefault()
            val checked = state.checkedAt.atZone(zone).format(DateTimeFormatter.ofPattern("h:mm:ss a", Locale.US))
            Section("SMART PLUGS", "Checked $checked")
            hub.plugs.forEach { (room, plug) ->
                val name = if (room == "living_room") "Living room" else "Office"
                val relay = when (plug.relay) { "on" -> "On"; "off" -> "Off"; else -> "Unavailable" }
                Row(Modifier.fillMaxWidth().glass().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("$name · $relay", fontWeight = FontWeight.Medium)
                        Text(plug.reading(state.checkedAt, zone), color = ash, fontSize = 13.sp)
                        plug.energyReading(state.checkedAt, zone)?.let { Text(it, color = ash, fontSize = 13.sp) }
                    }
                    if (state.canStart) Button({
                        panel.confirmation = Confirmation(hub, "power_on", "Power on in the $name?",
                            "Check that your PC is plugged in here. Windows 11 starts by default.", room)
                    }, enabled = enabled) { Text("Power on") }
                }
            }
        }
        Section("SHORTCUTS")
        if (games) {
            Shortcut(Symbol.Pad, "Nightjar", if (panel.hostName.isBlank()) "Open library" else
                "Desktop  ·  " + panel.hostName, enabled, true, play)
            if (Role.WINDOWS in panel.config && pc?.streamPort != true && enabled) {
                OutlinedButton({ panel.watch(Role.WINDOWS, playWhenReady = true) }, Modifier.fillMaxWidth()) {
                    Text("Wait for Windows and play")
                }
            }
        }
        Shortcut(Symbol.Plug, "Tap-to-Run", "Smart Life scenes", enabled, click = scenes)
        TextButton(smartLife, Modifier.align(Alignment.CenterHorizontally), enabled = enabled) {
            Text("Open Smart Life")
            Spacer(Modifier.width(8.dp))
            Glyph(Symbol.External, 16, ash)
        }
        if (games) {
            val devices = when (pads) {
                0 -> "No controllers connected"
                1 -> "1 controller connected"
                else -> "$pads controllers connected"
            }
            Text(devices, Modifier.fillMaxWidth().padding(top = 12.dp), textAlign = TextAlign.Center,
                fontSize = 13.sp, color = steel)
        }
    }
}
