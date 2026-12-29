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
