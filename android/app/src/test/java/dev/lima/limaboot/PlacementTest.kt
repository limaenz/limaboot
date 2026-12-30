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
        assertEquals(PlayerWindow(41, false), playerWindow(dump, 27, 9))
        assertNull(playerWindow(dump, 2, 9))
        assertNull(playerWindow(dump, 0, 9))
        assertNull(playerWindow("", 27, 9))
        assertNull(playerWindow(screen(27, task(41, "fullscreen", game).replace("t41}", "t41 f}")), 27, 9))
    }

    @Test fun ignoresOtherAppsAndTasksWithoutAKnownMode() {
        assertNull(playerWindow(screen(27, task(41, "freeform", game, "com.example")), 27, 9))
        assertNull(playerWindow(screen(27, task(41, "freeform", game).lines().drop(1).joinToString("\n")), 27, 9))
        assertNull(playerWindow("Permission Denial: can't dump ActivityManager", 27, 9))
    }

    private class Shell(vararg val modes: String?) : (List<String>) -> String {
        val moves = mutableListOf<List<String>>()
        var reads = 0
        override fun invoke(arguments: List<String>): String {
            if (arguments.first() == "activity" && "desktopmode" in arguments) {
                moves.add(arguments)
                return ""
            }
            return modes[minOf(reads++, modes.size - 1)].orEmpty()
        }
    }

    private fun fill(shell: Shell) = runBlocking { fillDisplay(27, 9, LAUNCH_READS, shell) {}?.fullscreen == true }
    private val small = screen(27, task(41, "freeform", game))
    private val full = screen(27, task(41, "fullscreen", game))

    @Test fun waitsForThePlayerThenVerifiesTheMove() {
        val shell = Shell(null, null, small, full)
        assertTrue(fill(shell))
        assertEquals(listOf(listOf("activity", "service", "SystemUIService", "WMShell", "desktopmode",
            "moveTaskOutOfDesk", "41")), shell.moves)
    }

    @Test fun retriesAnIgnoredMoveAndLeavesAFullPlayerAlone() {
        val slow = Shell(small, small, small, full)
        assertTrue(fill(slow))
        assertEquals(1, slow.moves.size)
        val ignored = Shell(*Array(10) { small }, full)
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

    private val home = "  * Task{ea3f72b #2 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}"
    private val own = task(9, "fullscreen", "dev.lima.limaboot.MainActivity", "br.dev.estacao")

    @Test fun noticesWhenTheHomeScreenIsInFrontOfLimaboot() {
        val player = task(41, "fullscreen", game)
        assertEquals(PlayerWindow(41, true, true), playerWindow(screen(27, player, home, own), 27, 9))
        assertEquals(PlayerWindow(41, true, false), playerWindow(screen(27, player, own, home), 27, 9))
        // limaboot on another display cannot be uncovered here.
        assertEquals(PlayerWindow(41, true, false),
            playerWindow(screen(27, player, home) + "\n" + screen(0, own), 27, 9))
    }

    @Test fun watchesForALateHomeScreenOnlyWhileThePlayerIsOpen() = runBlocking {
        val player = task(41, "fullscreen", game)
        val clear = screen(27, player, own, home)
        assertEquals(Settled.BURIED, settle(27, 9, Shell(clear, clear, screen(27, player, home, own))) {})
        val steady = Shell(clear)
        assertEquals(Settled.STEADY, settle(27, 9, steady) {})
        assertEquals(6, steady.reads)
        val closed = Shell(clear, screen(27, home, own))
        assertEquals(Settled.CHANGED, settle(27, 9, closed) {})
        assertEquals(2, closed.reads)
    }

    @Test fun aReopenedPlayerIsFilledAgainAndAClosedOneIsNotAwaited() = runBlocking {
        // Nightjar closes the player and opens another task when it reconnects.
        val again = screen(27, task(52, "freeform", game), own, home)
        assertEquals(Settled.CHANGED, settle(27, 9, Shell(again)) {})
        val reopened = Shell(null, again, screen(27, task(52, "fullscreen", game), own, home))
        assertEquals(PlayerWindow(52, true), fillDisplay(27, 9, RETURN_READS, reopened) {})
        assertEquals("52", reopened.moves.single().last())
        val closed = Shell(small, null)
        assertNull(fillDisplay(27, 9, LAUNCH_READS, closed) {})
        assertEquals(6, closed.reads)
        assertEquals(PlayerWindow(41, false), fillDisplay(27, 9, LAUNCH_READS, Shell(small)) {})
    }

    @Test fun putsThePlayerBackInFrontEvenAfterAFailure() = runBlocking {
        val player = task(41, "fullscreen", game)
        val fixed = Shell(screen(27, player, own, home))
        assertTrue(uncoverReturn(27, 9, 41, fixed) {})
        assertEquals(listOf(listOf("moveTaskToFront", "9"), listOf("moveTaskToFront", "41")), fixed.moves.map { it.takeLast(2) })
        assertFalse(uncoverReturn(27, 9, 41, Shell(screen(27, player, home, own))) {})
        val calls = mutableListOf<String>()
        assertTrue(runCatching { uncoverReturn(27, 9, 41, { calls.add(it.last()); error("dump failed") }) {} }.isFailure)
        assertEquals(listOf("9", "41"), calls)
    }

    @Test fun givesUpInsteadOfFightingTheSystem() {
        val stuck = Shell(small)
        assertFalse(fill(stuck))
        assertEquals(3, stuck.moves.size)
        val absent = Shell(null)
        assertFalse(fill(absent))
        assertEquals(100, absent.reads)
        assertTrue(absent.moves.isEmpty())
    }
}
