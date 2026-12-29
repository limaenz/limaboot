package dev.lima.limaboot

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

// Never send PC names, credentials or device identifiers. Let Nightjar own installation.
internal suspend fun availableUpdate(context: Context, prefs: SharedPreferences): String? = withContext(Dispatchers.IO) {
    val current = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo("com.butterpollo.client", 0).versionName
    }.getOrNull() ?: return@withContext null
    val now = System.currentTimeMillis()
    val age = now - prefs.getLong("checkedRelease", 0)
    val network = context.getSystemService(ConnectivityManager::class.java)
    if (age !in 0L until TimeUnit.DAYS.toMillis(1) && network?.isActiveNetworkMetered == false) {
        val version = runCatching {
            val request = Request.Builder()
                .url("https://api.github.com/repos/RamazanKara/nightjar/releases/latest").build()
            releases.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else androidRelease(JSONObject(response.peekBody(524288).string()))
            }
        }.getOrNull()
        prefs.edit {
            putLong("checkedRelease", now)
            if (version != null) putString("latestNightjar", version)
        }
    }
    prefs.getString("latestNightjar", null)?.takeIf { newerVersion(current, it) }
}
