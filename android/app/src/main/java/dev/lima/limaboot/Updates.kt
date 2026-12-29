package dev.lima.limaboot

import android.content.Context
import android.app.job.*
import android.content.ComponentName
import android.content.pm.PackageManager
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.net.ConnectivityManager
import androidx.core.content.edit
import okhttp3.Call
import okhttp3.Response
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val stable = Regex("""[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}""")
private val releases by lazy {
    OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).followRedirects(false).build()
}

internal fun newerVersion(current: String, candidate: String): Boolean {
    if (!stable.matches(current) || !stable.matches(candidate)) return false
    val differences = candidate.split('.').zip(current.split('.')) { a, b -> a.toInt() - b.toInt() }
    return (differences.firstOrNull { it != 0 } ?: 0) > 0
}

internal fun androidRelease(json: JSONObject): String? {
    if (json.optBoolean("draft", true) || json.optBoolean("prerelease", true)) return null
    val version = json.optString("tag_name").removePrefix("v")
    if (!stable.matches(version)) return null
    val assets = json.optJSONArray("assets") ?: return null
    return version.takeIf {
        (0 until assets.length()).any { index ->
            assets.optJSONObject(index)?.optString("name") == "nightjar-$version.apk"
        }
    }
}

internal const val NIGHTJAR_PACKAGE = "com.butterpollo.client"
internal const val SIGNER = "312ed322c7c29d1aec4fae4a3979ebcb557af44d821d7f4746c0968548eb630b"
private const val MAX_APK = 256L * 1024 * 1024
private const val JOB = 7811
private val lock = Mutex()
private val downloads by lazy {
    releases.newBuilder().callTimeout(4, TimeUnit.MINUTES).followRedirects(true)
        .followSslRedirects(false).build()
}

internal data class Artifact(val version: String, val size: Long, val digest: String) {
    val url get() = "https://github.com/RamazanKara/nightjar/releases/download/v$version/nightjar-$version.apk"
}

internal fun artifact(json: JSONObject): Artifact? {
    val version = androidRelease(json) ?: return null
    if (json.getString("tag_name") != "v$version") return null
    val assets = json.getJSONArray("assets")
    for (i in 0 until assets.length()) {
        val item = assets.optJSONObject(i) ?: continue
        if (item.optString("name") != "nightjar-$version.apk") continue
        val hash = item.optString("digest")
        if (!hash.matches(Regex("sha256:[a-f0-9]{64}"))) return null
        val file = Artifact(version, item.optLong("size"), hash.substringAfter(':'))
        return file.takeIf { it.size in 1..MAX_APK && item.optString("browser_download_url") == it.url }
    }
    return null
}

internal fun ByteArray.digestHex() = joinToString("") { "%02x".format(it) }

internal fun copyVerified(input: InputStream, file: File, asset: Artifact, checkActive: () -> Unit) {
    val sha = MessageDigest.getInstance("SHA-256")
    var count = 0L
    val buffer = ByteArray(65536)
    file.outputStream().use { out ->
        while (true) {
            checkActive()
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            check(count <= asset.size)
            sha.update(buffer, 0, n)
            out.write(buffer, 0, n)
        }
    }
    check(count == asset.size && sha.digest().digestHex() == asset.digest)
}

private fun Context.updateInGame() = getSharedPreferences("gaming", Context.MODE_PRIVATE).contains("start")

internal fun Context.unmetered() = getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false

@Suppress("DEPRECATION")
internal fun Context.installedClient() = runCatching {
    packageManager.getPackageInfo(NIGHTJAR_PACKAGE, PackageManager.GET_SIGNATURES)
}.getOrNull()

internal fun Context.updatePrefs() = getSharedPreferences("nightjar_updates", Context.MODE_PRIVATE)

internal fun Context.scheduleChecks() {
    val scheduler = getSystemService(JobScheduler::class.java) ?: return
    if (scheduler.getPendingJob(JOB) != null) return
    scheduler.schedule(JobInfo.Builder(JOB, ComponentName(this, UpdateJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresCharging(true)
        .setRequiresDeviceIdle(true).setPersisted(true).setPeriodic(TimeUnit.DAYS.toMillis(1)).build())
}

// Keep cancellation tied to the socket until the entire body has been consumed.
internal suspend fun <T> Call.readCancellable(block: (Response) -> T): T = coroutineScope {
    val closer = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            this@readCancellable.cancel()
        }
    }
    try {
        ensureActive()
        execute().use(block)
    } finally {
        closer.cancel()
    }
}

internal class UpdateFiles(directory: File) {
    val apk = File(directory, "nightjar.apk")
    val partial = File(directory, "nightjar.part")

    // Only called while holding the download lock. Never touch another app cache entry.
    fun clean(current: String?, asset: Artifact?, digest: String?): Boolean {
        partial.delete()
        val ready = current != null && asset != null && newerVersion(current, asset.version) &&
            asset.digest == digest && apk.isFile && apk.length() == asset.size
        if (!ready) apk.delete()
        return ready
    }
}

internal fun withinDay(now: Long, last: Long) =
    last > 0 && now - last in 0L until TimeUnit.DAYS.toMillis(1)

// The periodic worker only stages bytes. Installation is serialized with the foreground launcher.
internal suspend fun Context.prepareUpdate(status: (String) -> Unit): Pair<Artifact, File>? =
    withContext(Dispatchers.IO) {
        lock.withLock {
            val prefs = updatePrefs()
            val now = System.currentTimeMillis()
            val files = UpdateFiles(cacheDir)
            val cached = runCatching {
                prefs.getString("release", null)?.let { artifact(JSONObject(it)) }
            }.getOrNull()
            val current = installedClient()?.takeIf { it.trusted() }?.versionName
            val digest = prefs.getString("digest", null)
            val ready = files.clean(current, cached, digest)
            if (current == null || updateInGame() || Installer.committed ||
                withinDay(now, prefs.getLong("defer", 0))) return@withLock null
            val asset = if (cached != null && withinDay(now, prefs.getLong("checked", 0))) cached else {
                if (!unmetered()) return@withLock null
                status("Checking dependencies…")
                val request = Request.Builder()
                    .url("https://api.github.com/repos/RamazanKara/nightjar/releases/latest").build()
                val json = releases.newCall(request).readCancellable { response ->
                    check(response.isSuccessful)
                    JSONObject(response.peekBody(524288).string())
                }
                val found = requireNotNull(artifact(json))
                val entry = JSONObject().put("name", "nightjar-${found.version}.apk")
                    .put("digest", "sha256:${found.digest}").put("size", found.size).put("browser_download_url", found.url)
                val record = JSONObject().put("tag_name", "v${found.version}").put("draft", false)
                    .put("prerelease", false).put("assets", org.json.JSONArray().put(entry))
                prefs.edit { putString("release", record.toString()); putLong("checked", now) }
                found
            }
            val file = files.apk
            if (!newerVersion(current, asset.version)) {
                file.delete()
                return@withLock null
            }
            if (ready && cached == asset) return@withLock asset to file
            file.delete()
            if (!packageManager.canRequestPackageInstalls()) {
                withContext(Dispatchers.Main) { Installer.permissionNeeded = true }
                return@withLock null
            }
            if (!unmetered()) return@withLock null
            val job = currentCoroutineContext().job
            val partial = files.partial
            status("Updating dependencies…")
            try {
                downloads.newCall(Request.Builder().url(asset.url).build()).readCancellable { response ->
                    check(response.isSuccessful)
                    requireNotNull(response.body).byteStream().use { input ->
                        var nextCheck = 0L
                        copyVerified(input, partial, asset) {
                            job.ensureActive()
                            val time = android.os.SystemClock.elapsedRealtime()
                            if (time >= nextCheck) {
                                check(unmetered() && !updateInGame())
                                nextCheck = time + 2000L
                            }
                        }
                    }
                }
                check(partial.renameTo(file))
                prefs.edit { putString("digest", asset.digest) }
                asset to file
            } finally {
                partial.delete()
            }
        }
    }

class UpdateJob : JobService() {
    private var task: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        if (updateInGame()) return false
        task = CoroutineScope(Dispatchers.Main).launch {
            val retry = runCatching { prepareUpdate {} }.isFailure
            if (isActive) jobFinished(params, retry)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return true
    }
}
