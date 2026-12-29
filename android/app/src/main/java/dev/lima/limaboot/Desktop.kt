package dev.lima.limaboot

import android.content.Intent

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

@Suppress("DEPRECATION")
internal fun android.content.Context.desktopAvailable(host: String): Boolean = runCatching {
    if (installedClient()?.trusted() != true) return false
    val activity = packageManager.getActivityInfo(requireNotNull(desktopIntent(host).component), 0)
    activity.enabled && activity.applicationInfo.enabled && activity.exported && activity.permission == null
}.getOrDefault(false)
