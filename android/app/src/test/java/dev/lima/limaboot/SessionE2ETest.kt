package dev.lima.limaboot

import java.io.File
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Exercise the actual Python HTTP handlers with the Android parser and command format. */
class SessionE2ETest {
    private class Service(val role: Role) : AutoCloseable {
        private val process = ProcessBuilder("python3", "-B", File("../tools/fixture.py").absolutePath, role.id)
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        private val input = process.inputStream.bufferedReader()
        private val address = input.readLine().split(" ")

        fun request(body: JSONObject? = null, expected: Int = 200): JSONObject {
            val path = if (body == null) "status" else "action"
            val connection = URL("http://127.0.0.1:${address.first()}/$path")
                .openConnection(Proxy.NO_PROXY) as HttpURLConnection
            try {
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                connection.setRequestProperty("Authorization", "Bearer ${address.last()}")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                assertEquals(expected, connection.responseCode)
                val stream = if (expected >= 400) connection.errorStream else connection.inputStream
                return JSONObject(stream.bufferedReader().use { it.readText() })
            } finally {
                connection.disconnect()
            }
        }

        fun read() = parseHost(role, request())

        fun execute(target: Host, action: String, room: String = "") {
            val command = Station.command(target, action, room)
            assertTrue(request(command, 202).getBoolean("accepted"))
            assertEquals(listOf(action, room).joinToString(" ").trim(), input.readLine())
            request(command, 409)
            assertTrue(read().actions.isEmpty())
        }

        override fun close() {
            process.destroy()
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
            input.close()
        }
    }

    @Test(timeout = 15000) fun coldStartToDesktopAndShutdownLeavesPowerConnected() {
        for (room in rooms) Service(Role.PLUGS).use { plugs ->
            val original = plugs.read()
            val fresh = Snapshot(listOf(plugs.read()))
            assertEquals(StartRoute.OUTLET, fresh.startRoute(room))
            plugs.execute(requireNotNull(fresh.verifiedTarget(original, "power_on", room)), "power_on", room)
            assertEquals(StartRoute.WAIT, Snapshot(listOf(plugs.read())).startRoute(room))
            Service(Role.WINDOWS).use { pc ->
                val ready = Snapshot(listOf(pc.read()))
                assertTrue(ready.readyForDesktop())
                val coordinator = ConsoleSession()
                val entry = requireNotNull(coordinator.begin(7))
                assertTrue(coordinator.consume(entry, 7))
                coordinator.sync(true, true)
                coordinator.pause()
                val resume = requireNotNull(coordinator.begin(7, resume = true))
                assertTrue(Snapshot(listOf(pc.read())).canResumeDesktop(ready.pc!!.instance))
                assertTrue(coordinator.consume(resume, 7))
                coordinator.sync(true, true)
                coordinator.stopPrompt(true)
                val request = ShutdownRequest(Role.WINDOWS, ready.pc!!.instance, 0)
                val verified = request.claim(Snapshot(listOf(pc.read())), 500)
                pc.execute(requireNotNull(verified), "shutdown")
                assertNull(request.claim(ready, 501))
                coordinator.sync(false, false)
                assertEquals(Phase.IDLE, coordinator.phase)
            }
            assertEquals("on", plugs.read().plugs.getValue(room).relay)
        }
    }

    @Test(timeout = 15000) fun switchingAndAgentRestartInvalidateOldAuthority() {
        Service(Role.FEDORA).use { pc ->
            val first = pc.read()
            val fresh = Snapshot(listOf(pc.read()))
            assertEquals(StartRoute.SWITCH, fresh.startRoute(null))
            pc.execute(requireNotNull(fresh.verifiedTarget(first, "switch", "")), "switch")
        }
        val previous = Service(Role.WINDOWS).use { it.read() }
        Service(Role.WINDOWS).use { next ->
            assertNull(Snapshot(listOf(next.read())).sessionShutdown(previous.instance))
            next.request(Station.command(previous, "shutdown", ""), 409)
            assertTrue(next.read().actions.contains("shutdown"))
        }
    }
}
