package dev.lima.limaboot

import android.content.Intent
import android.content.pm.ApplicationInfo

internal fun Snapshot.canResumeDesktop(instance: String?) =
    !instance.isNullOrBlank() && readyForDesktop() && pc?.instance == instance

// Use the same paired target on entry and re-entry. Never fall back to a library or
// launcher intent, which could run the client's unrelated startup preference.
internal fun desktopIntent(host: String): Intent {
    require(host.isNotBlank())
    return Intent(Intent.ACTION_VIEW).apply {
        setClassName(NIGHTJAR_PACKAGE, "com.limelight.ShortcutTrampoline")
        putExtra("Name", host.trim())
        putExtra("AppName", "Desktop")
    }
}

// A null result means that Desktop can open. A phone mode, such as Sleep, suspends apps it does not allow.
@Suppress("DEPRECATION")
internal fun android.content.Context.desktopProblem(host: String): String? = runCatching {
    check(installedClient()?.trusted() == true)
    val activity = packageManager.getActivityInfo(requireNotNull(desktopIntent(host).component), 0)
    check(activity.enabled && activity.applicationInfo.enabled && activity.exported && activity.permission == null)
    if (suspended(activity.applicationInfo.flags)) "A phone mode paused Nightjar. Allow it in Modes and Routines." else null
}.getOrDefault("Check the official Nightjar installation.")

internal fun suspended(flags: Int) = flags and ApplicationInfo.FLAG_SUSPENDED != 0
