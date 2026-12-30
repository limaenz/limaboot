package dev.lima.limaboot

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OutletsTest {
    private val time = Instant.parse("2026-12-29T05:00:00Z")
    private fun device() = JSONObject("""{"category":"cz","online":true,"status":[
        {"code":"switch_1","value":true},{"code":"cur_power","value":1051},{"code":"add_ele","value":32}]}""")
    private val hub = Host(Role.PLUGS, "direct", setOf("power_on"), false, mapOf(
        "office" to Plug("on", 2.0, "", cloud = true),
        "living_room" to Plug("off", 0.0, "", cloud = true)), direct = true)

    @Test fun cloudValuesHaveNoInventedTimestampOrDailyTotal() {
        val outlet = parseOutlet(device())
        assertEquals("on", outlet.relay)
        assertEquals(105.1, outlet.watts!!, 0.001)
        assertNull(outlet.energyKwh)
        assertEquals("", outlet.updated)
        assertFalse(Snapshot(listOf(hub)).canStart)
    }

    @Test fun unavailableIsNeverOff() {
        assertNull(parseOutlet(device().put("online", false)).watts)
        assertEquals("unavailable", parseOutlet(device().put("category", "light")).relay)
        val bad = device()
        bad.getJSONArray("status").getJSONObject(0).put("value", "false")
        assertEquals("unavailable", parseOutlet(bad).relay)
    }

    @Test fun bindOnlyTwoDistinctDevices() {
        assertTrue(validRooms(mapOf("office" to "outlet1", "living_room" to "outlet2")))
        assertFalse(validRooms(mapOf("office" to "outlet1", "living_room" to "outlet1")))
        assertFalse(validRooms(mapOf("office" to "outlet1", "living_room" to "/another")))
        assertFalse(validRooms(mapOf("office" to "outlet1")))
    }

    @Test fun turningOffNeedsAnIdleOutletAndNoSignOfThePc() {
        val able = hub.copy(actions = hub.actions + cuts)
        val snapshot = Snapshot(listOf(able), checkedAt = time)
        assertNull(snapshot.cutHold("office"))
        assertEquals(Hold.OFF, snapshot.cutHold("living_room"))
        assertEquals(Hold.INDIRECT, Snapshot(listOf(hub)).cutHold("office"))
        assertEquals(Hold.SERVICE, snapshot.copy(errors = listOf("key rejected")).cutHold("office"))
        assertEquals(Hold.RUNNING, snapshot.copy(hosts = listOf(able, able.copy(role = Role.WINDOWS))).cutHold("office"))
        for ((value, hold) in listOf(null to Hold.UNREAD, 5.1 to Hold.LOADED, Double.NaN to Hold.UNREAD, -1.0 to Hold.UNREAD)) {
            val changed = able.plugs + ("office" to able.plugs.getValue("office").copy(watts = value))
            assertEquals(hold, snapshot.copy(hosts = listOf(able.copy(plugs = changed))).cutHold("office"))
        }
    }

    @Test fun integrationResetsAfterDiscontinuity() {
        val start = EnergyWindow(time, time, 100.0)
        val next = start.next(time.plusSeconds(30), 140.0)
        assertEquals(1.0, next.wh, 0.0001)
        assertEquals(0.0, next.next(time.plusSeconds(90), 120.0).wh, 0.0001)
        assertEquals(0.0, next.next(time, 120.0).wh, 0.0001)
    }

    @Test fun sharingSdkFixture() {
        val api = SharingEnvelope("test-id", "test-refresh")
        val payload = """{"devIds":"office,living"}"""
        val fixture = "dGVzdG5vbmNlMTIz88/KQHno6h+gh7PDBOGcKQsv50HtFLQ56ToHMM35VlgLJzuhpds9uP+r"
        assertEquals(fixture, api.seal(payload, "testnonce123".toByteArray()))
        assertEquals(payload, api.open(fixture))
        assertEquals("c8b12f4b932df5508b900bf5c114ac8a3d06b79edaf81f6f22ef5003413d7385",
            api.headers("test-access", 1234, fixture)["X-sign"])
        assertTrue(runCatching { api.open(fixture.dropLast(1) + "x") }.isFailure)
    }

    @Test fun restrictRegionalEndpoint() {
        assertTrue(validEndpoint("https://apigw.tuyaus.com"))
        assertFalse(validEndpoint("http://apigw.tuyaus.com"))
        assertFalse(validEndpoint("https://apigw.tuyaus.com.example.net"))
        assertFalse(validEndpoint("https://apigw.tuyaus.com@other.net"))
    }
}
