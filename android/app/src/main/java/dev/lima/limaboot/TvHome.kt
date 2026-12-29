package dev.lima.limaboot

import android.view.Window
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun Snapshot.canPlayOnTv(busy: Boolean, installing: Boolean) =
    !busy && !installing && pc?.role == Role.WINDOWS && !conflict

@Composable
internal fun TvHome(window: Window, panel: Panel, pads: Int, controls: () -> Unit,
                    play: () -> Unit, library: () -> Unit) {
    Immersive(window)
    val focus = remember { FocusRequester() }
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        entrance.animateTo(1f, tween(240, easing = LinearOutSlowInEasing))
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
        Contours(true)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(side, vertical)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Symbol.Logo, 30)
                Spacer(Modifier.weight(1f))
                Glyph(Symbol.Pad, 24, ash)
                Spacer(Modifier.width(10.dp))
                Text(when (pads) { 0 -> "Touch"; 1 -> "1 controller"; else -> "$pads controllers" },
                    color = ash, fontSize = 18.sp)
            }
            Spacer(Modifier.height(gap))
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().graphicsLayer {
                alpha = entrance.value
                translationY = (1 - entrance.value) * 14.dp.toPx()
            }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(status, fontSize = 20.sp, color = ash)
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
    val shape = RoundedCornerShape(24.dp)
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
        .padding(5.dp).background(if (primary) Color.White else Color(0xFF161616), RoundedCornerShape(19.dp))
        .clickable(source, indication = null, enabled = enabled, role = ButtonRole.Button, onClick = action)
        .heightIn(min = 88.dp).padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Glyph(symbol, 26, ink)
        Spacer(Modifier.width(12.dp))
        Text(label, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 21.sp)
    }
}
