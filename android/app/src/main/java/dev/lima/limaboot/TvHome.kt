package dev.lima.limaboot

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role as ButtonRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun TvHome(panel: Panel, pads: Int, windowed: Boolean, hint: Boolean,
                    fullscreen: () -> Unit, controls: () -> Unit,
                    request: (Confirmation?) -> Unit) {
    var checkingFit by remember { mutableStateOf(false) }
    if (checkingFit) {
        DisplayFit { checkingFit = false }
        return
    }
    val focus = remember { FocusRequester() }
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        entrance.animateTo(1f, tween(220, easing = LinearOutSlowInEasing))
    }
    val pc = panel.state.pc
    val route = panel.state.startRoute()
    val available = !panel.busy && panel.confirmation == null
    val configured = Role.WINDOWS in panel.config && panel.hostName.isNotBlank()
    var room by remember(route) { mutableStateOf<String?>(null) }
    val enabled = available && configured && route != StartRoute.BLOCKED &&
        (route != StartRoute.OUTLET || room != null)
    LaunchedEffect(enabled) { if (enabled) focus.requestFocus() }
    val status = when {
        panel.busy -> "Checking PC…"
        panel.state.conflict -> "Check connections"
        pc != null -> pc.role.title
        route == StartRoute.OUTLET -> "Outlets off"
        else -> "PC unreachable"
    }
    fun powerOn(play: Boolean) {
        val selected = room ?: return
        val hub = panel.state.hub ?: return
        request(Confirmation(hub, "power_on", "Power on · ${roomTitle(selected)}?",
            if (play) "Windows will start, then Nightjar will open Desktop."
            else "Windows will start on this PC.", selected, playAfter = play))
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val compact = maxWidth < 900.dp || maxHeight < 510.dp
        val side = maxWidth * .065f
        val vertical = maxHeight * .06f
        val gap = maxHeight * if (compact) .04f else .10f
        VantaBackdrop()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(side, vertical)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Symbol.Logo, 30)
                Spacer(Modifier.weight(1f))
                androidx.compose.material3.TextButton({ checkingFit = true }) {
                    Text("Check fit", fontSize = 17.sp)
                }
                Spacer(Modifier.width(12.dp))
                if (windowed) {
                    androidx.compose.material3.TextButton(fullscreen) {
                        Glyph(Symbol.External, 19)
                        Spacer(Modifier.width(8.dp))
                        Text("Full screen", fontSize = 17.sp)
                    }
                    Spacer(Modifier.width(18.dp))
                }
                Glyph(if (pads > 0) Symbol.Pad else Symbol.Monitor, 24, ash)
                Spacer(Modifier.width(10.dp))
                Text(when (pads) { 0 -> "DeX"; 1 -> "1 controller"; else -> "$pads controllers" },
                    color = ash, fontSize = 18.sp)
            }
            Spacer(Modifier.height(gap))
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().graphicsLayer {
                alpha = entrance.value
                translationY = (1 - entrance.value) * 14.dp.toPx()
            }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(if (pc == null) steel else Color.White,
                        androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Text(status.uppercase(java.util.Locale.US), fontSize = 16.sp, color = ash,
                        fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
                }
                Text("limaboot", fontSize = if (compact) 48.sp else 80.sp,
                    lineHeight = if (compact) 54.sp else 88.sp, letterSpacing = (-2).sp,
                    fontWeight = FontWeight.SemiBold)
                if (route == StartRoute.OUTLET) {
                    Text("Where is the PC plugged in?", color = ash)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        rooms.forEach { id ->
                            androidx.compose.material3.FilterChip(room == id, { room = id },
                                { Text(roomTitle(id), fontSize = 18.sp) }, enabled = available)
                        }
                    }
                } else if (route == StartRoute.WAIT) {
                    Text("Start gaming will wait for Windows. Power stays unchanged.", color = ash)
                }
                HomeTile("Start gaming", Symbol.Pad, Modifier.fillMaxWidth().focusRequester(focus), true, enabled) {
                    when (route) {
                        StartRoute.OUTLET -> powerOn(true)
                        StartRoute.SWITCH -> request(Confirmation(requireNotNull(pc), "switch",
                            "Restart into Windows?", "Save your work in Fedora first. Nightjar will open Desktop.",
                            "", playAfter = true))
                        StartRoute.DESKTOP, StartRoute.WAIT -> request(null)
                        StartRoute.BLOCKED -> Unit
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (route == StartRoute.OUTLET) {
                        HomeTile("Power on", Symbol.Power, Modifier.weight(1f), false, available && room != null) {
                            powerOn(false)
                        }
                    } else if (pc != null && "shutdown" in pc.actions) {
                        HomeTile("Shut down", Symbol.Power, Modifier.weight(1f), false, available) {
                            request(Confirmation(pc, "shutdown", "Shut down ${pc.role.title}?",
                                "Save your work. The outlet will stay on.", ""))
                        }
                    }
                    HomeTile("PC controls", Symbol.Monitor, Modifier.weight(1f), false, available, controls)
                }
                if (!configured) Text("Set up Windows and the Nightjar host in PC controls.", color = ash)
                if (windowed && hint) Text("Choose Full screen in the DeX window menu.", color = ash)
                DependencyStatus()
                if (panel.notice.isNotBlank()) Text(panel.notice, color = ash)
            }
        }
    }
}

@Composable
private fun HomeTile(label: String, symbol: Symbol, modifier: Modifier, primary: Boolean,
                     enabled: Boolean, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(22.dp)
    val ink = if (primary) Color.Black else Color.White
    val scale by animateFloatAsState(when {
        pressed -> .965f
        focused || hovered -> 1.025f
        else -> 1f
    }, tween(140), label = "Tile focus")
    Row(modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
        alpha = if (enabled) 1f else .52f
    }.border(2.dp, if (focused || hovered) Color.White else Color.Transparent, shape)
        .padding(5.dp).background(if (primary) Color.White else Color(0xB31C1C1C), RoundedCornerShape(17.dp))
        .border(1.dp, hairline, RoundedCornerShape(17.dp)).clip(RoundedCornerShape(17.dp))
        .clickable(source, indication = null, enabled = enabled, role = ButtonRole.Button, onClick = action)
        .heightIn(min = 88.dp).padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Glyph(symbol, 26, ink)
        Spacer(Modifier.width(12.dp))
        Text(label, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 21.sp)
    }
}

// Record the artwork once per window size. Only controls animate on focus.
@Composable
private fun VantaBackdrop() {
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width
        val h = size.height
        val lines = List(8) { Path() }
        repeat(80) { index ->
            val t = index / 79f
            with(lines[index / 10]) {
                moveTo(w * (.49f + .6f * t), h * 1.07f)
                cubicTo(w * (.96f - .33f * t), h * (.62f + .45f * t),
                    w * (.41f + .52f * t), h * (.35f - .45f * t),
                    w * (1.04f + .12f * t), h * (.07f + .68f * t))
            }
        }
        val light = Brush.linearGradient(
            0f to Color.Transparent, .35f to Color(0xFF353535),
            .53f to Color(0xFFDBDBDB), .68f to Color(0xFF515151), 1f to Color.Transparent,
            start = Offset(.56f * w, h), end = Offset(w, .06f * h))
        val stroke = Stroke((w / 1550f).coerceIn(.85f, 2.5f))
        onDrawBehind {
            lines.forEachIndexed { i, path ->
                drawPath(path, light, alpha = .16f + .78f * (1f - i / 8f), style = stroke)
            }
        }
    })
}

// Draw against the actual app surface, including the edges normally reserved for safe content.
@Composable
private fun DisplayFit(close: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = close)
    val focus = remember { FocusRequester() }
    var pixels by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { pixels = it },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val stroke = Stroke(2f)
            for (fraction in listOf(0f, .025f, .05f)) {
                val inset = Offset(width * fraction + 1f, height * fraction + 1f)
                drawRect(if (fraction == 0f) Color.White else ash, inset,
                    androidx.compose.ui.geometry.Size(width - 2 * inset.x, height - 2 * inset.y), style = stroke)
            }
            drawCircle(ash, size.minDimension * .39f, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${pixels.width} × ${pixels.height}", fontSize = 28.sp, fontWeight = FontWeight.Medium)
            Text("Check all four edges and the circle", color = ash)
            androidx.compose.material3.Button(close, Modifier.focusRequester(focus)) { Text("Done") }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
