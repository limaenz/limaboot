package dev.lima.limaboot

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import androidx.test.platform.app.InstrumentationRegistry

/** The suite takes about as long as a short screen timeout. A sleeping phone has no visible Compose root. */
internal object KeepAwake : Application.ActivityLifecycleCallbacks {
    private val registered by lazy {
        val target = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        target.registerActivityLifecycleCallbacks(this)
    }

    fun register() = registered

    override fun onActivityCreated(activity: Activity, state: Bundle?) =
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
