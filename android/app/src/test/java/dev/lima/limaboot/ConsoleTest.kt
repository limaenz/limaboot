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

    @Test fun unpairedOpensClientWithoutHostExtras() {
        assertNull(streamTarget(" ", "Steam", false))
        assertNull(streamTarget("", "", true))
    }

    @Test fun existingPairingDefaultsToDesktop() {
        assertEquals(StreamTarget("pc", "Desktop"), streamTarget(" pc ", " ", false))
    }

    @Test fun matchingIsCaseSensitiveAndPreservesInternalSpaces() {
        assertEquals(StreamTarget("PC", "Steam Big Picture"), streamTarget("PC", " Steam Big Picture ", false))
    }

    @Test fun browsingNeverRequestsAnApp() {
        val target = requireNotNull(streamTarget("pc", "Steam", true))
        assertTrue(target.libraryOnly)
        assertNull(target.app)
    }
}
