package dev.lima.limaboot

import org.junit.Assert.*
import org.junit.Test

class ConsoleTest {
    @Test fun deadlineSurvivesRecreationButRejectsRebootAndExpiredSessions() {
        assertTrue(sessionLive(20, 20))
        assertTrue(sessionLive(20, 20 + SESSION_LIMIT - 1))
        assertFalse(sessionLive(20, 20 + SESSION_LIMIT))
        assertFalse(sessionLive(20, 19))
        assertFalse(sessionLive(-1, 0))
    }

    @Test fun heldButtonsAndMultipleControllersCannotDoubleActivate() {
        val latch = ButtonLatch()
        assertFalse(latch.release(1, false))
        latch.press(1, 0)
        repeat(100) { latch.press(1, it + 1) }
        latch.press(2, 0)
        assertFalse(latch.release(2, false))
        assertTrue(latch.release(1, false))
        assertFalse(latch.release(1, false))
        latch.press(2, 0)
        latch.reset()
        assertFalse(latch.release(2, false))
        latch.press(2, 0)
        assertFalse(latch.release(2, true))
        latch.press(1, 4)
        assertFalse(latch.release(1, false))
    }
}
