package dev.lima.limaboot

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlacementTest {
    private fun task(id: Int, mode: String, activity: String, app: String = NIGHTJAR_PACKAGE) = """
        |    * Task{18a4551 #$id type=standard A=10510:$app U=0 rootTaskId=1999 visible=true visibleRequested=true mode=$mode translucent=false sz=1}
        |      mLastNonFullscreenBounds=Rect(508, 95 - 1468, 1013)
        |      * Hist  #0: ActivityRecord{9d3d2f6 u0 $app/$activity t$id}
    """.trimMargin()

    private fun screen(id: Int, vararg tasks: String) =
        "Display #$id (activities from top to bottom):\n" + tasks.joinToString("\n")

    private val game = "com.limelight.Game"

    @Test fun findsOnlyThePlayerOnTheRequestedDisplay() {
        val dump = "ACTIVITY MANAGER ACTIVITIES\n" +
            screen(0, task(7, "fullscreen", game)) + "\n" +
            screen(27, task(40, "freeform", "com.limelight.PcView"), task(41, "freeform", game))
        assertEquals(PlayerWindow(41, false), playerWindow(dump, 27))
        assertNull(playerWindow(dump, 2))
        assertNull(playerWindow(dump, 0))
        assertNull(playerWindow("", 27))
    }

    @Test fun ignoresOtherAppsAndTasksWithoutAKnownMode() {
        assertNull(playerWindow(screen(27, task(41, "freeform", game, "com.example")), 27))
        assertNull(playerWindow(screen(27, task(41, "freeform", game).lines().drop(1).joinToString("\n")), 27))
        assertNull(playerWindow("Permission Denial: can't dump ActivityManager", 27))
    }

    private class Shell(vararg val modes: String?) : (List<String>) -> String {
        val moves = mutableListOf<List<String>>()
        var reads = 0
        override fun invoke(arguments: List<String>): String {
            if (arguments.first() == "activity" && "moveTaskOutOfDesk" in arguments) {
                moves.add(arguments)
                return ""
            }
            return modes[minOf(reads++, modes.size - 1)].orEmpty()
        }
    }

    private fun fill(shell: Shell) = runBlocking { fillDisplay(27, shell) {} }
    private val small = screen(27, task(41, "freeform", game))
    private val full = screen(27, task(41, "fullscreen", game))

    @Test fun waitsForThePlayerThenVerifiesTheMove() {
        val shell = Shell(null, null, small, full)
        assertTrue(fill(shell))
        assertEquals(listOf(listOf("activity", "service", "SystemUIService", "WMShell", "desktopmode",
            "moveTaskOutOfDesk", "41")), shell.moves)
    }

    @Test fun retriesAnIgnoredMoveAndLeavesAFullPlayerAlone() {
        val ignored = Shell(small, small, full)
        assertTrue(fill(ignored))
        assertEquals(2, ignored.moves.size)
        val ready = Shell(full)
        assertTrue(fill(ready))
        assertTrue(ready.moves.isEmpty())
    }

    @Test fun limabootLeavesAWindowedDeskOnlyWhileItIsWindowed() = runBlocking {
        val moves = mutableListOf<List<String>>()
        fillOwnDisplay(9, { moves.isEmpty() }, { moves.add(it); "" }) {}
        assertEquals(listOf("moveTaskOutOfDesk", "9"), moves.single().takeLast(2))
        moves.clear()
        fillOwnDisplay(9, { false }, { moves.add(it); "" }) {}
        assertTrue(moves.isEmpty())
        fillOwnDisplay(9, { true }, { moves.add(it); "" }) {}
        assertEquals(3, moves.size)
    }

    @Test fun givesUpInsteadOfFightingTheSystem() {
        val stuck = Shell(small)
        assertFalse(fill(stuck))
        assertEquals(5, stuck.moves.size)
        val absent = Shell(null)
        assertFalse(fill(absent))
        assertEquals(80, absent.reads)
        assertTrue(absent.moves.isEmpty())
    }
}
