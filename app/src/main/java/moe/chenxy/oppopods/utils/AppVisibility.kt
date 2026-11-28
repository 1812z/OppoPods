package moe.chenxy.oppopods.utils

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import moe.chenxy.oppopods.OppoPodsApp
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.config.ConnectionPopupPreferences
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction

/**
 * Tracks whether this app's own UI is currently in the foreground so that transient
 * popups (e.g. the earphone connection popup) stay quiet while the user is already
 * inside the module.
 *
 * The state is published twice: a broadcast for the bluetooth process (instant) and the
 * Xposed remote preferences (survives process restarts).
 */
object AppVisibility : Application.ActivityLifecycleCallbacks {
    private const val TAG = "OppoPods-Popup"
    private const val BLUETOOTH_PACKAGE = "com.android.bluetooth"

    private val ignoredActivities = setOf(
        "moe.chenxy.oppopods.ui.popup.ConnectionPopupActivity",
    )

    @Volatile
    private var application: Application? = null

    @Volatile
    private var startedCount = 0

    @Volatile
    private var publishedVisible: Boolean? = null

    val isAppVisible: Boolean
        get() = startedCount > 0

    fun install(application: Application) {
        this.application = application
        // A fresh process means none of our activities were left in the foreground.
        startedCount = 0
        application.registerActivityLifecycleCallbacks(this)
        publish(visible = false, force = true)
    }

    /** Re-announces the current state, e.g. after the Xposed service reconnects. */
    fun republish() {
        publish(visible = isAppVisible, force = true)
    }

    override fun onActivityStarted(activity: Activity) {
        if (!isTracked(activity)) return
        startedCount++
        publish(isAppVisible)
    }

    override fun onActivityStopped(activity: Activity) {
        if (!isTracked(activity)) return
        startedCount = (startedCount - 1).coerceAtLeast(0)
        publish(isAppVisible)
    }

    private fun isTracked(activity: Activity): Boolean =
        activity.javaClass.name !in ignoredActivities

    private fun publish(visible: Boolean, force: Boolean = false) {
        val app = application ?: return
        if (!force && publishedVisible == visible) return
        publishedVisible = visible
        runCatching {
            val prefs = app.getSharedPreferences(ConfigManager.PREFS_NAME, Context.MODE_PRIVATE)
            ConnectionPopupPreferences.setAppUiVisible(
                prefs,
                OppoPodsApp.xposedService,
                visible,
                force = force,
            )
            app.sendBroadcast(
                Intent(OppoPodsAction.ACTION_APP_UI_VISIBILITY).apply {
                    setPackage(BLUETOOTH_PACKAGE)
                    putExtra(OppoPodsAction.EXTRA_APP_UI_VISIBLE, visible)
                    addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                },
            )
        }.onFailure { Log.w(TAG, "Could not publish app visibility", it) }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
