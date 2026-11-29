package moe.chenxy.oppopods.config

import android.content.SharedPreferences

internal enum class NotificationPopupBottom {
    None,
    GameMode,
    SpatialAudio;

    fun save(prefs: SharedPreferences) {
        prefs.edit().putString(PREF_KEY, name).apply()
    }

    companion object {
        private const val PREF_KEY = "notification_popup_bottom"

        fun load(prefs: SharedPreferences): NotificationPopupBottom {
            val saved = prefs.getString(PREF_KEY, null)
            return entries.firstOrNull { it.name == saved } ?: GameMode
        }
    }
}
