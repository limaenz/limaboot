package dev.lima.limaboot

import kotlin.math.roundToInt
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Record the artwork once per window size. Only controls animate on focus.
@Composable
internal fun VantaBackdrop() {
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
internal fun DisplayFit(close: () -> Unit) {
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
            androidx.compose.material3.Button(close, Modifier.focusRequester(focus).padSelect(close)) { Text("Done") }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
internal fun DisplayMenu(width: Int, height: Int, pads: Int, windowed: Boolean,
                         close: () -> Unit, fit: () -> Unit, fullscreen: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = close)
    val focus = remember { FocusRequester() }
    val view = androidx.compose.ui.platform.LocalView.current
    Box(Modifier.fillMaxSize().background(Color.Black).padBack(close), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .enterPanel().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RoundControl(Symbol.Back, "Back", click = close)
                Text("Display and controls", fontSize = 22.sp, fontWeight = FontWeight.Medium)
            }
            view.display?.mode?.let {
                Section("OUTPUT", "${it.physicalWidth} × ${it.physicalHeight} · ${it.refreshRate.roundToInt()} Hz")
            }
            Section("SAFE AREA", "$width × $height px")
            val check = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            androidx.compose.material3.OutlinedButton(fit, check.focusRequester(focus).padSelect(fit)) {
                Text("Check fit")
            }
            if (windowed) androidx.compose.material3.OutlinedButton(fullscreen, check.padSelect(fullscreen)) {
                Text("Full screen")
            }
            Section("CONTROLLERS", "$pads connected")
            Text("Use the D-pad to move, A to select and B to go back.", color = ash)
            Text("To leave a stream, press Start + Back + LB + RB, then choose Leave.", color = ash)
            ActivityReport()
        }
    }
    InitialFocus(focus, true)
}

// The same local report on the phone and on DeX. It leaves the app only when the user copies it.
@Composable
internal fun ActivityReport() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var events by remember { mutableStateOf(SessionReport.lines(context)) }
    if (events.isEmpty()) return
    Section("ACTIVITY")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        events.forEach { Text(it, color = ash, fontSize = 14.sp) }
    }
    val copy = {
        context.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText("limaboot activity", events.joinToString("\n")))
        Unit
    }
    val clear = { SessionReport.clear(context); events = emptyList<String>() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.OutlinedButton(copy, Modifier.padSelect(copy)) { Text("Copy report") }
        androidx.compose.material3.TextButton(clear, Modifier.padSelect(clear)) { Text("Clear report") }
    }
}

// The window button is the only control this DeX build honors. See docs/dex-platform.md.
@Composable
internal fun ExpandHint(before: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(before, color = ash)
        Glyph(Symbol.Expand, 16, ash)
        Text("at the top right.", color = ash)
    }
}
