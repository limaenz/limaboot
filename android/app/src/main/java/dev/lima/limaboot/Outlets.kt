package dev.lima.limaboot

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

internal val rooms = listOf("office", "living_room")
internal fun roomTitle(room: String) = when (room) {
    "office" -> "Office"
    "living_room" -> "Living room"
    else -> error("Unknown room")
}

internal fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

internal fun parseOutlet(device: JSONObject): Plug {
    val unavailable = Plug("unavailable", null, "")
    if (device.opt("online") != true || device.optString("category") != "cz") return unavailable
    val status = device.getJSONArray("status").objects()
    val relay = when (status.singleOrNull { it.optString("code") == "switch_1" }?.opt("value")) {
        true -> "on"
        false -> "off"
        else -> return unavailable
    }
    val raw = status.singleOrNull { it.optString("code") == "cur_power" }?.opt("value") as? Number
    val watts = raw?.toDouble()?.takeIf { it in 0.0..200000.0 }?.div(10)
    // The cloud returns the last reported value without its measurement time.
    return Plug(relay, watts, "", cloud = true)
}

internal fun validRooms(mapping: Map<String, String>) = mapping.keys == rooms.toSet() &&
    mapping.values.toSet().size == 2 && mapping.values.all { it.matches(Regex("[A-Za-z0-9_-]{5,80}")) }

internal class Outlets(private val vault: Vault) {
    val api = TuyaApi(vault)
    fun linked() = vault.read("tuya") != null
    fun mapping(): Map<String, String> {
        val data = vault.read("rooms") ?: return emptyMap()
        return rooms.associateWith { data.getString(it) }.also { require(validRooms(it)) }
    }

    fun discover(): Map<String, String> {
        val homes = api.call("/v1.0/m/life/users/homes").getJSONArray("result").objects()
        return homes.flatMap { home ->
            api.call("/v1.0/m/life/ha/home/devices", JSONObject().put("homeId", home.getString("ownerId")))
                .getJSONArray("result").objects()
        }.filter { it.optString("category") == "cz" &&
            it.getJSONArray("status").objects().any { s -> s.optString("code") == "switch_1" }
        }.associate { it.getString("id") to it.getString("name") }
    }

    fun bind(ids: Map<String, String>) {
        require(validRooms(ids))
        for (id in ids.values) {
            val status = api.call("/v1.1/m/life/$id/specifications").getJSONObject("result")
                .getJSONArray("status").objects()
            val power = status.single { it.getString("code") == "cur_power" }
            val unit = JSONObject(power.getString("values"))
            require(unit.getString("unit") == "W" && unit.getInt("scale") == 1)
        }
        vault.write("rooms", JSONObject(ids))
    }

    fun read(ids: Map<String, String>): Host {
        require(validRooms(ids))
        val devices = api.call("/v1.0/m/life/ha/devices/detail",
            JSONObject().put("devIds", rooms.joinToString(",") { ids.getValue(it) }))
            .getJSONArray("result").objects()
        val plugs = ids.mapValues { (_, id) -> parseOutlet(devices.single { it.getString("id") == id }) }
        return Host(Role.PLUGS, "direct", setOf("power_on") + cuts, false, plugs, direct = true)
    }

    fun switch(ids: Map<String, String>, room: String, on: Boolean) {
        require(validRooms(ids) && ids == mapping())
        val id = ids.getValue(room)
        val command = JSONObject().put("code", "switch_1").put("value", on)
        val result = api.call("/v1.1/m/thing/$id/commands",
            body = JSONObject().put("commands", JSONArray().put(command)))
        check(result.opt("result") != false)
    }
}

// The cloud can repeat an old low reading for minutes while the PC is already booting.
internal const val BOOT_GRACE = 5 * 60 * 1000L
internal fun booting(start: Long, now: Long) = start >= 0 && now >= start && now - start < BOOT_GRACE

// Integrate only adjacent, observed samples. Gaps and unavailable data reset the estimate.
internal data class EnergyWindow(val start: Instant, val end: Instant, val watts: Double, val wh: Double = 0.0) {
    fun next(at: Instant, sample: Double): EnergyWindow {
        val delta = at.toEpochMilli() - end.toEpochMilli()
        if (delta !in 1..45_000) return EnergyWindow(at, at, sample)
        return EnergyWindow(start, at, sample, wh + (sample + watts) * delta / 7_200_000.0)
    }
}
