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

internal fun Snapshot.canPlayOnTv(busy: Boolean, installing: Boolean) =
    !busy && !installing && pc?.role == Role.WINDOWS && !conflict

@Composable
internal fun TvHome(panel: Panel, pads: Int, windowed: Boolean, hint: Boolean,
                    fullscreen: () -> Unit, controls: () -> Unit,
                    play: () -> Unit, library: () -> Unit) {
    val focus = remember { FocusRequester() }
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        entrance.animateTo(1f, tween(220, easing = LinearOutSlowInEasing))
    }
    val pc = panel.state.pc
    val available = !panel.busy && !Installer.running
    val ready = panel.state.canPlayOnTv(panel.busy, Installer.running)
    LaunchedEffect(panel.busy) {
        if (!panel.busy) focus.requestFocus()
    }
    val status = when {
        panel.busy -> "Checking PC…"
        panel.state.conflict -> "Check connections"
        pc != null -> pc.role.title
        panel.state.canStart -> "Outlets off"
        else -> "PC unavailable"
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val compact = maxWidth < 900.dp || maxHeight < 510.dp
        val side = maxWidth * .065f
        val vertical = maxHeight * .06f
        val gap = maxHeight * if (compact) .06f else .18f
        VantaBackdrop()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(side, vertical)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Symbol.Logo, 30)
                Spacer(Modifier.weight(1f))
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
                Text("limaboot", fontSize = if (compact) 52.sp else 92.sp,
                    lineHeight = if (compact) 60.sp else 100.sp, letterSpacing = (-2).sp,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeTile(if (ready) "Start gaming" else "PC controls",
                        if (ready) Symbol.Pad else Symbol.Monitor,
                        Modifier.weight(1f).focusRequester(focus), true, !panel.busy,
                        if (ready) play else controls)
                    HomeTile("Nightjar", Symbol.External, Modifier.weight(1f), false, available, library)
                }
                if (ready) androidx.compose.material3.TextButton(controls) {
                    Text("PC controls", color = ash, fontSize = 18.sp)
                }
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
