package moe.chenxy.oppopods.bluetooth

import java.util.Locale

/** Bluetooth identities learned from the platform, including audio-only endpoints without a known peer. */
internal data class EarphoneAddresses(
    private val classicByLe: Map<String, String> = emptyMap(),
    private val audioOnly: Set<String> = emptySet(),
) {
    fun canonical(address: String): String {
        val key = address.uppercase(Locale.ROOT)
        return classicByLe[key] ?: key
    }

    fun same(first: String?, second: String?): Boolean =
        !first.isNullOrBlank() && !second.isNullOrBlank() && canonical(first) == canonical(second)

    fun isAudioOnly(address: String): Boolean {
        val key = address.uppercase(Locale.ROOT)
        return key in audioOnly || key in classicByLe
    }

    fun controlAddress(address: String): String? =
        canonical(address).takeUnless(::isAudioOnly)

    fun confirmControlAddress(address: String): EarphoneAddresses {
        val key = address.uppercase(Locale.ROOT)
        return EarphoneAddresses(classicByLe - key, audioOnly - key)
    }

    fun <T> controlDevices(devices: List<T>, addressOf: (T) -> String): List<T> =
        devices.filterNot { isAudioOnly(addressOf(it)) }.distinctBy { canonical(addressOf(it)) }

    fun update(confirmed: EarphoneAddresses): EarphoneAddresses {
        val confirmedClassic = confirmed.classicByLe.values.toSet()
        val confirmedLe = confirmed.classicByLe.keys
        val retained = classicByLe.filter { (le, classic) ->
            le !in confirmedClassic && classic !in confirmedLe && classic !in confirmed.audioOnly
        }
        val mappings = retained + confirmed.classicByLe
        return EarphoneAddresses(mappings, (audioOnly + confirmed.audioOnly) - mappings.values.toSet())
    }

    fun encode(): Set<String> = classicByLe.mapTo(audioOnly.toMutableSet()) { (le, classic) -> "$le=$classic" }

    companion object {
        private val macAddress = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

        fun decode(entries: Iterable<String>): EarphoneAddresses {
            val candidates = entries.mapNotNull { entry ->
                val (le, classic) = entry.uppercase(Locale.ROOT).split('=', limit = 2)
                    .takeIf { it.size == 2 } ?: return@mapNotNull null
                if (le == classic || !macAddress.matches(le) || !macAddress.matches(classic)) null
                else le to classic
            }.groupBy({ it.first }, { it.second })
            val unambiguous = candidates.mapNotNull { (le, classics) ->
                classics.distinct().singleOrNull()?.takeIf { it !in candidates }?.let { le to it }
            }.toMap()
            val audioOnly = entries.map { it.uppercase(Locale.ROOT) }.filter(macAddress::matches).toSet()
            return EarphoneAddresses(unambiguous, audioOnly - unambiguous.values.toSet())
        }
    }
}
