package dev.lima.limaboot

import android.hardware.display.DisplayManager
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.*

internal data class Pad(val id: Int, val number: Int)

internal fun padCount(pads: List<Pad>) = pads.distinctBy {
    // Composite devices may share a controller number. Identical USB pads can share a descriptor.
    if (it.number > 0) it.number to null else 0 to it.id
}.size

internal fun InputDevice.asPad(): Pad? {
    if (isVirtual) return null
    if (!supportsSource(InputDevice.SOURCE_GAMEPAD)) {
        val stick = InputDevice.SOURCE_JOYSTICK
        if (!supportsSource(stick) || getMotionRange(MotionEvent.AXIS_X, stick) == null ||
            getMotionRange(MotionEvent.AXIS_Y, stick) == null ||
            !hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_BUTTON_1, KeyEvent.KEYCODE_BUTTON_START).any { it }) return null
    }
    return Pad(id, controllerNumber)
}

internal fun Display.dockId(): Int? = takeIf {
    it.isValid && it.state == Display.STATE_ON && it.displayId != Display.DEFAULT_DISPLAY &&
        it.flags and (Display.FLAG_PRESENTATION or Display.FLAG_PRIVATE) == Display.FLAG_PRESENTATION
}?.displayId

internal fun View.dockDisplay() = display?.dockId()

internal fun shouldMoveToTv(controllers: Int, host: String, safeToMove: Boolean) =
    controllers > 0 && host.isNotBlank() && safeToMove

internal fun View.availableMonitor(): Display? {
    if (display?.displayId != Display.DEFAULT_DISPLAY) return null
    return context.getSystemService(DisplayManager::class.java)
        ?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        ?.singleOrNull { it.dockId() != null }
}

@Composable
internal fun currentDock(view: View, monitor: Boolean = false): Int? {
    val manager = view.context.getSystemService(DisplayManager::class.java) ?: return null
    fun read() = if (monitor) view.availableMonitor()?.displayId else view.dockDisplay()
    var id by remember(view, monitor) { mutableStateOf(read()) }
    DisposableEffect(view, manager, monitor) {
        fun update() { id = read() }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = update()
            override fun onDisplayRemoved(displayId: Int) = update()
            override fun onDisplayChanged(displayId: Int) = update()
        }
        val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        manager.registerDisplayListener(listener, null)
        view.addOnLayoutChangeListener(layout)
        update()
        onDispose {
            manager.unregisterDisplayListener(listener)
            view.removeOnLayoutChangeListener(layout)
        }
    }
    return id
}
