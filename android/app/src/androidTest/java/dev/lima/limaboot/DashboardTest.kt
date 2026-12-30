package dev.lima.limaboot

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class DashboardTest {
    companion object { @org.junit.BeforeClass @JvmStatic fun awake() = KeepAwake.register() }

    @get:Rule val ui = createComposeRule()
    private val pc = Host(Role.WINDOWS, "pc", setOf("switch", "shutdown"), true, emptyMap())
    private val panel = object : DashboardPort {
        override val configured = setOf(Role.WINDOWS, Role.FEDORA)
        override var state by mutableStateOf(Snapshot(listOf(pc)))
        override val hostName = "test"
        override val linked = true
        override val energy = emptyMap<String, EnergyWindow>()
        override var offerVpn by mutableStateOf(false)
        override var busy by mutableStateOf(false)
        override var waiting by mutableStateOf(false)
        override val pendingGoal: Role? = null
        override var shutdownReview by mutableStateOf<ShutdownReview?>(null)
        override var confirmation by mutableStateOf<Confirmation?>(null)
        override var notice by mutableStateOf("")
        override fun connectIntent(): android.content.Intent = error("No VPN in QA")
        override fun connecting() {}
        override fun refresh() {}
        override fun waitForPc() {}
        override fun stopWatching() {}
        override fun dismissReview() { shutdownReview = null }
        override fun confirm(item: Confirmation) = error("Never send commands from QA")
    }
    private var starts = 0
    private var external by mutableStateOf(false)
    private var width by mutableIntStateOf(360)
    private var height by mutableIntStateOf(740)

    private fun render() {
        ui.setContent {
            MaterialTheme(colorScheme = stationColors) {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                    Box(Modifier.requiredSize(width.dp, height.dp)) {
                        Dashboard(panel, external, 1, {}) {
                            starts++
                            panel.confirmation = it
                        }
                        ConfirmAction(panel)
                    }
                }
            }
        }
    }

    @Test fun desktopUsesOnlyThePairedTarget() {
        val intent = desktopIntent("  target  ")
        assertEquals("com.butterpollo.client", intent.component?.packageName)
        assertEquals("com.limelight.ShortcutTrampoline", intent.component?.className)
        assertEquals("target", intent.getStringExtra("Name"))
        assertEquals("Desktop", intent.getStringExtra("AppName"))
        assertEquals(setOf("Name", "AppName"), intent.extras!!.keySet())
        assertEquals(0, intent.flags)
        assertNull(intent.data)
        assertTrue(runCatching { desktopIntent("  ") }.isFailure)
    }

    @Test fun externalResizeNeverDuplicatesOrStartsAnAction() {
        external = true
        render()
        for ((w, h) in listOf(360 to 720, 840 to 380, 540 to 540, 320 to 590)) {
            ui.runOnIdle { width = w; height = h }
            ui.onAllNodesWithText("Start gaming").assertCountEquals(1)
            ui.onNodeWithText("Start gaming").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Shut down").performScrollTo().assertIsDisplayed()
            ui.runOnIdle { assertNull(panel.confirmation); assertEquals(0, starts) }
        }
    }

    @Test fun reviewRequiresSeparateConsentAndCancelNeverDisconnects() {
        val time = java.time.Instant.now()
        panel.shutdownReview = ShutdownReview(Role.WINDOWS, "Office", true, time.minusSeconds(50), true)
        val hub = Host(Role.PLUGS, "direct", emptySet(), false, mapOf(
            "office" to Plug("on", 1.0, "", cloud = true),
            "living_room" to Plug("off", 0.0, "", cloud = true)), direct = true)
        panel.state = Snapshot(listOf(hub), checkedAt = time)
        external = true
        render()
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.onNodeWithText("Disconnect outlet").performScrollTo().performClick()
        ui.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.ButtonB) }
        ui.runOnIdle { assertNull(panel.confirmation); assertEquals(0, starts) }
        ui.onNodeWithText("Done").performScrollTo().performClick()
        ui.onNodeWithText("Disconnect outlet").assertDoesNotExist()
        ui.onNodeWithText("Power on").assertDoesNotExist()
    }

    @Test fun sessionReportIsLocalBoundedAndClearable() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(context.packageName.endsWith(".qa"))
        SessionReport.record(context, Milestone.START)
        repeat(8) {
            SessionReport.record(context, Milestone.REQUESTED)
            SessionReport.record(context, Milestone.RETURNED)
        }
        assertEquals(17, SessionReport.lines(context).size)
        ui.setContent { MaterialTheme(colorScheme = stationColors) { Column(Modifier.verticalScroll(rememberScrollState())) { ActivityReport() } } }
        ui.onNodeWithText("Copy report").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Clear report").performScrollTo().performClick()
        ui.onNodeWithText("ACTIVITY").assertDoesNotExist()
        assertTrue(SessionReport.lines(context).isEmpty())
    }

    @Test fun preparingExplainsTheWindowOnlyWithoutTheGrant() {
        var manual by mutableStateOf(true)
        ui.setContent {
            MaterialTheme(colorScheme = stationColors) { Preparing(1, "PC", "Waiting for Windows…", manual) {} }
        }
        ui.onNodeWithText("If Nightjar opens in a window, select").assertExists()
        ui.runOnIdle { manual = false }
        ui.onNodeWithText("If Nightjar opens in a window, select").assertDoesNotExist()
    }

    @Test fun progressReplacesTheTitleAndEveryControlUntilItEnds() {
        external = true
        render()
        ui.runOnIdle { panel.busy = true; panel.notice = "Restarting outlet…" }
        ui.onAllNodesWithText("Restarting outlet…").assertCountEquals(1)
        for (label in listOf("Windows 11", "Start gaming", "Shut down", "Switch to Fedora"))
            ui.onNodeWithText(label).assertDoesNotExist()
        ui.runOnIdle { panel.busy = false; panel.notice = "Outlet restart unconfirmed. Refresh before trying again." }
        ui.onNodeWithText("Windows 11").assertIsDisplayed()
        ui.onNodeWithText("Outlet restart unconfirmed. Refresh before trying again.").assertExists()
        ui.runOnIdle { panel.busy = true; panel.notice = "" }
        ui.onNodeWithText("Shut down").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Start gaming").assertIsNotEnabled()
    }

    @Test fun secondaryActionsShareOneShape() {
        panel.state = Snapshot()
        render()
        val idle = ui.onNodeWithText("Wait for PC").getUnclippedBoundsInRoot()
        ui.runOnIdle { panel.offerVpn = true }
        val vpn = ui.onNodeWithText("Connect Tailscale").getUnclippedBoundsInRoot()
        ui.runOnIdle { panel.offerVpn = false; panel.waiting = true }
        val waiting = ui.onNodeWithText("Stop waiting").getUnclippedBoundsInRoot()
        for (other in listOf(vpn, waiting)) {
            assertEquals(idle.left.value, other.left.value, .5f)
            assertEquals(idle.right.value, other.right.value, .5f)
            assertEquals((idle.bottom - idle.top).value, (other.bottom - other.top).value, .5f)
        }
    }

    @Test fun checkClientWithoutLaunchingIt() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        assertNotNull(context.desktopProblem(""))
        val installed = context.installedClient()
        if (installed != null) {
            assertTrue(installed.trusted())
            // A phone mode may have paused the client. Its signature and shortcut must still pass.
            assertNotEquals(context.desktopProblem(""), context.desktopProblem("test"))
        } else assertNotNull(context.desktopProblem("test"))
    }

    @Test fun phoneRotationKeepsPowerActionsWithoutGaming() {
        render()
        for ((w, h) in listOf(360 to 740, 760 to 360, 320 to 640)) {
            ui.runOnIdle { width = w; height = h }
            ui.onNodeWithText("Start gaming").assertDoesNotExist()
            ui.onNodeWithText("Switch to Fedora").assertIsDisplayed()
            ui.onNodeWithText("Shut down").performScrollTo().performClick()
            ui.onNodeWithText("Cancel").performClick()
            ui.runOnIdle { assertNull(panel.confirmation); assertEquals(0, starts) }
        }
    }

    @Test fun unplugHidesStartAndDoesNotRestartOnReconnect() {
        width = 960
        height = 540
        external = true
        render()
        ui.onNodeWithText("Start gaming").assertIsDisplayed().performClick()
        ui.runOnIdle { external = false }
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.runOnIdle { external = true }
        ui.onNodeWithText("Start gaming").assertIsDisplayed()
        ui.runOnIdle { assertEquals(1, starts) }
    }

    @Test fun fedoraNeedsConsentAndConflictBlocksEveryCommand() {
        width = 960
        height = 540
        external = true
        val fedora = pc.copy(role = Role.FEDORA)
        panel.state = Snapshot(listOf(fedora))
        render()
        ui.onNodeWithText("Start gaming").performClick()
        ui.onNodeWithText("Restart into Windows?").assertIsDisplayed()
        ui.runOnIdle { assertTrue(panel.confirmation!!.playAfter) }
        ui.onNodeWithText("Cancel").performClick()
        ui.runOnIdle { panel.state = Snapshot(listOf(pc, fedora)) }
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.onNodeWithText("Shut down").assertDoesNotExist()
        ui.onNodeWithText("Two systems detected").assertIsDisplayed()
    }

    @Test fun roomChoiceIsExplicitAndPlainPowerDoesNotQueueGaming() {
        width = 960
        height = 540
        external = true
        panel.state = Snapshot(listOf(Host(Role.PLUGS, "hub", setOf("power_on"), false,
            rooms.associateWith { Plug("off", null, "") }, direct = true)))
        render()
        ui.onNodeWithText("Power on").assertIsNotEnabled()
        ui.onNodeWithText("Start gaming").assertIsNotEnabled()
        ui.onAllNodesWithText("Office")[0].performClick()
        ui.onNodeWithText("Power on").performClick()
        ui.runOnIdle { assertFalse(panel.confirmation!!.playAfter) }
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Start gaming").performClick()
        ui.runOnIdle {
            assertTrue(panel.confirmation!!.playAfter)
            assertEquals("office", panel.confirmation!!.room)
        }
    }

    @Test fun unavailableHostDoesNotOfferBlindPowerOn() {
        panel.state = Snapshot()
        render()
        ui.onNodeWithText("Wait for PC").assertIsDisplayed()
        ui.onNodeWithText("Power on").assertDoesNotExist()
        ui.onNodeWithText("Shut down").assertDoesNotExist()
        ui.runOnIdle { assertEquals(0, starts) }
    }

    @Test fun fitViewExitsWithoutChangingTheSession() {
        external = true
        width = 960
        height = 540
        render()
        ui.onNodeWithContentDescription("Display and controls").performClick()
        ui.onNodeWithText("1 connected").assertIsDisplayed()
        ui.onNodeWithText("Check fit").assertIsFocused().performKeyInput { pressKey(Key.ButtonA) }
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText("Start gaming").assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, starts) }
    }

    @Test fun disconnectClosesDisplayToolsWithoutLaunchingAnything() {
        external = true
        render()
        ui.onNodeWithContentDescription("Display and controls").performClick()
        ui.onNodeWithText("Check fit").assertIsDisplayed()
        ui.runOnIdle { external = false }
        ui.onNodeWithText("Check fit").assertDoesNotExist()
        ui.onNodeWithContentDescription("Display and controls").assertDoesNotExist()
        ui.onNodeWithText("Switch to Fedora").assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, starts) }
    }

    @Test fun poweredOutletRemovesTheRoomChoiceAndCannotBeCycled() {
        val hub = Host(Role.PLUGS, "hub", setOf("power_on"), false,
            rooms.associateWith { Plug("off", null, "") }, direct = true)
        panel.state = Snapshot(listOf(hub))
        render()
        ui.onAllNodesWithText("Office")[0].performClick()
        ui.runOnIdle { width = 820; height = 360 }
        ui.onNodeWithText("Power on").assertIsEnabled()
        ui.runOnIdle {
            panel.state = Snapshot(listOf(hub.copy(plugs = hub.plugs + ("office" to Plug("on", 0.0, "")))))
        }
        ui.onNodeWithText("Power on").assertDoesNotExist()
        ui.onNodeWithText("Disconnect outlet").assertDoesNotExist()
        ui.runOnIdle { panel.state = Snapshot(listOf(hub)) }
        ui.onNodeWithText("Power on").assertIsNotEnabled()
    }

    @Test fun restingOutletOffersOneConfirmedRestart() {
        width = 960
        height = 540
        external = true
        val hub = Host(Role.PLUGS, "hub", setOf("power_on", "restart"), false, mapOf(
            "office" to Plug("on", 1.8, "", cloud = true), "living_room" to Plug("off", 0.0, "", cloud = true)), direct = true)
        panel.state = Snapshot(listOf(hub))
        render()
        ui.onNodeWithText("Start gaming").performClick()
        ui.onNodeWithText("PC is off · Restart").assertIsDisplayed()
        ui.onNodeWithText("Cancel").assertIsFocused()
        ui.runOnIdle {
            assertEquals("restart", panel.confirmation!!.action)
            assertEquals("office", panel.confirmation!!.room)
            assertTrue(panel.confirmation!!.playAfter)
        }
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Restart outlet").performScrollTo().performClick()
        ui.runOnIdle { assertFalse(panel.confirmation!!.playAfter); panel.confirmation = null }
        ui.runOnIdle { panel.state = Snapshot(listOf(hub.allowRestart(true, true, true))) }
        val guard = "Restart is paused for five minutes after a power request."
        ui.onNodeWithText(guard).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Restart outlet").assertDoesNotExist()
        ui.runOnIdle { panel.state = Snapshot(listOf(hub.allowRestart(false, true, true))) }
        ui.onNodeWithText(guard).assertDoesNotExist()
        ui.runOnIdle { panel.offerVpn = true }
        ui.onNodeWithText("Restart outlet").assertDoesNotExist()
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.runOnIdle {
            panel.offerVpn = false
            panel.state = Snapshot(listOf(hub.copy(plugs = hub.plugs + ("office" to Plug("on", 80.0, "")))))
        }
        ui.onNodeWithText("Restart outlet").assertDoesNotExist()
        ui.onNodeWithText("Start gaming").performClick()
        ui.runOnIdle { assertNull(panel.confirmation) }
    }

    @Test fun undockedSessionCanOnlyEndOrRequestShutdown() {
        var exits = 0
        ui.setContent {
            MaterialTheme(colorScheme = stationColors) {
                SessionControls(0, false, true, false, { error("Unexpected shutdown") },
                    { exits++ }) { error("Unexpected resume") }
            }
        }
        ui.onNodeWithText("Resume Desktop").assertDoesNotExist()
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.onNodeWithText("End session and keep PC on").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun controllerOpensTheSessionOnceAndCancelOwnsDialogFocus() {
        width = 960
        height = 540
        external = true
        panel.state = Snapshot(listOf(pc.copy(role = Role.FEDORA)))
        render()
        ui.onNodeWithText("Start gaming").assertIsFocused().performKeyInput { pressKey(Key.ButtonA) }
        ui.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.ButtonA) }
        ui.runOnIdle { assertEquals(1, starts); assertNull(panel.confirmation) }
    }

    @Test fun resumeGetsFocusAndDownSelectsSafeExit() {
        var exits = 0
        ui.setContent {
            MaterialTheme(colorScheme = stationColors) {
                SessionControls(2, true, true, false, { error("Unexpected shutdown") },
                    { exits++ }) { error("Unexpected resume") }
            }
        }
        ui.onNodeWithText("Resume Desktop").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithText("End session and keep PC on").assertIsFocused()
            .performKeyInput { pressKey(Key.ButtonA) }
        ui.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun controllerBackCancelsShutdownWithoutAcceptingIt() {
        render()
        ui.onNodeWithText("Shut down").performScrollTo().performClick()
        ui.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.ButtonB) }
        ui.runOnIdle { assertNull(panel.confirmation) }
    }
}
