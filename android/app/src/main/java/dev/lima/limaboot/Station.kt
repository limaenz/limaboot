package dev.lima.limaboot

import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

fun useColumns(width: Float, height: Float) = width >= 730f || width >= 580f && width > height

enum class Role(val id: String, val title: String) {
    WINDOWS("windows", "Windows 11"), FEDORA("fedora", "Fedora"), PLUGS("plugs", "Smart plugs")
}

data class Access(val url: String = "", val key: String = "") {
    override fun toString() = "Access(configured=${url.isNotEmpty()})"

    fun valid(): Boolean {
        if (url.isEmpty()) return key.isEmpty()
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.host.endsWith(".ts.net") &&
            parsed.username.isEmpty() && parsed.password.isEmpty() && parsed.encodedPath == "/" &&
            parsed.query == null && parsed.fragment == null && key.matches(Regex("[A-Za-z0-9]{32,128}"))
    }
}

data class Plug(val relay: String, val watts: Double?, val updated: String,
                val energyKwh: Double? = null, val energyUpdated: String = "") {
    fun energyReading(now: Instant, zone: ZoneId): String? {
        val value = energyKwh?.takeIf { it.isFinite() && it >= 0 } ?: return null
        val time = runCatching { OffsetDateTime.parse(energyUpdated).toInstant() }.getOrNull() ?: return null
        if (time > now.plusSeconds(60)) return null
        val stamp = time.atZone(zone).format(DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US))
        return String.format(Locale.US, "Home Assistant · %.3f kWh · %s", value, stamp)
    }

    fun reading(now: Instant, zone: ZoneId): String {
        val value = watts?.takeIf { it.isFinite() && it >= 0 } ?: return "No reading"
        val time = runCatching { OffsetDateTime.parse(updated).toInstant() }.getOrNull()
            ?: return "No report time"
        if (time > now.plusSeconds(60)) return "Check device clocks"
        val stamp = time.atZone(zone).format(DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US))
        val label = if (time <= now.minusSeconds(300)) "Last report: " else ""
        return "$label$value W · $stamp"
    }
}
data class Host(
    val role: Role,
    val instance: String,
    val actions: Set<String>,
    val streamPort: Boolean,
    val plugs: Map<String, Plug>,
    val challenge: String? = null,
    val needsUpdate: Boolean = false
)
data class ShutdownReview(val system: Role, val lastRoom: String?, val accepted: Boolean) {
    fun guidance(status: Snapshot): String = when {
        status.pc != null || status.conflict -> "A computer is still responding. Leave the plug on."
        !accepted -> "The request was not confirmed. Leave the plug on and check the computer."
        else -> "Offline does not mean off. Verify a full shutdown and check the correct plug in Smart Life. If unsure, leave it on."
    }
}

data class Snapshot(val hosts: List<Host> = emptyList(), val errors: List<String> = emptyList(),
                    val checkedAt: Instant = Instant.now()) {
    private val computers = hosts.filter { it.role != Role.PLUGS }
    val pc = computers.singleOrNull()
    val conflict = computers.size > 1
    val hub = hosts.find { it.role == Role.PLUGS }
    val telemetry = hub ?: pc?.takeIf { it.plugs.isNotEmpty() }
    fun shutdownReview(accepted: Boolean): ShutdownReview? {
        val computer = pc ?: return null
        val relays = telemetry?.plugs.orEmpty()
        val room = if (relays.keys == setOf("office", "living_room")) {
            when (relays["office"]?.relay to relays["living_room"]?.relay) {
                "on" to "off" -> "Office"
                "off" to "on" -> "Living room"
                else -> null
            }
        } else null
        return ShutdownReview(computer.role, room, accepted)
    }

    fun verifiedTarget(original: Host, action: String, room: String): Host? {
        val target = when (action) {
            "power_on" -> hub?.takeIf { canStart && room in it.plugs }
            "switch", "shutdown" -> pc
            else -> null
        }
        return target?.takeIf {
            it.role == original.role && it.instance == original.instance &&
                action in original.actions && action in it.actions && it.challenge != null
        }
    }

    val canStart = computers.isEmpty() && hub != null && "power_on" in hub.actions &&
        hub.plugs.size == 2 && hub.plugs.values.all { it.relay == "off" }
}

fun parseHost(role: Role, raw: JSONObject): Host {
    require(raw.getString("role") == role.id)
    val actions = raw.getJSONArray("actions")
    val plugs = if (role == Role.PLUGS || raw.has("plugs")) {
        listOf("living_room", "office").associateWith { room ->
            val plug = raw.getJSONObject("plugs").getJSONObject(room)
            Plug(plug.getString("relay"), plug.optString("watts").toDoubleOrNull(), plug.getString("updated"),
                plug.optString("energyKwh").toDoubleOrNull(), plug.optString("energyUpdated"))
        }
    } else emptyMap()
    val token = raw.optString("challenge").takeIf { it.matches(Regex("[a-f0-9]{32}")) }
    val allowed = if (token != null) (0 until actions.length()).map { actions.getString(it) }.toSet() else emptySet()
    return Host(role, raw.getString("instance"), allowed, raw.optBoolean("streamPort"), plugs, token, token == null && actions.length() > 0)
}

object Station {
    private val client = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(4, TimeUnit.SECONDS).callTimeout(9, TimeUnit.SECONDS).build()

    private fun request(access: Access, body: JSONObject? = null): JSONObject {
        require(access.valid() && access.url.isNotEmpty())
        val path = if (body == null) "/status" else "/action"
        val request = Request.Builder().url(access.url.trimEnd('/') + path)
            .header("Authorization", "Bearer " + access.key)
        if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
        client.newCall(request.build()).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP " + it.code)
            return JSONObject(it.body!!.string())
        }
    }

    suspend fun read(config: Map<Role, Access>): Snapshot = coroutineScope {
        val pending = config.filterValues { it.url.isNotEmpty() }.mapValues { (role, access) ->
            async(Dispatchers.IO) { runCatching { parseHost(role, request(access)) } }
        }
        val results = pending.mapValues { it.value.await() }
        val errors = results.mapNotNull { (role, result) ->
            val error = result.exceptionOrNull() ?: return@mapNotNull null
            val reason = when (error.message) {
                "HTTP 401" -> "key rejected"
                "HTTP 502" -> "integration unavailable"
                else -> if (error is IOException) "unreachable" else "invalid response"
            }
            role.title + " · " + reason
        }
        val hosts = results.values.mapNotNull { it.getOrNull() }
        Snapshot(hosts, errors + hosts.filter { it.needsUpdate }.map { it.role.title + " · Update service for controls" })
    }

    suspend fun send(access: Access, host: Host, action: String, room: String) = withContext(Dispatchers.IO) {
        require(action in host.actions)
        val body = JSONObject().put("instance", host.instance).put("action", action)
            .put("challenge", requireNotNull(host.challenge))
        if (action == "power_on") body.put("room", room)
        check(request(access, body).getBoolean("accepted"))
    }
}
