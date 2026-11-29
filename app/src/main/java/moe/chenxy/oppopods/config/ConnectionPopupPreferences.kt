package moe.chenxy.oppopods.config

import android.content.SharedPreferences
import android.content.res.Configuration
import android.util.Log
import io.github.libxposed.service.XposedService

internal object ConnectionPopupPreferences {
    private const val KEY = "show_connection_popup"
    private const val KEY_SKIP_LANDSCAPE = "connection_popup_skip_landscape"

    fun isEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY, true)

    fun skipsLandscape(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_SKIP_LANDSCAPE, true)

    fun shouldShow(prefs: SharedPreferences, configuration: Configuration): Boolean =
        isEnabled(prefs) && (!skipsLandscape(prefs) || configuration.orientation != Configuration.ORIENTATION_LANDSCAPE)

    @Synchronized
    fun setSkipsLandscape(prefs: SharedPreferences, service: XposedService?, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SKIP_LANDSCAPE, enabled).apply()
        if (service != null) sync(prefs, service)
    }

    @Synchronized
    fun setEnabled(prefs: SharedPreferences, service: XposedService?, enabled: Boolean) {
        prefs.edit().putBoolean(KEY, enabled).apply()
        if (service != null) sync(prefs, service)
    }

    @Synchronized
    fun sync(prefs: SharedPreferences, service: XposedService) {
        runCatching {
            service.getRemotePreferences(ConfigManager.PREFS_NAME)
                ?.edit()
                ?.putBoolean(KEY, isEnabled(prefs))
                ?.putBoolean(KEY_SKIP_LANDSCAPE, skipsLandscape(prefs))
                ?.apply()
        }.onFailure { Log.w("OppoPods-Popup", "Could not sync connection popup preference", it) }
    }
}
