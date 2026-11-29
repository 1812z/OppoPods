package moe.chenxy.oppopods.utils

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Tracks whether this app's own UI is currently in the foreground, so that transient
 * popups (e.g. the earphone connection popup) stay quiet while the user is already
 * inside the module.
 *
 * This is purely in-process state: when the process is gone the count is simply zero
 * and popups behave normally again.
 */
object AppVisibility : Application.ActivityLifecycleCallbacks {
    private val ignoredActivities = setOf(
        // The popup itself must not count as "the user is inside the app".
        "moe.chenxy.oppopods.ui.popup.ConnectionPopupActivity",
    )

    @Volatile
    private var startedCount = 0

    val isAppVisible: Boolean
        get() = startedCount > 0

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        if (isTracked(activity)) startedCount++
    }

    override fun onActivityStopped(activity: Activity) {
        if (isTracked(activity)) startedCount = (startedCount - 1).coerceAtLeast(0)
    }

    private fun isTracked(activity: Activity): Boolean =
        activity.javaClass.name !in ignoredActivities

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
