package dev.lima.limaboot

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

// DeX opens the player in a small window, and no public API lets another app change that.
// The shell command used here needs a one-time grant over ADB. See docs/dex-platform.md.
private val access = listOf(Manifest.permission.DUMP, Manifest.permission.PACKAGE_USAGE_STATS)

internal fun Context.canFillDisplay() =
    access.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

/** [buried] means the DeX home screen sits between the player and limaboot, so leaving the game would show it. */
internal data class PlayerWindow(val task: Int, val fullscreen: Boolean, val buried: Boolean = false)

private val taskLine = Regex("""\* Task\{\S+ #(\d+) type=(home|standard)(?: A=\d+:(\S+))?.*? mode=(\S+)""")
private val playerLine = Regex(""" ${Regex.escape(NIGHTJAR_PACKAGE)}/com\.limelight\.Game t(\d+)""")

// The -p option of this command would wait for the player to answer, which takes seconds while it connects.
private val readTasks = listOf("activity", "activities")

/** Only the player on the given external display. Its library and every other app are ignored. */
internal fun playerWindow(dump: String, display: Int, own: Int): PlayerWindow? {
    if (display <= 0) return null
    val modes = mutableMapOf<Int, String>()
    var player: Int? = null
    var home = -1
    var dashboard = -1
    val section = dump.lineSequence().dropWhile { !it.startsWith("Display #$display ") }.drop(1)
        .takeWhile { !it.startsWith("Display #") }
    // Tasks are listed from front to back.
    section.forEachIndexed { index, line ->
        taskLine.find(line)?.destructured?.let { (id, type, app, mode) ->
            if (type == "home" && home < 0) home = index
            if (id.toInt() == own && dashboard < 0) dashboard = index
            if (app == NIGHTJAR_PACKAGE) modes.putIfAbsent(id.toInt(), mode)
        }
        if (player == null) player = playerLine.find(line)?.groupValues?.get(1)?.toInt()
    }
    val task = player ?: return null
    return PlayerWindow(task, (modes[task] ?: return null) == "fullscreen", home in 0 until dashboard)
}

private fun desktop(command: String, task: Int) =
    listOf("activity", "service", "SystemUIService", "WMShell", "desktopmode", command, task.toString())

private fun leaveDesk(task: Int) = desktop("moveTaskOutOfDesk", task)

/** limaboot opens in full screen by itself, unless another open window makes DeX give it the same mode. */
internal suspend fun fillOwnDisplay(task: Int, windowed: () -> Boolean, shell: (List<String>) -> String,
                                    pause: suspend (Long) -> Unit) {
    repeat(3) {
        pause(600)
        if (!windowed()) return
        shell(leaveDesk(task))
    }
}

/** Waits for the player and moves it out of its window. Returns it once it fills the display. */
internal suspend fun fillDisplay(display: Int, own: Int, shell: (List<String>) -> String,
                                 pause: suspend (Long) -> Unit): PlayerWindow? {
    var moves = 0
    var wait = 0
    repeat(100) {
        pause(300)
        val player = playerWindow(shell(readTasks), display, own) ?: return@repeat
        if (player.fullscreen) return player
        // A repeated request puts the DeX home screen in front of limaboot, so allow each one time to work.
        if (wait-- > 0) return@repeat
        if (moves++ == 3) return null
        shell(leaveDesk(player.task))
        wait = 8
    }
    return null
}

/** The home screen can also come forward shortly after the player fills the display. */
internal suspend fun buriesReturn(display: Int, own: Int, shell: (List<String>) -> String,
                                  pause: suspend (Long) -> Unit): Boolean {
    repeat(6) {
        val player = playerWindow(shell(readTasks), display, own)
        if (player?.fullscreen != true) return false
        if (player.buried) return true
        pause(800)
    }
    return false
}

/**
 * Puts limaboot right behind the player. The caller makes limaboot see-through first. Covering the player,
 * even for a moment, would stop it and end the stream.
 */
internal suspend fun uncoverReturn(display: Int, own: Int, player: Int, shell: (List<String>) -> String,
                                   pause: suspend (Long) -> Unit): Boolean {
    try {
        shell(desktop("moveTaskToFront", own))
    } finally {
        shell(desktop("moveTaskToFront", player))
    }
    pause(600)
    return playerWindow(shell(readTasks), display, own)?.let { it.fullscreen && !it.buried } == true
}

internal fun dumpsys(arguments: List<String>): String =
    ProcessBuilder(listOf("/system/bin/dumpsys") + arguments).redirectErrorStream(true).start()
        .inputStream.bufferedReader().use { it.readText() }
