package dev.lima.limaboot

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role as ButtonRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    /** Where the PC last answered from. It only preselects a room. */
    val homeRoom: String?
    val quiet: Map<String, Quiet>
    /** Milliseconds in which a recent power request can still explain a silent PC. */
    val guardLeft: Long
    /** Seconds until an outlet may lose power. Null when nothing can be canceled. */
    val countdown: Int?
    val stepDetail: String
    /** The confirmed steps and the one in progress. */
    val steps: Steps?
    val watchStarted: Long
    fun cancelCheck()
    fun dismissReview()
    fun confirm(item: Confirmation)
}

internal data class Steps(val items: List<String>, val at: Int)

// Opaque, so the backdrop lines never cross a value or a label.
fun Modifier.glass() = clip(RoundedCornerShape(22.dp))
    .background(card)
    .border(1.dp, hairline, RoundedCornerShape(22.dp))

@Composable
fun RoundControl(icon: Symbol, label: String, enabled: Boolean = true, click: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(card)
        .border(1.dp, hairline, CircleShape).focusRing(CircleShape)
        .then(if (enabled) Modifier.padSelect(click) else Modifier)
        .clickable(enabled = enabled, role = ButtonRole.Button, onClickLabel = label, onClick = click)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Glyph(icon, 21, if (enabled) Color.White else steel)
    }
}

/** Takes the place of Refresh, so the header never moves. */
@Composable
private fun RoundProgress() {
    Box(Modifier.size(48.dp).clip(CircleShape).background(card)
        .border(1.dp, hairline, CircleShape), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    }
}

/** An action in progress. It replaces the title until there is a result. */
internal fun DashboardPort.progress() = notice.takeIf { busy && it.endsWith("…") }?.removeSuffix("…")

/** What the step in progress means for the power. */
internal fun DashboardPort.progressDetail() =
    countdown?.let { "No system has answered. $it s left. Power is unchanged." } ?: stepDetail.ifBlank { null }

internal data class Summary(val title: String, val detail: String?, val tone: Tone?)

/** The live title, the line that explains it and what it asks from the user. */
internal fun DashboardPort.summary(dex: Boolean): Summary {
    val state = state
    val pc = state.pc
    val review = shutdownReview
    val noPC = configured.none { it != Role.PLUGS }
    val on = state.hub?.plugs.orEmpty().filterValues { it.relay == "on" }
    val loaded = on.filterValues { (it.watts ?: 0.0) > HOST_WATTS }.keys.singleOrNull()
    // Readings are fine, there are just too few of them so far.
    val measuring = on.isNotEmpty() && on.keys.all { state.cutHold(it) == null }
    return when {
        progress() != null -> Summary(progress()!!, progressDetail(), Tone.WORKING)
        state.conflict -> Summary("Two systems detected", "Check the addresses in Connections.", Tone.ATTENTION)
        review?.accepted == true -> Summary("Shutting down ${review.system.title}",
            "The outlet stays on. You can turn it off here once the PC is off.", Tone.WORKING)
        review != null -> Summary("Check the PC", "The shutdown was not confirmed. The outlet was left on.", Tone.ATTENTION)
        waiting -> Summary(pendingGoal?.let { "Starting " + it.title } ?: "Waiting for the PC", null, Tone.WORKING)
        pc != null -> Summary(pc.role.title, state.hostRoom()?.let { "Running in the ${roomTitle(it).lowercase(Locale.US)}" },
            if (state.errors.any { it != OUTLETS_DOWN }) Tone.ATTENTION else Tone.ON)
        noPC && !state.canStart -> Summary("Connect a PC", "Add the Windows and Fedora services to see and start the PC.", null)
        busy && state.hub == null -> Summary("Checking the PC", null, Tone.WORKING)
        offerVpn -> Summary("VPN is off", "limaboot cannot see the PC without Tailscale. Power is unchanged.", Tone.ATTENTION)
        state.errors.any { it != OUTLETS_DOWN } ->
            Summary("PC not ready", if (state.errors.any { it.endsWith(NO_SERVICE) })
                "The PC answers, but its limaboot service does not. After a start or sign-in it can take a minute."
                else "Check this service in Connections before starting the PC.", Tone.ATTENTION)
        state.canStart -> Summary("Power is off", "Both outlets are off. Turning one on starts the PC.", Tone.READY)
        state.looksOff(quiet) -> Summary("PC looks off",
            if (on.size == 1) "No system answers and its outlet stayed idle." else "No system answers and both outlets stayed idle.",
            Tone.READY)
        loaded != null -> Summary("PC not responding", String.format(Locale.US,
            "%s draws %.0f W, so the PC may be starting. If it stays silent, hold its power button until it turns off.",
            roomTitle(loaded), state.hub?.plugs?.get(loaded)?.watts), Tone.ATTENTION)
        measuring -> Summary("Checking the PC", "No system answers. 30 seconds of idle readings show whether it is off.", Tone.WORKING)
        state.hub == null -> Summary("PC not responding",
            if (dex) "Start gaming waits for Windows. Power is unchanged." else "Turn the PC on, then wait for it here.", Tone.ATTENTION)
        guardLeft > 0 -> Summary("PC may be starting",
            "A power request was just sent. The PC can take a few minutes to answer.", Tone.WORKING)
        else -> Summary("PC not responding",
            "Without a power reading, limaboot cannot tell whether the PC is off. Check it before you start.", Tone.ATTENTION)
    }
}

/** What the main button does in this room. */
internal fun DashboardPort.plan(room: String?): String? {
    val name = room?.let(::roomTitle)
    return when (state.startRoute(room)) {
        StartRoute.CHOOSE -> "Select a room to start the PC."
        StartRoute.OUTLET -> "$name turns on and the PC starts."
        StartRoute.RESTART -> "$name turns off for 10 seconds, then on. That starts a PC that was shut down."
        StartRoute.WAIT -> room?.let { state.cutHold(it) }?.let { it.reason(state, room, guardLeft) + " limaboot will wait for the PC." }
        else -> null
    }
}

/** Why an outlet stays on. */
internal fun Hold.reason(state: Snapshot, room: String?, guardLeft: Long): String = when (this) {
    Hold.CONFLICT -> "Outlets are protected while two systems answer."
    Hold.RUNNING -> "Outlets are protected while ${state.pc?.role?.title ?: "the PC"} is running."
    Hold.SERVICE -> "Outlets are protected until the services answer without errors."
    Hold.CLOUD -> "The outlet service did not answer."
    Hold.INDIRECT -> "This service can only turn outlets on."
    Hold.OFF -> "Already off."
    Hold.OFFLINE -> "Offline. Check its Wi-Fi."
    Hold.VPN -> "Outlets are protected while the VPN is off."
    Hold.SETUP -> "Outlets are protected until Windows and Fedora are both set up."
    Hold.UNREAD -> "No power reading, so it stays on."
    Hold.LOADED -> (room?.let { roomTitle(it) + " is in use" } ?: "In use") + ", so it stays on."
    Hold.GRACE -> "Outlets are protected for ${(guardLeft / 60_000 + 1).coerceIn(1, 5)} min after a power request."
}

/** These protect both outlets at once, so one line covers them. */
private val shared = setOf(Hold.CONFLICT, Hold.RUNNING, Hold.SERVICE, Hold.INDIRECT, Hold.VPN, Hold.SETUP, Hold.GRACE)

@Composable
fun Section(title: String, detail: String? = null) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, fontSize = 13.sp, letterSpacing = 1.4.sp, color = ash, fontWeight = FontWeight.Medium)
        if (detail != null) Text(detail, fontSize = 13.sp, color = ash)
    }
}

@Composable
internal fun Dashboard(panel: DashboardPort, dex: Boolean, pads: Int,
                       settings: () -> Unit, play: (Confirmation?) -> Unit) {
    val enabled = !panel.busy && !panel.waiting && panel.confirmation == null
    // A new relay state can mean another room, so an old choice must not survive it.
    val relays = panel.state.hub?.plugs?.mapValues { it.value.relay }
    val picked = remember(relays, dex) { mutableStateOf<String?>(null) }
    var displayMenu by remember(dex) { mutableStateOf(false) }
    var fit by remember(dex) { mutableStateOf(false) }
    if (fit) {
        DisplayFit { fit = false }
        return
    }
    if (displayMenu) {
        val done = { displayMenu = false }
        DisplayMenu(pads, done) { done(); fit = true }
        return
    }
    Box(Modifier.fillMaxSize().enterPanel()) {
        Frame(dex, header = {
            Brand()
            if (dex) RoundControl(Symbol.Monitor, "Display and controls", enabled) { displayMenu = true }
            if (panel.busy || panel.waiting) RoundProgress()
            else if (enabled && (panel.configured.isNotEmpty() || panel.linked))
                RoundControl(Symbol.Refresh, "Refresh", click = panel::refresh)
            RoundControl(Symbol.Settings, "Connections", enabled, settings)
        }, side = { Power(panel) }) {
            Status(panel, dex, enabled, settings, picked, play)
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
        ConfirmDialog(item.title, item.detail, when (item.action) {
            "turn_off" -> "PC is off · Turn off"
            "restart" -> "PC is off · Restart"
            "power_on" -> "Turn on"
            "shutdown" -> "Shut down"
            else -> "Restart"
        }, dismiss, item.steps, danger = item.action in cuts || item.action == "shutdown") { panel.confirm(item) }
    }
}

@Composable
internal fun ConfirmDialog(title: String, detail: String, label: String, dismiss: () -> Unit,
                           steps: List<String> = emptyList(), danger: Boolean = true, accept: () -> Unit) {
    val cancel = remember { FocusRequester() }
    // A dialog is a separate window, which would fall back to the small desktop scale.
    val density = LocalDensity.current
    Dialog(dismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalDensity provides density) {
            Column(Modifier.padding(20.dp).widthIn(max = 560.dp).fillMaxWidth().padBack(dismiss)
                .clip(RoundedCornerShape(28.dp)).background(raised)
                .border(1.dp, hairline, RoundedCornerShape(28.dp))
                .verticalScroll(rememberScrollState()).padding(28.dp)) {
                Text(title, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-.5).sp, fontWeight = FontWeight.Medium)
                Text(detail, Modifier.padding(top = 12.dp), color = ash, fontSize = 16.sp, lineHeight = 24.sp)
                if (steps.isNotEmpty()) StepList(Steps(steps, -1), Modifier.padding(top = 20.dp))
                Spacer(Modifier.height(24.dp))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlainButton("Cancel", Modifier.weight(1f).widthIn(min = 130.dp).focusRequester(cancel), click = dismiss)
                    Button(accept, Modifier.weight(1.4f).widthIn(min = 200.dp).heightIn(min = 56.dp)
                        .focusRing(CircleShape, true).padSelect(accept),
                        colors = if (danger) ButtonDefaults.buttonColors(coral, Color.Black) else ButtonDefaults.buttonColors()) {
                        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            InitialFocus(cancel, true)
        }
    }
}

/** The same steps before the confirmation and while they run, so the user always knows what comes next. */
@Composable
internal fun StepList(steps: Steps, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        steps.items.forEachIndexed { index, step ->
            val done = index < steps.at
            val current = index == steps.at
            Row(Modifier.semantics(true) { if (steps.at >= 0) stateDescription = if (done) "Done" else if (current) "In progress" else "Next" },
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(if (current) sky else Color.Transparent)
                    .border(1.5.dp, if (done) mint else if (current) sky else steel, CircleShape), contentAlignment = Alignment.Center) {
                    if (done) Glyph(Symbol.Check, 16, mint)
                    else Text("${index + 1}", color = if (current) Color.Black else ash, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(step, Modifier.weight(1f), color = if (current || steps.at < 0) Color.White else ash, fontSize = 16.sp, lineHeight = 22.sp)
            }
        }
    }
}

@Composable
internal fun Note(text: String, tone: Tone) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 2.dp)) { Glyph(tone.symbol, 18, tone.ink) }
        Text(text, Modifier.weight(1f))
    }
}

@Composable
private fun Action(icon: Symbol, label: String, enabled: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().focusRing(RoundedCornerShape(22.dp))
        .then(if (enabled) Modifier.padSelect(click) else Modifier).clickable(enabled = enabled, role = ButtonRole.Button, onClick = click)
        .heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = if (enabled) Color.White else steel
        Glyph(icon, 21, color)
        Text(label, color = color, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Status(panel: DashboardPort, dex: Boolean, enabled: Boolean, settings: () -> Unit,
                   picked: MutableState<String?>, play: (Confirmation?) -> Unit) {
    val state = panel.state
    val pc = state.pc
    val review = panel.shutdownReview
    val noPC = panel.configured.none { it != Role.PLUGS }
    val (title, detail, tone) = panel.summary(dex)
    Headline(title, detail ?: if (panel.waiting) waitingFor(panel.watchStarted) else null, tone)
    if (panel.progress() != null) {
        StepProgress(panel)
        if (panel.countdown != null) {
            val cancel = remember { FocusRequester() }
            PlainButton("Cancel", Modifier.focusRequester(cancel), click = panel::cancelCheck)
            if (dex) InitialFocus(cancel, true)
        }
        return
    }
    if (dex) DependencyStatus()
    if (panel.notice.isNotBlank()) Text(panel.notice, color = ash)
    // A system that is starting or shutting down answers without its service for a while.
    val changing = panel.waiting || review?.accepted == true
    state.errors.filterNot { it == OUTLETS_DOWN || (changing && it.endsWith(NO_SERVICE)) }.forEach { Note(it, Tone.ATTENTION) }
    if (panel.waiting) return PlainButton("Stop waiting", click = panel::stopWatching)
    if (review != null) return PlainButton("Done", enabled = enabled, click = panel::dismissReview)
    if (noPC && !state.canStart) return MainButton("Set up connections", dex, enabled, click = settings)

    val choices = state.choices()
    val room = (picked.value ?: state.suggestedRoom(panel.homeRoom))?.takeIf { it in choices }
    val route = state.startRoute(room)
    if (choices.isNotEmpty() && (!panel.offerVpn || route == StartRoute.OUTLET)) {
        Spacer(Modifier.height(4.dp))
        Text("Where is the PC plugged in?", fontSize = 18.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val ask = remember { FocusRequester() }
            choices.forEachIndexed { index, id ->
                RoomChip(roomTitle(id), room == id, enabled, if (index == 0) Modifier.focusRequester(ask) else Modifier) { picked.value = id }
            }
            // The room is the first thing to decide, so a controller starts there.
            if (dex && enabled && route == StartRoute.CHOOSE) InitialFocus(ask, true)
        }
    }
    if (!panel.offerVpn || route == StartRoute.OUTLET) panel.plan(room)?.let { Text(it, color = ash) }

    val hub = state.hub
    fun request(play: Boolean): Confirmation? = when (route) {
        StartRoute.OUTLET -> powerRequest(requireNotNull(hub), requireNotNull(room), play)
        StartRoute.RESTART -> cutRequest(requireNotNull(hub), requireNotNull(room), "restart", play)
        StartRoute.SWITCH -> Confirmation(requireNotNull(pc), "switch", "Restart into Windows?",
            "Save your work in Fedora first. Nightjar will open Desktop.", "", playAfter = true)
        else -> null
    }
    if (panel.offerVpn && pc == null) {
        val context = LocalContext.current
        MainButton("Connect Tailscale", dex && route != StartRoute.OUTLET, enabled) {
            if (runCatching { context.startActivity(panel.connectIntent()) }.isSuccess) panel.connecting()
            else panel.notice = "Check your Tailscale connection."
        }
    }
    val powered = route == StartRoute.OUTLET || route == StartRoute.RESTART
    val gaming = dex && Role.WINDOWS in panel.configured && route != StartRoute.BLOCKED && (!panel.offerVpn || pc != null || powered)
    if (gaming) {
        val focus = remember { FocusRequester() }
        val ready = enabled && route != StartRoute.CHOOSE
        if (panel.hostName.isBlank()) MainButton("Set up Nightjar", true, enabled, click = settings)
        else {
            if (ready) InitialFocus(focus, true)
            GamingButton("Start gaming", false, Modifier.focusRequester(focus), ready) { play(request(true)) }
        }
    }
    if (powered || route == StartRoute.CHOOSE) {
        val start = { panel.confirmation = request(false) }
        if (gaming) PlainButton("Start PC only", enabled = enabled && powered, click = start)
        else MainButton("Start PC", dex, enabled && powered, click = start)
    } else if (pc == null && !panel.offerVpn && !gaming && !state.conflict)
        PlainButton("Wait for PC", enabled = enabled, click = panel::waitForPc)

    if (pc != null && pc.actions.isNotEmpty()) Column(Modifier.fillMaxWidth().glass()) {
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

@Composable
internal fun StepProgress(panel: DashboardPort) {
    val bar = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(6.dp)
    // A known duration shows how much is left. It also redraws once per second instead of on every frame.
    val left = panel.countdown
    if (left != null) LinearProgressIndicator({ 1f - left * 1000f / QUIET_MILLIS }, bar, trackColor = hairline)
    else LinearProgressIndicator(bar, trackColor = hairline)
    panel.steps?.let { StepList(it) }
}

@Composable
internal fun waitingFor(start: Long): String {
    val seconds = elapsed(start)
    return String.format(Locale.US, "Checking every few seconds · %d:%02d. Stops after %d minutes.",
        seconds / 60, seconds % 60, WATCH_LIMIT / 60_000)
}

@Composable
private fun RoomChip(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier, click: () -> Unit) {
    val ink = when { !enabled -> steel; selected -> Color.Black; else -> Color.White }
    Row(modifier.heightIn(min = 48.dp).clip(CircleShape)
        .background(if (selected) (if (enabled) sky else raised) else card)
        .border(1.dp, if (!enabled) hairline else if (selected) sky else steel, CircleShape).focusRing(CircleShape)
        .then(if (enabled) Modifier.padSelect(click) else Modifier)
        .selectable(selected, enabled = enabled, role = ButtonRole.RadioButton, onClick = click)
        .padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (selected) Glyph(Symbol.Check, 16, ink)
        Text(label, color = ink, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}

@Composable
internal fun Power(panel: DashboardPort) {
    val state = panel.state
    val telemetry = state.telemetry
    val clock = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) CLOCK_24 else CLOCK_12
    val zone = ZoneId.systemDefault()
    Section("OUTLETS", telemetry?.let {
        "Checked " + state.checkedAt.atZone(zone).format(DateTimeFormatter.ofPattern(clock, Locale.US))
    })
    Column(Modifier.fillMaxWidth().glass().animateContentSize()) {
        if (telemetry == null) {
            Text(when {
                !panel.linked && Role.PLUGS !in panel.configured -> "Not linked. Link the outlets in Connections to start the PC from here."
                panel.busy && OUTLETS_DOWN !in state.errors -> "Checking the outlets…"
                else -> "The outlet service did not answer. Power is unchanged."
            }, Modifier.padding(18.dp), color = ash)
            return@Column
        }
        rooms.filter { it in telemetry.plugs }.forEachIndexed { index, room ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp))
            Outlet(panel, room, telemetry.plugs.getValue(room), zone, clock)
        }
        val hold = rooms.firstNotNullOfOrNull { id -> state.cutHold(id)?.takeIf { it in shared } }
        if (hold != null && telemetry.plugs.values.any { it.relay == "on" }) {
            HorizontalDivider(Modifier.padding(horizontal = 18.dp))
            Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(Symbol.Lock, 18, ash)
                Text(hold.reason(state, null, panel.guardLeft), color = ash, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun Outlet(panel: DashboardPort, room: String, plug: Plug, zone: ZoneId, clock: String) {
    val state = panel.state
    val hub = state.hub
    val name = roomTitle(room)
    val enabled = !panel.busy && !panel.waiting && panel.confirmation == null
    val watts = plug.watts?.takeIf { plug.relay == "on" && plug.cloud && it.isFinite() && it >= 0 }
    val hold = state.cutHold(room)
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(when {
                watts != null -> String.format(Locale.US, "%.1f W", watts)
                plug.relay == "on" -> "On"
                plug.relay == "off" -> "Off"
                else -> "Offline"
            }, fontSize = 28.sp, lineHeight = 34.sp, color = if (plug.relay == "off") ash else Color.White)
            val line = when {
                watts != null -> if (watts.resting()) "On · idle" else "On · in use"
                plug.relay == "on" && plug.cloud -> "No power reading"
                plug.relay == "on" -> plug.reading(state.checkedAt, zone, clock)
                plug.relay == "off" -> null
                else -> "Check its Wi-Fi"
            }
            val tone = when {
                watts != null -> Tone.ON.takeUnless { watts.resting() }
                (plug.relay == "on" && plug.cloud) || plug.relay !in setOf("on", "off") -> Tone.ATTENTION
                else -> null
            }
            if (line != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tone != null) Glyph(tone.symbol, 15, tone.ink)
                Text(line, color = tone?.ink ?: ash, fontSize = 15.sp)
            }
            if (plug.relay == "on") plug.energyReading(state.checkedAt, zone, clock)?.let { Text(it, color = ash, fontSize = 14.sp) }
            panel.energy[room]?.takeIf { watts != null }?.let { window ->
                val minutes = java.time.Duration.between(window.start, window.end).toMinutes()
                if (minutes > 0) Text(String.format(Locale.US, "Est. %.3f kWh in %d min",
                    window.wh / 1000, minutes), color = ash, fontSize = 14.sp)
            }
        }
        if (hub != null && hold == null) OutletButton("Turn off", name, enabled) {
            panel.confirmation = cutRequest(hub, room, "turn_off", false)
        } else if (hub != null && state.canTurnOn(room)) OutletButton("Turn on", name, enabled) {
            panel.confirmation = powerRequest(hub, room, false)
        }
    }
}

@Composable
private fun OutletButton(label: String, name: String, enabled: Boolean, click: () -> Unit) {
    OutlinedButton(click, Modifier.heightIn(min = 52.dp).focusRing(CircleShape).then(if (enabled) Modifier.padSelect(click) else Modifier)
        .semantics { contentDescription = "$label $name" }, enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White, disabledContentColor = steel),
        border = BorderStroke(1.dp, if (enabled) steel else hairline)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** Names the outlet that stays as it is, and warns when the PC could be plugged in there. */
private fun others(hub: Host, room: String): String {
    val other = rooms.single { it != room }
    val watts = hub.plugs[other]?.takeIf { it.relay == "on" }?.watts ?: 0.0
    return if (watts > HOST_WATTS) String.format(Locale.US, "%s is drawing %.0f W, so check that the PC is not plugged in there.",
        roomTitle(other), watts) else "${roomTitle(other)} stays as it is."
}

private fun powerRequest(hub: Host, room: String, play: Boolean) =
    Confirmation(hub, "power_on", "Turn on ${roomTitle(room)}?",
        (if (play) "Windows starts, then Nightjar opens Desktop. " else "A PC plugged in there starts Windows. ") + others(hub, room),
        room, playAfter = play)

private fun cutRequest(hub: Host, room: String, action: String, play: Boolean): Confirmation {
    val name = roomTitle(room)
    val check = "Check for 30 seconds that nothing answers"
    return Confirmation(hub, action, "Is the PC fully off?",
        "A PC that is asleep or updating also looks idle and would lose data. " + others(hub, room), room, playAfter = play,
        steps = if (action == "restart") listOf(check, "Turn $name off for 10 seconds",
            "Turn $name on, which starts " + if (play) "Windows and then Nightjar" else "the PC")
        else listOf(check, "Turn $name off and leave it off"))
}
