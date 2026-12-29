package dev.lima.limaboot

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class UpdateLifecycleTest {
    private val release = Artifact("8.1.8", 3, "digest")

    @Test fun staleOrPartialFilesAreRemovedWithoutTouchingOtherFiles() {
        val dir = Files.createTempDirectory("update-cache").toFile()
        try {
            val cache = UpdateFiles(dir)
            val other = dir.resolve("other.apk").apply { writeText("unrelated") }
            cache.partial.writeText("incomplete")
            cache.apk.writeText("apk")
            assertTrue(cache.clean("8.1.7", release, release.digest))
            assertFalse(cache.partial.exists())
            assertTrue(cache.apk.exists())
            for ((current, asset, digest) in listOf(
                Triple("8.1.8", release, release.digest),
                Triple("8.1.9", release, release.digest),
                Triple("8.1.7", release, "wrong"),
                Triple("8.1.7", release.copy(size = 4), release.digest),
                Triple(null, release, release.digest),
                Triple("8.1.7", null, null)
            )) {
                cache.apk.writeText("apk")
                assertFalse(cache.clean(current, asset, digest))
                assertFalse(cache.apk.exists())
                assertEquals("unrelated", other.readText())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun skipExpiresAfterOneDayAndHandlesClockRollback() {
        val day = TimeUnit.DAYS.toMillis(1)
        assertFalse(withinDay(100, 0))
        assertFalse(withinDay(100, 101))
        assertTrue(withinDay(100, 100))
        assertTrue(withinDay(100 + day - 1, 100))
        assertFalse(withinDay(100 + day, 100))
    }

    @Test(timeout = 8000) fun cancellationStopsAnInFlightRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(Unit)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(10)
            throw IOException("Test request ended")
        }.build()
        val call = client.newCall(Request.Builder().url("https://example.invalid/").build())
        val work = launch(Dispatchers.IO) {
            try {
                call.readCancellable { fail("No response expected") }
            } catch (_: IOException) {
                ensureActive()
            }
        }
        started.await()
        withTimeout(2000) { work.cancelAndJoin() }
        assertTrue(call.isCanceled())
    }
}
