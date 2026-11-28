package moe.chenxy.oppopods.config

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.service.XposedService

internal object ConnectionPopupPreferences {
    private const val KEY = "show_connection_popup"

    fun isEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY, true)

    @Synchronized
    fun setEnabled(prefs: SharedPreferences, service: XposedService?, enabled: Boolean) {
        prefs.edit().putBoolean(KEY, enabled).apply()
        if (service != null) sync(prefs, service)
    }

    @Synchronized
    fun sync(prefs: SharedPreferences, service: XposedService) {
        runCatching {
            service.getRemotePreferences(ConfigManager.PREFS_NAME)
                ?.edit()?.putBoolean(KEY, isEnabled(prefs))?.apply()
        }.onFailure { Log.w("OppoPods-Popup", "Could not sync connection popup preference", it) }
    }
}
