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

fun useColumns(width: Float, height: Float) = width >= 580f && width > height

enum class Role(val id: String, val title: String) {
    WINDOWS("windows", "Windows 11"), FEDORA("fedora", "Fedora"), PLUGS("plugs", "Smart plugs")
}

internal fun Map<Role, Access>.bothSystemsConfigured() =
    listOf(Role.WINDOWS, Role.FEDORA).all { role ->
        get(role)?.let { it.url.isNotBlank() && it.valid() } == true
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

internal const val CLOCK_12 = "h:mm a"
internal const val CLOCK_24 = "HH:mm"

data class Plug(val relay: String, val watts: Double?, val updated: String,
                val energyKwh: Double? = null, val energyUpdated: String = "", val cloud: Boolean = false) {
    fun energyReading(now: Instant, zone: ZoneId, clock: String = CLOCK_12): String? {
        val value = energyKwh?.takeIf { it.isFinite() && it >= 0 } ?: return null
        val time = runCatching { OffsetDateTime.parse(energyUpdated).toInstant() }.getOrNull() ?: return null
        if (time > now.plusSeconds(60)) return null
        val stamp = time.atZone(zone).format(DateTimeFormatter.ofPattern("MMM d, $clock", Locale.US))
        return String.format(Locale.US, "Home Assistant · %.3f kWh · %s", value, stamp)
    }

    fun reading(now: Instant, zone: ZoneId, clock: String = CLOCK_12): String {
        val value = watts?.takeIf { it.isFinite() && it >= 0 } ?: return "No reading"
        val time = runCatching { OffsetDateTime.parse(updated).toInstant() }.getOrNull()
            ?: return "No report time"
        if (time > now.plusSeconds(60)) return "Check device clocks"
        val stamp = time.atZone(zone).format(DateTimeFormatter.ofPattern("MMM d, $clock", Locale.US))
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
    val needsUpdate: Boolean = false,
    val direct: Boolean = false,
    val restartDeferred: Boolean = false
)

// This provisional threshold has not been calibrated. A sleeping PC can fit it,
// so a low reading only permits a question to the user. It never authorizes a relay command alone.
internal const val RESTING_WATTS = 5.0
internal fun Double?.resting() = this != null && this in 0.0..RESTING_WATTS

data class ShutdownReview(val system: Role, val lastRoom: String?, val accepted: Boolean,
    val requestedAt: Instant = Instant.now(), val loaded: Boolean = false) {
    fun retain(status: Snapshot, previouslyOffline: Boolean): Boolean {
        if (expired(status.checkedAt) || status.conflict) return false
        if (status.pc != null && (previouslyOffline || status.pc.role != system)) return false
        if (!loaded) return true
        val hub = status.hub ?: return false
        return hub.direct && hub.plugs.keys == rooms.toSet() && rooms.all {
            hub.plugs[it]?.relay == if (roomTitle(it) == lastRoom) "on" else "off"
        }
    }

    fun expired(now: Instant) = now.isBefore(requestedAt) || now.isAfter(requestedAt.plusSeconds(300))

    fun eligible(status: Snapshot, room: String): Boolean {
        val elapsed = java.time.Duration.between(requestedAt, status.checkedAt).seconds
        if (!loaded || expired(status.checkedAt) || elapsed !in 30L..300L) return false
        if (!accepted || status.pc != null || status.conflict || status.errors.isNotEmpty()) return false
        if (room !in rooms || lastRoom != roomTitle(room)) return false
        val hub = status.hub?.takeIf { it.direct } ?: return false
        if (hub.plugs.keys != rooms.toSet()) return false
        val plug = hub.plugs[room] ?: return false
        return plug.relay == "on" && plug.watts.resting() &&
            hub.plugs[rooms.single { it != room }]?.relay == "off"
    }

    fun guidance(status: Snapshot): String = when {
        status.pc != null || status.conflict -> "A computer is still responding. Leave the plug on."
        !accepted -> "The request was not confirmed. Leave the plug on and check the computer."
        !loaded -> "Offline does not mean off. Leave power connected. No verified outlet baseline."
        else -> "Offline does not mean off. Verify a full shutdown before disconnecting power."
    }
}

data class Snapshot(val hosts: List<Host> = emptyList(), val errors: List<String> = emptyList(),
                    val checkedAt: Instant = Instant.now()) {
    private val computers = hosts.filter { it.role != Role.PLUGS }
    val pc = computers.singleOrNull()
    val conflict = computers.size > 1
    val hub = hosts.singleOrNull { it.role == Role.PLUGS }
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
        val loaded = hub?.direct == true && rooms.any {
            roomTitle(it) == room && relays[it]?.watts?.let { watts -> watts.isFinite() && watts > 10.0 } == true
        }
        return ShutdownReview(computer.role, room, accepted, checkedAt, loaded)
    }

    fun verifiedTarget(original: Host, action: String, room: String): Host? {
        val target = when (action) {
            "power_on" -> hub?.takeIf { canStart && room in it.plugs }
            "restart" -> hub?.takeIf { restartRoom == room && Snapshot(listOf(original)).restartRoom == room }
            "switch", "shutdown" -> pc
            else -> null
        }
        return target?.takeIf {
            it.role == original.role && it.instance == original.instance && it.direct == original.direct &&
                action in original.actions && action in it.actions && (it.challenge != null || it.direct)
        }
    }

    val canStart = computers.isEmpty() && errors.isEmpty() && hub != null && "power_on" in hub.actions &&
        hub.plugs.keys == rooms.toSet() && hub.plugs.values.all { it.relay == "off" }

    /** The only powered room, without judging how much it draws. */
    val poweredRoom = hub?.takeIf { it.direct && it.plugs.keys == rooms.toSet() }?.plugs?.let { plugs ->
        rooms.singleOrNull { plugs[it]?.relay == "on" }?.takeIf { on -> rooms.all { it == on || plugs[it]?.relay == "off" } }
    }

    /** Any responding PC vetoes a restart. The meter must report a resting load. */
    val restartRoom = poweredRoom?.takeIf {
        computers.isEmpty() && errors.isEmpty() && "restart" in hub!!.actions && hub.plugs[it]?.watts.resting()
    }
}

fun parseHost(role: Role, raw: JSONObject): Host {
    require(raw.getString("role") == role.id)
    require(raw.getString("instance").isNotBlank())
    val actions = raw.getJSONArray("actions")
    val plugs = if (role == Role.PLUGS || raw.has("plugs")) {
        listOf("living_room", "office").associateWith { room ->
            val plug = raw.getJSONObject("plugs").getJSONObject(room)
            Plug(plug.getString("relay"), plug.optString("watts").toDoubleOrNull(), plug.getString("updated"),
                plug.optString("energyKwh").toDoubleOrNull(), plug.optString("energyUpdated"))
        }
    } else emptyMap()
    val token = raw.optString("challenge").takeIf { it.matches(Regex("[a-f0-9]{32}")) }
    val supported = if (role == Role.PLUGS) setOf("power_on") else setOf("shutdown", "switch")
    val allowed = if (token != null) (0 until actions.length()).map { actions.getString(it) }.intersect(supported)
        else emptySet()
    return Host(role, raw.getString("instance"), allowed, raw.optBoolean("streamPort"), plugs, token, token == null && actions.length() > 0)
}

object Station {
    private val client = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(2, TimeUnit.SECONDS).callTimeout(4, TimeUnit.SECONDS).build()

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

    // The legacy Windows service checks loopback. Rubylight can listen only on Tailscale.
    private fun reachesStream(access: Access): Boolean {
        val name = access.url.toHttpUrlOrNull()?.host ?: return false
        return runCatching {
            val ip = java.net.InetAddress.getAllByName(name).firstOrNull {
                val b = it.address
                b.size == 4 && b[0].toInt() == 100 && b[1].toInt() and 255 in 64..127
            } ?: return false
            listOf(48989, 47989).any { port ->
                runCatching {
                    java.net.Socket().use { socket ->
                        socket.connect(java.net.InetSocketAddress(ip, port), 600)
                        socket.soTimeout = 800
                        val get = "GET /serverinfo HTTP/1.0\r\nHost: $name\r\nConnection: close\r\n\r\n"
                        socket.getOutputStream().write(get.toByteArray())
                        val reader = socket.getInputStream().bufferedReader()
                        val xml = StringBuilder()
                        val block = CharArray(1024)
                        while (xml.length < 16384) {
                            val n = reader.read(block)
                            if (n < 0) break
                            xml.append(block, 0, n)
                            if ("</root>" in xml) break
                        }
                        xml.startsWith("HTTP/1.") && " 200 " in xml && "<root" in xml &&
                            "<appversion>" in xml && "</root>" in xml
                    }
                }.getOrDefault(false)
            }
        }.getOrDefault(false)
    }

    internal suspend fun read(config: Map<Role, Access>, direct: (() -> Host)? = null,
                              probeStream: Boolean = false,
                              onHost: (Host) -> Unit = {}): Snapshot = coroutineScope {
        val outlets = direct?.let { async(Dispatchers.IO) { runCatching(it) } }
        val pending = config.filter { (role, value) -> value.url.isNotEmpty() && (role != Role.PLUGS || direct == null) }.mapValues { (role, access) ->
            async {
                val result = withContext(Dispatchers.IO) { runCatching {
                    val host = parseHost(role, request(access))
                    if (role == Role.WINDOWS && probeStream) host.copy(streamPort = reachesStream(access))
                    else host
                } }
                if (role != Role.PLUGS) result.onSuccess(onHost)
                result
            }
        }
        val results = pending.mapValues { it.value.await() }
        val cloud = outlets?.await()
        val hosts = results.values.mapNotNull { it.getOrNull() }.map {
            if (direct != null) it.copy(plugs = emptyMap()) else it
        } + listOfNotNull(cloud?.getOrNull())
        val errors = results.mapNotNull { (role, result) ->
            val error = result.exceptionOrNull() ?: return@mapNotNull null
            val reason = when (error.message) {
                "HTTP 401" -> "key rejected"
                "HTTP 502" -> NO_SERVICE
                else -> if (error is IOException) "unreachable" else "invalid response"
            }
            if (reason == "unreachable" && role != Role.PLUGS) null else role.title + " · " + reason
        }
        val warnings = if (cloud?.isFailure == true) listOf("Outlets unavailable") else emptyList()
        Snapshot(hosts, errors + warnings + hosts.filter { it.needsUpdate }.map { it.role.title + " · Update service for controls" })
    }

    internal fun command(host: Host, action: String, room: String): JSONObject {
        require(action in host.actions && !host.direct)
        require(if (host.role == Role.PLUGS) action == "power_on" && room in rooms
                else action in setOf("shutdown", "switch"))
        val body = JSONObject().put("instance", host.instance).put("action", action)
            .put("challenge", requireNotNull(host.challenge))
        if (action == "power_on") body.put("room", room)
        return body
    }

    suspend fun send(access: Access, host: Host, action: String, room: String) = withContext(Dispatchers.IO) {
        check(request(access, command(host, action, room)).getBoolean("accepted"))
    }
}

internal fun Snapshot.sessionShutdown(instance: String?, role: Role = Role.WINDOWS) = pc?.takeIf {
    role != Role.PLUGS && it.role == role && !instance.isNullOrBlank() && it.instance == instance &&
        errors.isEmpty() && !it.direct && it.challenge != null && "shutdown" in it.actions
}

internal const val NO_SERVICE = "integration unavailable"

internal enum class StartRoute { DESKTOP, SWITCH, OUTLET, RESTART, WAIT, BLOCKED }

internal fun Snapshot.startRoute(): StartRoute = when {
    conflict -> StartRoute.BLOCKED
    pc?.role == Role.WINDOWS -> StartRoute.DESKTOP
    pc?.role == Role.FEDORA && "switch" in pc.actions -> StartRoute.SWITCH
    pc != null -> StartRoute.BLOCKED
    canStart && hub?.plugs?.keys == rooms.toSet() -> StartRoute.OUTLET
    restartRoom != null -> StartRoute.RESTART
    errors.isEmpty() -> StartRoute.WAIT
    else -> StartRoute.BLOCKED
}

internal fun Snapshot.confirmedPowerOn(room: String) =
    !conflict && room in rooms && hub?.direct == true && hub.plugs.keys == rooms.toSet() &&
        rooms.all { hub.plugs[it]?.relay == if (it == room) "on" else "off" }
