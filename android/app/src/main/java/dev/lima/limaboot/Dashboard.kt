package dev.lima.limaboot

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role as ButtonRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.SystemClock
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.time.ZoneId

fun Modifier.glass() = clip(RoundedCornerShape(22.dp))
    .background(Color.White.copy(alpha = .055f))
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
fun Section(title: String, detail: String? = null) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, fontSize = 12.sp, letterSpacing = 1.6.sp, color = ash, fontWeight = FontWeight.Medium)
        if (detail != null) Text(detail, fontSize = 13.sp, color = ash)
    }
}

@Composable
fun Dashboard(panel: Panel, settings: () -> Unit, play: () -> Unit, console: () -> Unit) {
    val enabled = !panel.busy && !panel.waiting
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = useColumns(maxWidth.value, maxHeight.value)
        Column(Modifier.widthIn(max = if (wide) 1024.dp else 540.dp).fillMaxSize()
            .align(Alignment.TopCenter).padding(horizontal = if (wide) 24.dp else 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Glyph(Symbol.Logo, 23)
                Text("limaboot", Modifier.weight(1f).padding(start = 10.dp), fontSize = 21.sp,
                    letterSpacing = (-.7).sp, fontWeight = FontWeight.SemiBold)
                if (Role.WINDOWS in panel.config && panel.shutdownReview == null) {
                    RoundControl(Symbol.Pad, "Console", enabled, console)
                    Spacer(Modifier.width(8.dp))
                }
                if (panel.busy) CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp), strokeWidth = 2.dp)
                else if (!panel.waiting && (panel.config.isNotEmpty() || panel.linked))
                    RoundControl(Symbol.Refresh, "Refresh", click = panel::refresh)
                Spacer(Modifier.width(8.dp))
                RoundControl(Symbol.Settings, "Connections", enabled, settings)
            }
            if (wide) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(38.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Status(panel, settings, play) }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Power(panel) }
                }
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(22.dp))
                    Status(panel, settings, play)
                    Power(panel)
                }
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
            confirmButton = { Button({ panel.confirm(item) }) {
                Text(if (item.action == "disconnect") "PC is off · Disconnect" else "Confirm")
            } }, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
    }
}

@Composable
private fun Action(icon: Symbol, label: String, enabled: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = ButtonRole.Button, onClick = click)
        .heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = if (enabled) Color.White else steel
        Glyph(icon, 21, color)
        Text(label, color = color, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Status(panel: Panel, settings: () -> Unit, play: () -> Unit) {
    val state = panel.state
    val pc = state.pc
    val enabled = !panel.busy && !panel.waiting
    val review = panel.shutdownReview
    val noPC = panel.config.keys.none { it != Role.PLUGS }
    val title = when {
        state.conflict -> "Two systems detected"
        panel.playRequested -> "Waiting for Rubylight"
        panel.waiting -> panel.pendingGoal?.let { "Starting " + it.title } ?: "Connecting…"
        pc != null -> pc.role.title
        noPC -> "Connect a PC"
        panel.busy -> "Checking…"
        state.canStart -> "Outlets off"
        else -> "PC unreachable"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, fontSize = 38.sp, lineHeight = 42.sp, letterSpacing = (-1.3).sp, fontWeight = FontWeight.Medium)
        when {
            state.conflict -> Text("Check the addresses in Connections.", color = ash)
            noPC -> Button(settings, enabled = enabled) { Text("Set up connections") }
            state.canStart && !panel.waiting -> Text("Choose the outlet connected to your PC.", color = ash)
        }
        panel.update?.takeIf { enabled && review == null }?.let { version ->
            val context = LocalContext.current
            TextButton({
                val url = android.net.Uri.parse("https://github.com/RamazanKara/nightjar/releases/tag/v$version")
                if (runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url)) }.isFailure)
                    panel.notice = "Open Nightjar to check for updates."
            }) { Text("Nightjar $version available") }
        }
        if (panel.notice.isNotBlank()) Text(panel.notice, color = ash)
        state.errors.forEach { Text(it, color = ash) }
        if (panel.waiting) {
            if (panel.pendingGoal == Role.WINDOWS && !panel.playRequested) {
                Button(panel::queuePlay) { Text("Play when ready") }
            }
            TextButton(panel::stopWatching) { Text("Stop waiting") }
        }
        if (review != null) {
            Text(review.guidance(state))
            TextButton(panel::dismissReview, enabled = enabled) { Text("Dismiss") }
        } else if (pc != null && !panel.waiting) {
            if (pc.role == Role.WINDOWS) {
                GamingButton("Start gaming", false, enabled = enabled, click = play)
            }
            if (pc.actions.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().glass()) {
                    if ("switch" in pc.actions) {
                        val goal = if (pc.role == Role.FEDORA) "Windows 11" else "Fedora"
                        Action(Symbol.Refresh, "Switch to $goal", enabled) {
                            panel.confirmation = Confirmation(pc, "switch", "Restart into $goal?",
                                "Save your work. This ends the current session.", "")
                        }
                    }
                    if ("shutdown" in pc.actions) {
                        if ("switch" in pc.actions) HorizontalDivider(Modifier.padding(horizontal = 18.dp))
                        Action(Symbol.Power, "Shut down", enabled) {
                            panel.confirmation = Confirmation(pc, "shutdown", "Shut down this PC?",
                                "Save your work. The outlet will stay on.", "")
                        }
                    }
                }
            }
        } else if (enabled && !noPC && !state.conflict && !state.canStart) {
            if (panel.offerVpn) {
                val context = LocalContext.current
                OutlinedButton({
                    if (runCatching { context.startActivity(panel.connectIntent()) }.isFailure)
                        panel.notice = "Check your Tailscale connection."
                }) { Text("Connect Tailscale") }
            } else OutlinedButton({ panel.watch() }) { Text("Wait for PC") }
        }
    }
}

@Composable
private fun Power(panel: Panel) {
    val state = panel.state
    val hub = state.telemetry ?: return
    val zone = ZoneId.systemDefault()
    val checked = state.checkedAt.atZone(zone).format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
    val enabled = !panel.busy && !panel.waiting
    Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section("OUTLETS", "Checked $checked")
        Column(Modifier.fillMaxWidth().glass()) {
            rooms.forEachIndexed { index, room ->
                val plug = hub.plugs[room] ?: return@forEachIndexed
                val name = roomTitle(room)
                val relay = when (plug.relay) { "on" -> "On"; "off" -> "Off"; else -> "Unavailable" }
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp))
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(name, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Text(relay, color = ash)
                    }
                    if (plug.relay == "on") {
                        val watts = plug.watts
                        if (plug.cloud && watts != null) {
                            Text(String.format(Locale.US, "%.1f W", watts), fontSize = 26.sp, lineHeight = 32.sp)
                            panel.energy[room]?.let { window ->
                                val minutes = java.time.Duration.between(window.start, window.end).toMinutes()
                                if (minutes > 0) Text(String.format(Locale.US, "Est. %.3f kWh in %d min",
                                    window.wh / 1000, minutes), color = ash, fontSize = 14.sp)
                            }
                        } else {
                            Text(plug.reading(state.checkedAt, zone), color = ash)
                            plug.energyReading(state.checkedAt, zone)?.let { Text(it, color = ash, fontSize = 14.sp) }
                        }
                    }
                    if (state.canStart && panel.shutdownReview == null) {
                        Button({
                            panel.confirmation = Confirmation(hub, "power_on", "Power on · $name?",
                                "Check that the PC is plugged in here. Windows 11 starts by default.", room)
                        }, enabled = enabled) { Text("Power on") }
                    }
                    if (panel.shutdownReview?.eligible(state, room) == true) {
                        OutlinedButton({
                            panel.confirmation = Confirmation(hub, "disconnect", "Disconnect $name?",
                                "Only confirm after independently checking the PC is fully shut down. Sleep, updates and restarts can also draw little power.", room)
                        }, enabled = enabled) { Text("Disconnect outlet") }
                    }
                }
            }
        }
    }
}
