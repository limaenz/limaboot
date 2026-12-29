package dev.lima.limaboot

import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import kotlin.concurrent.thread
import java.net.Proxy
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Test

class RelayBodyTest {
    @Test fun immediateRetryAfterCannotReplayRelayPost() {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val posts = AtomicInteger()
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val connection = try { server.accept() } catch (e: SocketException) {
                    if (server.isClosed) break else throw e
                }
                connection.use {
                    it.soTimeout = 3000
                    val input = it.getInputStream().bufferedReader(Charsets.US_ASCII)
                    check(input.readLine().startsWith("POST "))
                    val headers = generateSequence { input.readLine() }.takeWhile { line -> line.isNotEmpty() }
                    val length = headers.toList().single { line -> line.startsWith("Content-Length:", true) }
                    repeat(length.substringAfter(':').trim().toInt()) { check(input.read() >= 0) }
                    posts.incrementAndGet()
                    val response = "HTTP/1.1 503 Unavailable\r\nRetry-After: 0\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    it.getOutputStream().write(response.toByteArray())
                }
            }
        }
        try {
            val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
                .retryOnConnectionFailure(false).followRedirects(false).build()
            fun count(body: RequestBody): Int {
                val request = Request.Builder().url("http://127.0.0.1:${server.localPort}/").post(body).build()
                client.newCall(request).execute().use { assertEquals(503, it.code) }
                return posts.getAndSet(0)
            }
            // Confirm this fixture actually triggers OkHttp's retry path.
            assertEquals(2, count("control".toRequestBody()))
            assertEquals(1, count(relayBody("fixture")))
        } finally {
            server.close()
            worker.join(4000)
        }
    }
}
