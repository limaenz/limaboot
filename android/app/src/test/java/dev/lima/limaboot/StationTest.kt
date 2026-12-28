package dev.lima.limaboot

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StationTest {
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
        {"role":"plugs","instance":"abc","actions":["power_on"],"plugs":{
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
}
