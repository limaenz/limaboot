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
import androidx.compose.ui.platform.testTag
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
        override var homeRoom by mutableStateOf<String?>(null)
        override var quiet by mutableStateOf(emptyMap<String, Quiet>())
        override var guardLeft = 0L
        override var countdown by mutableStateOf<Int?>(null)
        override var stepDetail by mutableStateOf("")
        override var steps by mutableStateOf<Steps?>(null)
        override val watchStarted = 0L
        override fun cancelCheck() { cancels++ }
        override fun dismissReview() { shutdownReview = null }
        override fun confirm(item: Confirmation) = error("Never send commands from QA")
    }
    private var starts = 0
    private var cancels = 0
    private fun outlets(office: Plug, living: Plug) = Host(Role.PLUGS, "hub", setOf("power_on") + cuts, false,
        mapOf("office" to office, "living_room" to living), direct = true)
    private val idle = Plug("on", 0.0, "", cloud = true)
    private val off = Plug("off", 0.0, "", cloud = true)
    private var external by mutableStateOf(false)
    private var width by mutableIntStateOf(360)
    private var height by mutableIntStateOf(740)

    private fun render() {
        ui.setContent {
            MaterialTheme(colorScheme = stationColors) {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                    Box(Modifier.requiredSize(width.dp, height.dp).testTag("window")) {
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

    @Test fun shutdownReviewStillOffersEachOutletAndCancelNeverTurnsItOff() {
        val time = java.time.Instant.now()
        panel.shutdownReview = ShutdownReview(Role.WINDOWS, true, time)
        panel.state = Snapshot(listOf(outlets(idle, off)), checkedAt = time)
        external = true
        render()
        ui.onNodeWithText("Shutting down Windows 11").assertExists()
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.onNodeWithContentDescription("Turn off Office").performScrollTo().performClick()
        ui.runOnIdle { assertEquals("turn_off", panel.confirmation!!.action) }
        ui.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.ButtonB) }
        ui.runOnIdle { assertNull(panel.confirmation); assertEquals(0, starts) }
        ui.onNodeWithText("Done").performScrollTo().performClick()
        ui.onNodeWithText("Start gaming").assertExists()
    }

    /** The reported state: a normal shutdown left both outlets on at 0.0 W. */
    @Test fun bothOutletsOnCanStartOrTurnOffEachRoom() {
        width = 1280; height = 720; external = true
        panel.homeRoom = "living_room"
        panel.state = Snapshot(listOf(outlets(idle, idle)))
        panel.quiet = rooms.associateWith { Quiet(0, QUIET_MILLIS) }
        render()
        ui.onNodeWithText("PC looks off").assertIsDisplayed()
        ui.onAllNodesWithText("Living room").assertCountEquals(2)
        ui.onNodeWithText("Start gaming").assertIsFocused().performClick()
        ui.runOnIdle {
            assertEquals("restart", panel.confirmation!!.action)
            assertEquals("living_room", panel.confirmation!!.room)
        }
        // The dialog names every step before anything happens.
        for (step in listOf("Check for 30 seconds that nothing answers", "Turn Living room off for 10 seconds",
            "Turn Living room on, which starts Windows and then Nightjar")) ui.onNodeWithText(step).assertExists()
        ui.onNodeWithText("Cancel").performClick()
        for ((room, name) in listOf("office" to "Office", "living_room" to "Living room")) {
            ui.onNodeWithContentDescription("Turn off $name").performScrollTo().assertIsDisplayed().performClick()
            ui.runOnIdle { assertEquals("turn_off" to room, panel.confirmation!!.run { action to this.room }) }
            ui.onNodeWithText("PC is off · Turn off").assertIsDisplayed()
            ui.onNodeWithText("Cancel").performClick()
        }
        ui.runOnIdle { assertEquals(1, starts); assertNull(panel.confirmation) }
    }

    @Test fun runningPcProtectsBothOutlets() {
        panel.state = Snapshot(listOf(pc.copy(role = Role.FEDORA), outlets(idle, Plug("on", 75.0, "", cloud = true))))
        render()
        ui.onNodeWithText("Outlets are protected while Fedora is running.").performScrollTo().assertIsDisplayed()
        for (name in listOf("Office", "Living room")) {
            ui.onNodeWithContentDescription("Turn off $name").assertDoesNotExist()
            ui.onNodeWithContentDescription("Turn on $name").assertDoesNotExist()
        }
    }

    @Test fun landscapeKeepsTwoFullWidthPanesInEveryState() {
        width = 1280; height = 720; external = true
        render()
        for (state in listOf(Snapshot(), Snapshot(listOf(pc)), Snapshot(listOf(outlets(idle, idle))),
            Snapshot(errors = listOf(OUTLETS_DOWN)))) {
            ui.runOnIdle { panel.state = state }
            val brand = ui.onNodeWithText("limaboot").getUnclippedBoundsInRoot()
            val card = ui.onNodeWithText("OUTLETS").getUnclippedBoundsInRoot()
            val gear = ui.onNodeWithContentDescription("Connections").getUnclippedBoundsInRoot()
            // The phone is narrower than this window, so measure from its own left edge.
            val edge = ui.onNodeWithTag("window").getUnclippedBoundsInRoot().left
            assertTrue("left edge", brand.left - edge < 160.dp)
            assertTrue("right pane", card.left - edge > 640.dp && card.left - edge < 760.dp)
            assertTrue("right edge", gear.right - edge > 1160.dp)
        }
    }

    @Test fun sessionReportIsLocalBoundedAndClearable() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(context.packageName.endsWith(".qa"))
        SessionReport.clear(context)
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
            MaterialTheme(colorScheme = stationColors) { Preparing(panel, 1, "Starting Windows 11", manual = manual) {} }
        }
        ui.onNodeWithText("If Nightjar opens in a window, select").assertExists()
        ui.runOnIdle { manual = false }
        ui.onNodeWithText("If Nightjar opens in a window, select").assertDoesNotExist()
    }

    @Test fun progressReplacesTheTitleAndEveryControlUntilItEnds() {
        external = true
        render()
        ui.runOnIdle { panel.busy = true; panel.notice = "Restarting Office…" }
        ui.onAllNodesWithText("Restarting Office").assertCountEquals(1)
        for (label in listOf("Windows 11", "Start gaming", "Shut down", "Switch to Fedora", "Cancel"))
            ui.onNodeWithText(label).assertDoesNotExist()
        ui.runOnIdle {
            panel.notice = "Making sure the PC is off…"
            panel.countdown = 25
            panel.steps = Steps(listOf("Check", "Turn off", "Turn on"), 1)
        }
        for ((step, state) in listOf("Check" to "Done", "Turn off" to "In progress", "Turn on" to "Next"))
            ui.onNode(hasText(step) and hasStateDescription(state)).assertExists()
        ui.onNodeWithText("No system has answered. 25 s left. Power is unchanged.").assertExists()
        ui.onNodeWithText("Cancel").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(1, cancels) }
        ui.runOnIdle { panel.busy = false; panel.countdown = null; panel.steps = null; panel.notice = "Not confirmed. Refresh before trying again." }
        ui.onNodeWithText("Windows 11").assertIsDisplayed()
        ui.onNodeWithText("Not confirmed. Refresh before trying again.").assertExists()
        ui.runOnIdle { panel.busy = true; panel.notice = "" }
        ui.onNodeWithText("Shut down").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Start gaming").assertIsNotEnabled()
    }

    @Test fun secondaryActionsShareOneShape() {
        panel.state = Snapshot()
        render()
        val idle = ui.onNodeWithText("Wait for PC").getUnclippedBoundsInRoot()
        ui.runOnIdle { panel.waiting = true }
        val waiting = ui.onNodeWithText("Stop waiting").getUnclippedBoundsInRoot()
        assertEquals(idle.left.value, waiting.left.value, .5f)
        assertEquals(idle.right.value, waiting.right.value, .5f)
        assertEquals((idle.bottom - idle.top).value, (waiting.bottom - waiting.top).value, .5f)
    }

    /** Without the VPN there is one way forward, so nothing else competes with it. */
    @Test fun vpnLossLeavesOneFocusedNextStep() {
        width = 1280; height = 720; external = true
        panel.homeRoom = "living_room"
        panel.state = Snapshot(listOf(outlets(idle, idle).guarded(false, true, false)))
        panel.offerVpn = true
        render()
        ui.onNodeWithText("Connect Tailscale").assertIsFocused()
        ui.onNodeWithText("Where is the PC plugged in?").assertDoesNotExist()
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.onNodeWithText("Outlets are protected while the VPN is off.").assertExists()
        for (name in listOf("Office", "Living room")) ui.onNodeWithContentDescription("Turn off $name").assertDoesNotExist()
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
        width = 1280; height = 720; external = true
        panel.state = Snapshot(listOf(outlets(off, off)))
        render()
        ui.onNodeWithText("Start PC only").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Start gaming").assertIsNotEnabled()
        ui.onAllNodesWithText("Office")[0].performClick()
        ui.onNodeWithText("Start PC only").performScrollTo().performClick()
        ui.runOnIdle { assertFalse(panel.confirmation!!.playAfter) }
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Start gaming").performClick()
        ui.runOnIdle {
            assertTrue(panel.confirmation!!.playAfter)
            assertEquals("office", panel.confirmation!!.room)
            assertEquals("power_on", panel.confirmation!!.action)
        }
    }

    @Test fun unavailableHostDoesNotOfferBlindPowerOn() {
        panel.state = Snapshot(errors = listOf(OUTLETS_DOWN))
        render()
        ui.onNodeWithText("Wait for PC").assertIsDisplayed()
        for (label in listOf("Start PC", "Turn on", "Turn off", "Shut down")) ui.onNodeWithText(label).assertDoesNotExist()
        ui.onNodeWithText("The outlet service did not answer. Power is unchanged.").performScrollTo().assertIsDisplayed()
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

    @Test fun aChangedOutletDropsTheRoomChoice() {
        panel.state = Snapshot(listOf(outlets(off, off)))
        render()
        ui.onAllNodesWithText("Office")[0].performClick()
        ui.runOnIdle { width = 820; height = 360 }
        ui.onNodeWithText("Start PC").assertIsEnabled()
        ui.runOnIdle { panel.state = Snapshot(listOf(outlets(off, idle))) }
        ui.onNodeWithText("Start PC").assertIsEnabled()
        ui.runOnIdle { panel.state = Snapshot(listOf(outlets(off, off))) }
        ui.onNodeWithText("Start PC").assertIsNotEnabled()
    }

    @Test fun idleOutletOffersOneConfirmedRestart() {
        width = 1280; height = 720; external = true
        val hub = outlets(Plug("on", 1.8, "", cloud = true), off)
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
        ui.onNodeWithText("Start PC only").performScrollTo().performClick()
        ui.runOnIdle { assertFalse(panel.confirmation!!.playAfter); panel.confirmation = null }
        panel.guardLeft = BOOT_GRACE - 1
        ui.runOnIdle { panel.state = Snapshot(listOf(hub.guarded(true, true, true))) }
        ui.onNodeWithText("Outlets are protected for 5 min after a power request.").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Turn off Office").assertDoesNotExist()
        ui.onNodeWithText("Start PC only").assertDoesNotExist()
        ui.runOnIdle { panel.offerVpn = true; panel.state = Snapshot(listOf(hub.guarded(false, true, false))) }
        ui.onNodeWithText("Connect Tailscale").assertExists()
        ui.onNodeWithText("Start gaming").assertDoesNotExist()
        ui.runOnIdle {
            panel.offerVpn = false
            panel.state = Snapshot(listOf(outlets(Plug("on", 80.0, "", cloud = true), off)))
        }
        ui.onNodeWithContentDescription("Turn off Office").assertDoesNotExist()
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
