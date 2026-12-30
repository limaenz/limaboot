package dev.lima.limaboot

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp

// Only activate the control that received the initial press. Ignore repeats and stray releases.
internal class ButtonLatch {
    private var owner: Int? = null
    fun reset() { owner = null }
    fun press(device: Int, repeat: Int) {
        if (repeat == 0 && owner == null) owner = device
    }
    fun release(device: Int, canceled: Boolean): Boolean {
        if (owner != device) return false
        reset()
        return !canceled
    }
}

internal fun Modifier.padSelect(action: () -> Unit) = padButton(KeyEvent.KEYCODE_BUTTON_A, action)
internal fun Modifier.padBack(action: () -> Unit) = padButton(KeyEvent.KEYCODE_BUTTON_B, action)

private fun Modifier.padButton(code: Int, action: () -> Unit): Modifier = composed {
    val latch = remember { ButtonLatch() }
    onFocusChanged { if (!it.isFocused) latch.reset() }.onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        if (event.keyCode != code) return@onPreviewKeyEvent false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> latch.press(event.deviceId, event.repeatCount)
            KeyEvent.ACTION_UP -> if (latch.release(event.deviceId, event.isCanceled)) action()
        }
        true
    }
}

/**
 * The default focus tint is invisible from a couch. A white edge shows where the D-pad is. A [filled] button
 * gives up a little room for a gap, which keeps the ring apart from its bright fill.
 */
internal fun Modifier.focusRing(shape: androidx.compose.ui.graphics.Shape, filled: Boolean = false): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(3.dp, androidx.compose.ui.graphics.Color.White, shape).padding(if (filled) 6.dp else 0.dp) else Modifier)
}

internal fun Modifier.enterPanel(): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(180)) }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 12.dp.toPx()
    }
}

// Wait until the destination window actually owns focus (especially on return from Nightjar).
@Composable
internal fun InitialFocus(target: androidx.compose.ui.focus.FocusRequester, controller: Boolean) {
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val input = androidx.compose.ui.platform.LocalInputModeManager.current
    LaunchedEffect(window.isWindowFocused, target, controller) {
        if (window.isWindowFocused) {
            if (controller) input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
            withFrameNanos { }
            target.requestFocus()
        }
    }
}
