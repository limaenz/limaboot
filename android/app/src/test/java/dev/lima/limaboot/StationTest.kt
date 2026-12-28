package dev.lima.limaboot

import java.time.Instant
import java.time.ZoneOffset
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StationTest {
    @Test fun onlyTheSmartLifeSceneWidgetIsEligible() {
        val receiver = "com.thingclips.smart.scene.widget.SceneAppWidget"
        assertTrue(sceneProvider("com.tuya.smartlife", receiver))
        assertTrue(sceneProvider("com.tuya.smart", receiver))
        assertFalse(sceneProvider("com.tuya.smartlife.other", receiver))
        assertFalse(sceneProvider("com.tuya.smartlife", "com.thingclips.smart.luncherwidget.provider.DeviceWidgetProvider"))
        assertFalse(sceneProvider("com.tuya.smartlife", receiver + "Other"))
    }

    @Test fun aShutdownNeverInfersPowerLossFromConnectivity() {
        val before = Snapshot(listOf(fedora, hub("on")))
        val review = before.shutdownReview(true)!!
        assertEquals("Office", review.lastRoom)
        assertTrue(review.guidance(before).contains("still responding"))
        assertTrue(review.guidance(Snapshot()).contains("Offline does not mean off"))
        assertTrue(before.shutdownReview(false)!!.guidance(Snapshot()).contains("not confirmed"))
        assertNull(Snapshot(listOf(fedora, windows)).shutdownReview(true))
    }

    @Test fun unknownRelaysNeverIdentifyThePlug() {
        assertNull(Snapshot(listOf(windows)).shutdownReview(true)!!.lastRoom)
        for (state in listOf("off", "unavailable")) {
            assertNull(Snapshot(listOf(windows, hub(state))).shutdownReview(true)!!.lastRoom)
        }
        val both = hub("on").plugs.mapValues { it.value.copy(relay = "on") }
        assertNull(Snapshot(listOf(windows.copy(plugs = both))).shutdownReview(true)!!.lastRoom)
        val living = both + ("office" to both.getValue("office").copy(relay = "off"))
        assertEquals("Living room", Snapshot(listOf(fedora.copy(plugs = living))).shutdownReview(true)!!.lastRoom)
    }

    @Test fun energyUsesItsOwnTimestampAndNeverInventsZero() {
        val now = Instant.parse("2026-12-28T20:40:00Z")
        val plug = Plug("on", 121.5, now.toString(), 0.154, "2026-12-28T20:32:29Z")
        fun line(p: Plug) = p.energyReading(now, ZoneOffset.UTC)
        assertEquals("Home Assistant · 0.154 kWh · Dec 28, 8:32 PM", line(plug))
        assertNull(line(plug.copy(energyKwh = null)))
        assertNull(line(plug.copy(energyKwh = -1.0)))
        assertNull(line(plug.copy(energyUpdated = "")))
        assertNull(line(plug.copy(energyUpdated = now.plusSeconds(61).toString())))
    }

    @Test fun windowSizes() {
        assertFalse(useColumns(384f, 820f))
        assertTrue(useColumns(820f, 384f))
        assertTrue(useColumns(640f, 340f))
        assertFalse(useColumns(480f, 340f))
        assertTrue(useColumns(1440f, 900f))
    }
    private val fedora = Host(Role.FEDORA, "1", setOf("switch"), false, emptyMap())
    private val windows = fedora.copy(role = Role.WINDOWS)
    private fun hub(relay: String): Host = parseHost(Role.PLUGS, JSONObject("""
        {"role":"plugs","instance":"abc","challenge":"0123456789abcdef0123456789abcdef","actions":["power_on"],"plugs":{
          "living_room":{"relay":"off","watts":"0.0","updated":"2026-12-28T18:36:03Z"},
          "office":{"relay":"$relay","watts":"125.3","updated":"2026-12-28T18:44:00Z"}
        }}
    """))

    @Test fun powerRequiresBothOffAndNoVisibleHost() {
        assertFalse(Snapshot(listOf(hub("on"))).canStart)
        assertFalse(Snapshot(listOf(hub("unavailable"))).canStart)
        assertFalse(Snapshot(listOf(hub("off"), fedora)).canStart)
        assertTrue(Snapshot(listOf(hub("off"))).canStart)
        assertFalse(Snapshot().canStart)
    }

    @Test fun twoSystemsBlockActions() {
        val state = Snapshot(listOf(fedora, windows, hub("off")))
        assertNull(state.pc)
        assertTrue(state.conflict)
        assertFalse(state.canStart)
    }

    @Test fun endpointsUsePrivateHttpsNames() {
        val access = Access("https://fedora.example.ts.net:8443", "a".repeat(40))
        assertTrue(access.valid())
        assertFalse(access.copy(url = "http://fedora.example.ts.net").valid())
        assertFalse(access.copy(url = "https://x.ts.net.other.com").valid())
        assertFalse(access.copy(url = "https://user:pw@x.ts.net").valid())
        assertFalse(access.copy(key = "").valid())
    }

    @Test(expected = IllegalArgumentException::class)
    fun mismatchedHostIsRejected() {
        parseHost(Role.FEDORA, JSONObject("""{"role":"windows"}"""))
    }

    @Test fun confirmationExpiresEvenAfterSleep() {
        val request = Confirmation(fedora, "switch", "Switch", "", "", 300L)
        assertTrue(request.current(30_299L))
        assertFalse(request.current(30_300L))
        assertFalse(request.current(299L))
    }

    @Test fun onlyTheFreshTargetCanReceiveAnAction() {
        val fresh = fedora.copy(challenge = "1".repeat(32))
        fun check(vararg hosts: Host) = Snapshot(hosts.toList()).verifiedTarget(fedora, "switch", "")
        assertSame(fresh, check(fresh))
        assertNull(check(fedora))
        assertNull(check(fresh, windows))
        assertNull(check(fresh.copy(instance = "new")))
        assertNull(check(fresh.copy(actions = emptySet())))
        assertNull(check(fresh.copy(role = Role.WINDOWS)))
        assertNull(check())
    }

    @Test fun powerOnChecksTheRoomAndBothRelaysAgain() {
        val start = hub("off")
        fun target(state: Host, room: String) = Snapshot(listOf(state)).verifiedTarget(start, "power_on", room)
        assertSame(start, target(start, "living_room"))
        assertNull(target(start, "garage"))
        assertNull(target(hub("on"), "living_room"))
        assertNull(target(hub("unavailable"), "office"))
    }

    @Test fun oldServiceShowsStatusWithoutControls() {
        val host = parseHost(Role.FEDORA, JSONObject("""{"role":"fedora","instance":"1","actions":["shutdown"]}"""))
        assertTrue(host.actions.isEmpty())
        assertTrue(host.needsUpdate)
    }

    @Test fun distinguishOldReportsFromFreshPower() {
        val now = Instant.parse("2026-12-28T19:40:00Z")
        fun display(seconds: Long) = Plug("off", 0.0, now.minusSeconds(seconds).toString()).reading(now, ZoneOffset.UTC)
        assertEquals("0.0 W · Dec 28, 7:35 PM", display(299))
        assertTrue(display(300).startsWith("Last report: "))
        assertEquals("Check device clocks", display(-61))
        assertEquals("No report time", Plug("off", 0.0, "").reading(now, ZoneOffset.UTC))
        assertEquals("No reading", Plug("on", Double.NaN, "").reading(now, ZoneOffset.UTC))
    }
}
