package dev.lima.limaboot

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import java.io.IOException
import kotlinx.coroutines.delay
import org.json.JSONObject

/** A pretend PC and two pretend outlets. Nothing here can reach a network or a real relay. */
internal class World(scene: Map<String, String>, private val now: () -> Long = SystemClock::elapsedRealtime) : Grid {
    private val log = mutableListOf<String>()
    private val relay = rooms.associateWith { "on" }.toMutableMap()
    private var plugged = "living_room"
    private var system: Role? = null
    private var next: Pair<Role?, Long>? = null
    private var bootSeconds = 20L
    private val faults = mutableSetOf<String>()

    init { set(scene) }

    /** Keys: office, living_room, plugged, pc (off, windows, fedora), boot (seconds) and faults joined by plus signs. */
    @Synchronized fun set(scene: Map<String, String>) {
        for ((key, value) in scene) when (key) {
            in rooms -> relay[key] = value
            "plugged" -> plugged = value.also { require(it in rooms) }
            "pc" -> { system = Role.entries.find { it.id == value }; next = null }
            "boot" -> bootSeconds = value.toLong()
            "faults" -> { faults.clear(); faults += value.split("+").filter { it.isNotEmpty() } }
            else -> error("Unknown key $key")
        }
    }

    @Synchronized fun history() = log.joinToString(" ")

    private fun advance() {
        val (role, at) = next ?: return
        if (now() >= at) { system = role; next = null }
    }

    private fun boot(role: Role) { next = role to now() + bootSeconds * 1000 }

    @Synchronized private fun watts(room: String) = when {
        "unread" in faults -> null
        relay[room] != "on" || room != plugged -> 0.0
        system != null || (next?.first != null) || "loaded" in faults -> 72.4
        else -> 0.0
    }

    override fun vpn() = "vpn" !in faults

    override suspend fun read(config: Map<Role, Access>, rooms: Map<String, String>, probeStream: Boolean,
                              onHost: (Host) -> Unit): Snapshot {
        delay(700)
        if ("slow" in faults) delay(8_000)
        return synchronized(this) {
            advance()
            val token = "a".repeat(32)
            val pc = system?.takeIf { vpn() && it in config && "service" !in faults }?.let {
                Host(it, it.id, setOf("switch", "shutdown"), it == Role.WINDOWS && "stream" !in faults, emptyMap(), token)
            }?.also(onHost)
            val hub = if (rooms.isEmpty() || "cloud" in faults) null else Host(Role.PLUGS, "direct",
                setOf("power_on") + cuts, false, relay.mapValues { (room, state) -> Plug(state, watts(room), "", cloud = true) }, direct = true)
            val errors = listOfNotNull(
                "Windows 11 · $NO_SERVICE".takeIf { "service" in faults },
                OUTLETS_DOWN.takeIf { rooms.isNotEmpty() && "cloud" in faults })
            Snapshot(listOfNotNull(pc, hub), errors)
        }
    }

    override suspend fun switch(ids: Map<String, String>, room: String, on: Boolean) {
        delay(500)
        synchronized(this) {
            log += "$room=${if (on) "on" else "off"}"
            if ("refuse" in faults) throw IOException("Simulated failure")
            if (("ignore_off" in faults && !on) || ("ignore_on" in faults && on)) return
            val changed = (relay[room] == "on") != on
            relay[room] = if (on) "on" else "off"
            if (room == plugged && changed) {
                system = null
                next = null
                if (on) boot(Role.WINDOWS)
            }
            if ("lost_ack" in faults && on) throw IOException("Simulated lost acknowledgment")
        }
    }

    override suspend fun send(access: Access, host: Host, action: String, room: String) {
        delay(300)
        synchronized(this) {
            log += "${host.role.id}:$action"
            if (action == "shutdown") next = null to now() + 8_000
            else { system = null; boot(if (host.role == Role.FEDORA) Role.WINDOWS else Role.FEDORA) }
        }
    }
}

/**
 * Drives [World] over ADB. The QA app stays empty until a scene is set, and "clear" empties it again.
 *
 * content call --uri content://br.dev.estacao.qa.simulator --method set --arg office=on,living_room=on,pc=off
 */
class Simulator : ContentProvider() {
    private val preferences get() = requireNotNull(context).getSharedPreferences("simulator", Context.MODE_PRIVATE)
    private var world: World? = null

    private fun parse(text: String) = text.split(",").filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=") }

    private fun install(scene: String) {
        val made = World(parse(scene))
        world = made
        Grid.create = { _, _ -> made }
    }

    override fun onCreate(): Boolean {
        preferences.getString("scene", null)?.let(::install)
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val context = requireNotNull(context)
        val vault = Vault(context)
        when (method) {
            "set" -> {
                val scene = arg.orEmpty()
                val live = world
                if (live != null) live.set(parse(scene)) else {
                    vault.save(listOf(Role.WINDOWS, Role.FEDORA).associateWith { Access("https://${it.id}.example.ts.net", "a".repeat(32)) })
                    vault.write("tuya", JSONObject())
                    vault.write("rooms", JSONObject(rooms.associateWith { "simulated_$it" }))
                    context.getSharedPreferences("display", 0).edit().putString("nightjar", "Simulated PC").commit()
                    install(scene)
                }
                // A restarted app must show the newest scene, not the first one.
                preferences.edit().putString("scene", scene).commit()
            }
            "log" -> Unit
            "clear" -> {
                for (slot in listOf("config", "tuya", "rooms")) vault.forget(slot)
                context.getSharedPreferences("display", 0).edit().clear().commit()
                preferences.edit().clear().commit()
            }
            else -> error("Unknown method")
        }
        return Bundle().apply { putString("writes", world?.history().orEmpty()) }
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
