package moe.chenxy.oppopods.config

import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class A2dpPreference(
    val rate: Int = 0,
    val revision: Long = 0,
    val bits: Int = 0,
    val codecId: String? = null,
    val channel: Int = 0,
    val lhdcQuality: Int? = null,
) {
    val followsSystem: Boolean
        get() = rate == 0 && bits == 0 && codecId == null && channel == 0 && lhdcQuality == null

    fun matches(currentRate: Int, currentBits: Int, currentCodecId: String? = null, currentChannel: Int = 0, currentLhdcQuality: Int? = null): Boolean =
        (rate == 0 || rate == currentRate) && (bits == 0 || bits == currentBits) &&
            (codecId == null || codecId == currentCodecId) && (channel == 0 || channel == currentChannel) &&
            (lhdcQuality == null || lhdcQuality == currentLhdcQuality)
}

internal object A2dpPreferences {
    const val PREFS_NAME = "oppopods_a2dp"
    const val KEY = "device_sample_rates"
    // BluetoothCodecConfig capability flags
    const val RATE_48_KHZ = 1 shl 1
    const val RATE_192_KHZ = 1 shl 5
    const val BITS_16 = 1 shl 0
    const val BITS_24 = 1 shl 1
    const val BITS_32 = 1 shl 2
    val rates = listOf(1, RATE_48_KHZ, 4, 8, 16, RATE_192_KHZ)
    val bitDepths = listOf(BITS_16, BITS_24, BITS_32)
    val channelModes = listOf(1, 2)
    private val codecKey = Regex("(?:extended|legacy):-?[0-9]{1,20}")
    private val macAddress = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")

    fun addressKey(address: String): String? =
        address.uppercase(Locale.ROOT).takeIf { macAddress.matches(it) && it != "00:00:00:00:00:00" }

    fun load(prefs: SharedPreferences): Map<String, A2dpPreference> =
        decode(prefs.getString(KEY, null))

    fun decode(raw: String?): Map<String, A2dpPreference> =
        raw?.let { runCatching { Json.decodeFromString<Map<String, A2dpPreference>>(it) }.getOrNull() }
            .orEmpty()
            .filter { (address, preference) ->
                addressKey(address) == address && preference.isValid() && !preference.followsSystem
            }

    private fun A2dpPreference.isValid() =
        (rate == 0 || rate in rates) && (bits == 0 || bits in bitDepths) &&
            (channel == 0 || channel in channelModes) && (codecId == null || codecKey.matches(codecId)) &&
            (lhdcQuality == null || (codecId != null && lhdcQuality in 4..9))

    @Synchronized
    fun update(prefs: SharedPreferences, service: XposedService?, address: String, preference: A2dpPreference) {
        val key = addressKey(address) ?: return
        if (!preference.isValid()) return
        val profiles = load(prefs).toMutableMap()
        if (preference.followsSystem) {
            profiles.remove(key)
        } else {
            profiles[key] = preference.copy(revision = (profiles[key]?.revision ?: 0L) + 1)
        }
        prefs.edit().putString(KEY, Json.encodeToString(profiles)).apply()
        if (service != null) sync(prefs, service)
    }

    @Synchronized
    fun sync(prefs: SharedPreferences, service: XposedService) {
        val raw = prefs.getString(KEY, null) ?: return
        runCatching {
            service.getRemotePreferences(PREFS_NAME).edit().putString(KEY, raw).apply()
        }.onFailure { android.util.Log.w("OppoPods-A2dp", "A2DP preferences sync failed", it) }
    }
}
