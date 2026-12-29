package dev.lima.limaboot

import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.*
import org.junit.Test

class ActivityLifecycleTest {
    companion object { @org.junit.BeforeClass @JvmStatic fun awake() = KeepAwake.register() }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun launch(): ActivityScenario<MainActivity> {
        val context = instrumentation.targetContext
        check(context.packageName == "br.dev.estacao.qa")
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        return ActivityScenario.launch(intent)
    }

    private fun simulatedRequest() = Confirmation(
        Host(Role.PLUGS, "fixture", setOf("restart", "power_on"), false,
            rooms.associateWith { Plug(if (it == "office") "on" else "off", 1.0, "") }, direct = true),
        "restart", "Fixture", "", "office"
    )

    @Test fun pauseClearsConsentAndAnotherPanelCannotOverlapACommand() {
        val events = mutableListOf<Lifecycle.Event>()
        // Keep the private production lock private. Simulate a suspended write without
        // installing credentials or replacing the application's network transport.
        val lock = Panel::class.java.getDeclaredField("commands").apply { isAccessible = true }.get(null) as Mutex
        lateinit var firstPanel: Panel
        launch().use { first ->
            first.onActivity { activity ->
                activity.lifecycle.addObserver(LifecycleEventObserver { _, event -> events.add(event) })
                firstPanel = ViewModelProvider(activity)[Panel::class.java]
                check(firstPanel.config.isEmpty() && firstPanel.ids.isEmpty())
                firstPanel.confirmation = simulatedRequest()
            }
            first.moveToState(Lifecycle.State.STARTED)
            instrumentation.runOnMainSync {
                assertTrue(events.contains(Lifecycle.Event.ON_PAUSE))
                assertNull(firstPanel.confirmation)
            }
            first.moveToState(Lifecycle.State.CREATED)
            instrumentation.runOnMainSync {
                assertTrue(events.indexOf(Lifecycle.Event.ON_STOP) > events.indexOf(Lifecycle.Event.ON_PAUSE))
            }
            launch().use { second ->
                fun request(expected: String) {
                    second.onActivity { activity ->
                        val panel = ViewModelProvider(activity)[Panel::class.java]
                        assertNotSame(firstPanel, panel)
                        check(panel.config.isEmpty() && panel.ids.isEmpty())
                        val item = simulatedRequest()
                        panel.confirmation = item
                        panel.confirm(item)
                        assertNull(panel.confirmation)
                        assertEquals(expected, panel.notice)
                        assertFalse(panel.busy)
                    }
                }
                assertTrue(lock.tryLock(firstPanel))
                try {
                    request("Another command is in progress. Refresh before retrying.")
                } finally {
                    lock.unlock(firstPanel)
                }
                request("Status changed. Check your PC.")
            }
            first.moveToState(Lifecycle.State.RESUMED)
            first.onActivity {
                assertSame(firstPanel, ViewModelProvider(it)[Panel::class.java])
                assertNull(firstPanel.confirmation)
                assertFalse(firstPanel.launchDesktop)
            }
        }
    }
}
