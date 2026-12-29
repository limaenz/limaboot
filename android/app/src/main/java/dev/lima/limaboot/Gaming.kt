package dev.lima.limaboot

import android.app.*
import android.content.*
import android.os.Build
import android.os.SystemClock
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import androidx.annotation.RequiresApi

internal const val SESSION_LIMIT = 6 * 60 * 60 * 1000L
internal fun sessionLive(start: Long, now: Long) = start >= 0 && now >= start && now - start < SESSION_LIMIT

// Keep the deadline outside the activity. Never change the user's global DND policy.
internal class Gaming(private val context: Context) {
    private val prefs = context.getSharedPreferences("gaming", Context.MODE_PRIVATE)
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private val alarms = requireNotNull(context.getSystemService(AlarmManager::class.java))
    private val expiry get() = PendingIntent.getBroadcast(context, 0,
        Intent(context, GamingExpiry::class.java), PendingIntent.FLAG_IMMUTABLE)
    private val condition = Condition.newId(context).appendPath("gaming").build()
    val supported get() = Build.VERSION.SDK_INT >= 35
    val allowed get() = manager.isNotificationPolicyAccessGranted
    val pending get() = prefs.contains("start")

    @RequiresApi(35)
    private fun rules() = manager.automaticZenRules.filterValues { it.conditionId == condition }

    fun remaining() = (prefs.getLong("start", -1) + SESSION_LIMIT - SystemClock.elapsedRealtime()).coerceIn(1L, SESSION_LIMIT)

    fun reconcile(): Boolean {
        if (!pending) return false
        if (Build.VERSION.SDK_INT >= 35 && allowed && sessionLive(prefs.getLong("start", -1), SystemClock.elapsedRealtime())) {
            val active = runCatching { rules().any { (id, rule) ->
                rule.isEnabled && manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE
            } }.getOrDefault(false)
            if (active) return true
        }
        stop()
        return false
    }

    val instance get() = prefs.getString("instance", null)

    fun start(instance: String?): Boolean {
        if (Build.VERSION.SDK_INT < 35 || !allowed || pending) return false
        val now = SystemClock.elapsedRealtime()
        if (!prefs.edit().putLong("start", now).putString("instance", instance).commit()) return false
        return runCatching {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + SESSION_LIMIT, expiry)
            val policy = ZenPolicy.Builder().disallowAllSounds().allowPriorityChannels(false)
                .allowMedia(true).allowAlarms(true).hideAllVisualEffects().build()
            val rule = AutomaticZenRule.Builder("limaboot gaming", condition)
                .setConfigurationActivity(ComponentName(context.packageName, context.packageName + ".MainActivity"))
                .setType(AutomaticZenRule.TYPE_IMMERSIVE)
                .setTriggerDescription("Gaming in limaboot")
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(policy).setEnabled(true).build()
            val id = requireNotNull(manager.addAutomaticZenRule(rule))
            manager.setAutomaticZenRuleState(id, Condition(condition, "Gaming", Condition.STATE_TRUE))
            check(manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE)
            true
        }.getOrElse { stop(); false }
    }

    fun stop(): Boolean {
        if (!pending) return true
        return runCatching {
            if (Build.VERSION.SDK_INT >= 35) {
                check(allowed)
                rules().keys.forEach { id -> check(manager.removeAutomaticZenRule(id)) }
            }
            alarms.cancel(expiry)
            prefs.edit().remove("start").remove("instance").commit()
        }.getOrDefault(false)
    }
}

class GamingExpiry : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val session = Gaming(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) session.stop() else session.reconcile()
    }
}
