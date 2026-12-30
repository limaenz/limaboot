package dev.lima.limaboot

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.time.ZoneId

// The dashboard never receives credentials or a direct connection to a power service.
internal interface DashboardPort {
    val configured: Set<Role>
    val state: Snapshot
    val hostName: String
    val linked: Boolean
    val energy: Map<String, EnergyWindow>
    val offerVpn: Boolean
    val busy: Boolean
    val waiting: Boolean
    val pendingGoal: Role?
    val shutdownReview: ShutdownReview?
    var confirmation: Confirmation?
    var notice: String
    fun connectIntent(): android.content.Intent
    fun connecting()
    fun refresh()
    fun waitForPc()
    fun stopWatching()
    fun dismissReview()
    fun confirm(item: Confirmation)
}

fun Modifier.glass() = clip(RoundedCornerShape(22.dp))
    .background(Color.White.copy(alpha = .055f))
    .border(1.dp, hairline, RoundedCornerShape(22.dp))

@Composable
fun RoundControl(icon: Symbol, label: String, enabled: Boolean = true, click: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .055f))
        .border(1.dp, hairline, CircleShape)
        .then(if (enabled) Modifier.padSelect(click) else Modifier)
        .clickable(enabled = enabled, role = ButtonRole.Button, onClickLabel = label, onClick = click)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Glyph(icon, 21, if (enabled) Color.White else steel)
    }
}

/** Takes the place of Refresh, so the header never moves. */
@Composable
private fun RoundProgress() {
    Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .055f))
        .border(1.dp, hairline, CircleShape), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    }
}

/** An action in progress. It replaces the title until there is a result. */
internal fun DashboardPort.progress() = notice.takeIf { busy && it.endsWith("…") }

@Composable
fun Section(title: String, detail: String? = null) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, fontSize = 12.sp, letterSpacing = 1.6.sp, color = ash, fontWeight = FontWeight.Medium)
        if (detail != null) Text(detail, fontSize = 13.sp, color = ash)
    }
}

@Composable
internal fun Dashboard(panel: DashboardPort, dex: Boolean, pads: Int,
                       settings: () -> Unit, play: (Confirmation?) -> Unit) {
    val enabled = !panel.busy && !panel.waiting && panel.confirmation == null
    val selection = remember(panel.state.startRoute(), dex) { mutableStateOf<String?>(null) }
    var displayMenu by remember(dex) { mutableStateOf(false) }
    var fit by remember(dex) { mutableStateOf(false) }
    if (fit) {
        DisplayFit { fit = false }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().enterPanel().safeDrawingPadding()) {
        val wide = useColumns(maxWidth.value, maxHeight.value) && panel.state.telemetry != null
        val spacious = dex && wide && maxWidth >= 960.dp && maxHeight >= 600.dp
        if (dex && maxWidth > maxHeight) VantaBackdrop()
        if (displayMenu) {
            val done = { displayMenu = false }
            val size = constraints
            DisplayMenu(size.maxWidth, size.maxHeight, pads, done) { done(); fit = true }
            return@BoxWithConstraints
        }
        Column(Modifier.widthIn(max = if (spacious) 1520.dp else if (wide) 1024.dp else 540.dp)
            .fillMaxSize().align(Alignment.TopCenter)
            .padding(horizontal = if (spacious) 64.dp else 20.dp, vertical = if (spacious) 48.dp else 6.dp)) {
            FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center,
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(Symbol.Logo, 24)
                Text("limaboot", Modifier.weight(1f).widthIn(min = 90.dp),
                    fontSize = 21.sp, letterSpacing = (-.7).sp, fontWeight = FontWeight.SemiBold)
                if (dex) {
                    RoundControl(Symbol.Monitor, "Display and controls", enabled) { displayMenu = true }
                }
                if (panel.busy || panel.waiting) RoundProgress()
                else if (enabled && (panel.configured.isNotEmpty() || panel.linked))
                    RoundControl(Symbol.Refresh, "Refresh", click = panel::refresh)
                RoundControl(Symbol.Settings, "Connections", enabled, settings)
            }
            if (wide) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (spacious) 92.dp else 28.dp),
                    verticalAlignment = if (spacious) Alignment.CenterVertically else Alignment.Top) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Status(panel, dex, spacious, settings, selection, play)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Power(panel) }
                }
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Status(panel, dex, false, settings, selection, play)
                    Power(panel)
                }
            }
        }
    }
}

@Composable
internal fun ConfirmAction(panel: DashboardPort) {
    panel.confirmation?.let { item ->
        val dismiss = { panel.confirmation = null }
        LaunchedEffect(item) {
            delay((item.createdAt + 30_000L - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if (panel.confirmation === item) {
                dismiss()
                panel.notice = "Confirmation expired."
            }
        }
        ConfirmDialog(item.title, item.detail,
            when (item.action) {
                "disconnect" -> "PC is off · Disconnect"
                "restart" -> "PC is off · Restart"
                else -> "Confirm"
            }, dismiss) {
            panel.confirm(item)
        }
    }
}

@Composable
internal fun ConfirmDialog(title: String, detail: String, label: String, dismiss: () -> Unit, accept: () -> Unit) {
    val cancel = remember { FocusRequester() }
    AlertDialog(onDismissRequest = dismiss, modifier = Modifier.padBack(dismiss), title = { Text(title) }, text = { Text(detail) },
        confirmButton = { Button(accept, Modifier.padSelect(accept)) { Text(label) } },
        dismissButton = {
            TextButton(dismiss, Modifier.focusRequester(cancel).padSelect(dismiss)) { Text("Cancel") }
            InitialFocus(cancel, true)
        })
}

@Composable
private fun Action(icon: Symbol, label: String, enabled: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (enabled) Modifier.padSelect(click) else Modifier).clickable(enabled = enabled, role = ButtonRole.Button, onClick = click)
        .heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = if (enabled) Color.White else steel
        Glyph(icon, 21, color)
        Text(label, color = color, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Status(panel: DashboardPort, dex: Boolean, spacious: Boolean, settings: () -> Unit,
                   selection: MutableState<String?>, play: (Confirmation?) -> Unit) {
    val state = panel.state
    val pc = state.pc
    val enabled = !panel.busy && !panel.waiting && panel.confirmation == null
    val review = panel.shutdownReview
    val noPC = panel.configured.none { it != Role.PLUGS }
    val route = state.startRoute()
    var room by selection
    val progress = panel.progress()
    val title = when {
        progress != null -> progress
        state.conflict -> "Two systems detected"
        review != null && review.accepted -> "Shutdown requested"
        review != null -> "Check the PC"
        panel.waiting -> panel.pendingGoal?.let { "Starting " + it.title } ?: "Connecting…"
        pc != null -> pc.role.title
        noPC && !state.canStart -> "Connect a PC"
        panel.busy -> "Checking…"
        state.canStart -> "Outlets off"
        else -> "PC unreachable"
    }
    Column(Modifier.fillMaxWidth().animateContentSize().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        androidx.compose.animation.AnimatedContent(title, label = "PC state") {
            Text(it, fontSize = if (spacious) 62.sp else 35.sp, lineHeight = if (spacious) 70.sp else 40.sp,
                letterSpacing = (-1.3).sp, fontWeight = FontWeight.Medium)
        }
        if (progress != null) return@Column
        when {
            state.conflict -> Text("Check the addresses in Connections.", color = ash)
            noPC && !state.canStart -> Button(settings, enabled = enabled) { Text("Set up connections") }
            state.canStart && !panel.waiting && review == null -> {
                Text("Where is the PC plugged in?", color = ash)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rooms.forEach { id ->
                        FilterChip(room == id, { room = id }, { Text(roomTitle(id)) },
                            modifier = if (enabled) Modifier.padSelect { room = id } else Modifier, enabled = enabled)
                    }
                }
            }
        }
        if (dex) DependencyStatus()
        if (panel.notice.isNotBlank()) Text(panel.notice, color = ash)
        // A system that is starting or shutting down answers without its service for a while.
        val changing = panel.waiting || review?.accepted == true
        state.errors.filterNot { changing && it.endsWith(NO_SERVICE) }.forEach { Text(it, color = ash) }
        if (panel.waiting) {
            PlainButton("Stop waiting", click = panel::stopWatching)
            return@Column
        }
        if (review != null) {
            Text(review.guidance(state))
            PlainButton("Done", enabled = enabled, click = panel::dismissReview)
            return@Column
        }
        val selected = room
        if (dex && Role.WINDOWS in panel.configured && route != StartRoute.BLOCKED && (!panel.offerVpn || route !in listOf(StartRoute.WAIT, StartRoute.RESTART))) {
            val focus = remember { FocusRequester() }
            val ready = enabled && (route != StartRoute.OUTLET || selected != null)
            if (ready && panel.hostName.isNotBlank()) InitialFocus(focus, true)
            if (panel.hostName.isBlank()) PlainButton("Set up Nightjar", enabled = enabled, click = settings)
            else {
                if (route == StartRoute.WAIT) Text(
                    if (state.hub?.plugs?.values?.any { it.relay == "on" } == true)
                        "Outlet on. Gaming will wait for Windows."
                    else "Gaming will wait for Windows. Power stays unchanged.", color = ash)
                GamingButton("Start gaming", false, Modifier.focusRequester(focus), ready) {
                    play(when (route) {
                        StartRoute.OUTLET -> powerRequest(requireNotNull(state.hub), requireNotNull(selected), true)
                        StartRoute.RESTART -> restartRequest(requireNotNull(state.hub), requireNotNull(state.restartRoom), true)
                        StartRoute.SWITCH -> Confirmation(requireNotNull(pc), "switch", "Restart into Windows?",
                            "Save your work in Fedora first. Nightjar will open Desktop.", "", playAfter = true)
                        else -> null
                    })
                }
            }
        }
        if (!noPC && !panel.offerVpn && pc == null && !state.conflict && state.errors.isEmpty()) {
            val hub = state.hub
            val resting = state.restartRoom
            if (hub != null && resting != null) {
                val restart = { panel.confirmation = restartRequest(hub, resting, false) }
                Text(String.format(Locale.US, "%s · %.1f W reported · %.0f W limit",
                    roomTitle(resting), hub.plugs.getValue(resting).watts, RESTING_WATTS), color = ash)
                PlainButton("Restart outlet", enabled = enabled, click = restart)
            } else if (hub?.restartDeferred == true && state.poweredRoom?.let { hub.plugs[it]?.watts.resting() } == true) {
                Text("Restart is paused for five minutes after a power request.", color = ash)
            } else if (hub != null && state.poweredRoom?.let { hub.plugs[it]?.watts.resting() } == false) Text(String.format(Locale.US,
                "Restart outlet appears at %.0f W or less.", RESTING_WATTS), color = ash)
        }
        if (state.canStart && state.hub != null) {
            val power = { selected?.let { panel.confirmation = powerRequest(state.hub, it, false) }; Unit }
            Button(power, Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .then(if (enabled && selected != null) Modifier.padSelect(power) else Modifier),
                enabled = enabled && selected != null) {
                Text("Power on")
            }
        } else if (pc != null) {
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
                PlainButton("Connect Tailscale") {
                    if (runCatching { context.startActivity(panel.connectIntent()) }.isSuccess) panel.connecting()
                    else panel.notice = "Check your Tailscale connection."
                }
            } else if (!dex || Role.WINDOWS !in panel.configured) PlainButton("Wait for PC") { panel.waitForPc() }
        }
    }
}

@Composable
private fun Power(panel: DashboardPort) {
    val state = panel.state
    val hub = state.telemetry ?: return
    val zone = ZoneId.systemDefault()
    val clock = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) CLOCK_24 else CLOCK_12
    val checked = state.checkedAt.atZone(zone).format(DateTimeFormatter.ofPattern(clock, Locale.US))
    val enabled = !panel.busy && !panel.waiting
    Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section("OUTLETS", "Checked $checked")
        Column(Modifier.fillMaxWidth().glass().animateContentSize()) {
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
                            Text(plug.reading(state.checkedAt, zone, clock), color = ash)
                            plug.energyReading(state.checkedAt, zone, clock)?.let { Text(it, color = ash, fontSize = 14.sp) }
                        }
                    }
                    if (panel.shutdownReview?.eligible(state, room) == true) {
                        PlainButton("Disconnect outlet", enabled = enabled) {
                            panel.confirmation = Confirmation(hub, "disconnect", "Disconnect $name?",
                                "Only confirm after independently checking the PC is fully shut down. Sleep, updates and restarts can also draw little power.", room)
                        }
                    }
                }
            }
        }
    }
}


private fun powerRequest(hub: Host, room: String, play: Boolean) =
    Confirmation(hub, "power_on", "Power on · ${roomTitle(room)}?",
        if (play) "Windows will start, then Nightjar will open Desktop."
        else "Windows will start on this PC.", room, playAfter = play)

private fun restartRequest(hub: Host, room: String, play: Boolean) =
    Confirmation(hub, "restart", "Is the PC fully off? · ${roomTitle(room)}",
        String.format(Locale.US, "Reported %.1f W (limit %.0f W). Power will turn off for at least 10 seconds, then return after verification.%s " +
            "Verify full shutdown first. Readings can be stale. Cutting power during sleep or updates can lose data.",
            hub.plugs[room]?.watts, RESTING_WATTS, if (play) " Nightjar will then open Desktop." else ""),
        room, playAfter = play)
