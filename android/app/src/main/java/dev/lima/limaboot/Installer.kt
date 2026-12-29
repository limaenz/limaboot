package dev.lima.limaboot

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.*
import androidx.core.content.edit
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Suppress("DEPRECATION")
internal fun PackageInfo.trusted() = packageName == NIGHTJAR_PACKAGE && signatures?.singleOrNull()?.let {
    MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).digestHex() == SIGNER
} == true

@Suppress("DEPRECATION")
internal fun Context.managesClient(): Boolean = runCatching {
    packageManager.getInstallerPackageName(NIGHTJAR_PACKAGE) == packageName && packageManager.canRequestPackageInstalls()
}.getOrDefault(false)

internal object Installer {
    var status by mutableStateOf("")
        private set
    var approval by mutableStateOf<Intent?>(null)
    var permissionNeeded by mutableStateOf(false)
    var running by mutableStateOf(false)
        private set
    private var work: Job? = null
    private var session = -1
    var committed by mutableStateOf(false)
        private set
    private var paused = true
    private var lastAttempt = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun pause() {
        paused = true
        if (!committed) work?.cancel()
    }

    fun resume(context: Context, setup: Boolean = false) {
        paused = false
        if (running || Gaming(context).pending) return
        val now = System.currentTimeMillis()
        if (!setup && now - lastAttempt in 0 until TimeUnit.MINUTES.toMillis(15)) return
        lastAttempt = now
        val app = context.applicationContext
        running = true
        status = ""
        permissionNeeded = false
        work = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val pair = if (setup) null else app.prepareUpdate { label ->
                    scope.launch { if (running && !paused) status = label }
                } ?: return@launch
                if (!app.packageManager.canRequestPackageInstalls()) {
                    permissionNeeded = true
                    return@launch
                }
                status = "Updating dependencies…"
                val id = withContext(Dispatchers.IO) {
                    try {
                        stage(app, pair)
                    } catch (e: Exception) {
                        if (e !is CancellationException) pair?.second?.delete()
                        throw e
                    }
                }
                if (paused || Gaming(app).pending) return@launch
                val intent = Intent(app, InstallResult::class.java).setAction("install.$id")
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val result = PendingIntent.getBroadcast(app, id, intent, flags)
                app.packageManager.packageInstaller.openSession(id).use { it.commit(result.intentSender) }
                committed = true
                delay(180_000)
                if (session == id) finish(app, false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (coroutineContext.isActive) status = "Update deferred"
            } finally {
                if (!committed && work === coroutineContext.job) {
                    if (session >= 0) abandon(app)
                    running = false
                    if (status != "Update deferred") status = ""
                }
            }
        }
        work?.start()
    }

    // Setup copies the exact installed, signed, single APK. A normal update must strictly advance both versions.
    @Suppress("DEPRECATION")
    private suspend fun stage(context: Context, pair: Pair<Artifact, File>?): Int {
        val pm = context.packageManager
        val current = requireNotNull(context.installedClient())
        check(current.trusted())
        val file = if (pair == null) {
            check(current.splitNames.isNullOrEmpty() && pm.getInstallerPackageName(NIGHTJAR_PACKAGE) == null)
            File(requireNotNull(current.applicationInfo).sourceDir)
        } else {
            val (asset, apk) = pair
            val info = requireNotNull(pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES))
            check(info.trusted() && info.versionName == asset.version &&
                newerVersion(current.versionName.orEmpty(), asset.version) && info.versionCode > current.versionCode)
            apk
        }
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(NIGHTJAR_PACKAGE)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31 && pair != null)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        session = id
        val job = currentCoroutineContext().job
        installer.openSession(id).use { target ->
            target.openWrite("base.apk", 0, file.length()).use { output ->
                val sha = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        sha.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                }
                if (pair != null) check(sha.digest().digestHex() == pair.first.digest)
                target.fsync(output)
            }
        }
        return id
    }

    private fun abandon(context: Context) {
        runCatching { context.packageManager.packageInstaller.abandonSession(session) }
        session = -1
    }

    private fun finish(context: Context, success: Boolean) {
        if (!success) {
            abandon(context)
            context.updatePrefs().edit { putLong("defer", System.currentTimeMillis()) }
        } else {
            context.updatePrefs().edit { remove("defer") }
        }
        File(context.cacheDir, "nightjar.apk").delete()
        session = -1
        work?.cancel()
        approval = null
        committed = false
        running = false
        status = if (success) "" else "Update deferred"
    }

    @Suppress("DEPRECATION")
    fun result(context: Context, intent: Intent) {
        if (session < 0 || intent.action != "install.$session") return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                approval = intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (approval == null) finish(context, false)
            }
            PackageInstaller.STATUS_SUCCESS -> finish(context, true)
            else -> finish(context, false)
        }
    }

    fun failedApproval(context: Context) = finish(context, false)

    fun skip(context: Context) {
        if (committed) return
        context.updatePrefs().edit { putLong("defer", System.currentTimeMillis()) }
        work?.cancel()
    }
}

class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Installer.result(context, intent)
}
