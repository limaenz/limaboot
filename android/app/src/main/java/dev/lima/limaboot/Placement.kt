package dev.lima.limaboot

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

// DeX opens the player in a small window, and no public API lets another app change that.
// The shell command used here needs a one-time grant over ADB. See docs/dex-platform.md.
private val access = listOf(Manifest.permission.DUMP, Manifest.permission.PACKAGE_USAGE_STATS)

internal fun Context.canFillDisplay() =
    access.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

internal data class PlayerWindow(val task: Int, val fullscreen: Boolean)

private val taskLine = Regex("""\* Task\{\S+ #(\d+) type=standard A=\d+:${Regex.escape(NIGHTJAR_PACKAGE)} .*? mode=(\S+)""")
private val playerLine = Regex(""" ${Regex.escape(NIGHTJAR_PACKAGE)}/com\.limelight\.Game t(\d+)""")

/** Only the player on the given external display. Its library and every other app are ignored. */
internal fun playerWindow(dump: String, display: Int): PlayerWindow? {
    if (display <= 0) return null
    var here = false
    val modes = mutableMapOf<String, String>()
    for (line in dump.lineSequence()) {
        if (line.startsWith("Display #")) here = line.startsWith("Display #$display ")
        if (!here) continue
        taskLine.find(line)?.let { modes[it.groupValues[1]] = it.groupValues[2] }
        val task = playerLine.find(line)?.groupValues?.get(1) ?: continue
        return PlayerWindow(task.toInt(), (modes[task] ?: continue) == "fullscreen")
    }
    return null
}

private fun leaveDesk(task: Int) =
    listOf("activity", "service", "SystemUIService", "WMShell", "desktopmode", "moveTaskOutOfDesk", task.toString())

/** limaboot opens in full screen by itself, unless another open window makes DeX give it the same mode. */
internal suspend fun fillOwnDisplay(task: Int, windowed: () -> Boolean, shell: (List<String>) -> String,
                                    pause: suspend (Long) -> Unit) {
    repeat(3) {
        pause(600)
        if (!windowed()) return
        shell(leaveDesk(task))
    }
}

/** Waits for the player, moves its window once per check and stops as soon as it fills the display. */
internal suspend fun fillDisplay(display: Int, shell: (List<String>) -> String, pause: suspend (Long) -> Unit): Boolean {
    var moves = 0
    repeat(80) {
        pause(400)
        val player = playerWindow(shell(listOf("activity", "-p", NIGHTJAR_PACKAGE, "activities")), display)
            ?: return@repeat
        if (player.fullscreen) return true
        // A window that is still opening can ignore the first request.
        if (moves++ == 5) return false
        shell(leaveDesk(player.task))
    }
    return false
}

internal fun dumpsys(arguments: List<String>): String =
    ProcessBuilder(listOf("/system/bin/dumpsys") + arguments).redirectErrorStream(true).start()
        .inputStream.bufferedReader().use { it.readText() }
