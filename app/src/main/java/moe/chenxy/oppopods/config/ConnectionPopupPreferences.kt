package moe.chenxy.oppopods.config

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.service.XposedService

internal object ConnectionPopupPreferences {
    private const val KEY = "show_connection_popup"

    /** Set by the module app while one of its own activities is in the foreground. */
    const val KEY_APP_UI_VISIBLE = "app_ui_visible"

    fun isEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY, true)

    /**
     * Whether the module app itself is currently visible. The popup is triggered from the
     * bluetooth process, so this is read from the remote preferences there.
     */
    fun isAppUiVisible(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_APP_UI_VISIBLE, false)

    @Synchronized
    fun setEnabled(prefs: SharedPreferences, service: XposedService?, enabled: Boolean) {
        prefs.edit().putBoolean(KEY, enabled).apply()
        if (service != null) sync(prefs, service)
    }

    @Synchronized
    fun setAppUiVisible(
        prefs: SharedPreferences,
        service: XposedService?,
        visible: Boolean,
        force: Boolean = false,
    ) {
        if (!force && isAppUiVisible(prefs) == visible) return
        prefs.edit().putBoolean(KEY_APP_UI_VISIBLE, visible).apply()
        if (service != null) syncFlag(service, KEY_APP_UI_VISIBLE, visible)
    }

    @Synchronized
    fun sync(prefs: SharedPreferences, service: XposedService) {
        syncFlag(service, KEY, isEnabled(prefs))
    }

    private fun syncFlag(service: XposedService, key: String, value: Boolean) {
        runCatching {
            service.getRemotePreferences(ConfigManager.PREFS_NAME)
                ?.edit()?.putBoolean(key, value)?.apply()
        }.onFailure { Log.w("OppoPods-Popup", "Could not sync $key to bluetooth process", it) }
    }
}
