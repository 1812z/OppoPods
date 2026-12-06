package moe.chenxy.oppopods.pods

/**
 * OPPO earphone RFCOMM protocol packet definitions.
 *
 * Packet format (Little Endian for multi-byte fields):
 * Header(AA) + TotalLen(1B) + Res(0000) + Cmd(2B) + Seq(1B) + PayLen(2B) + Payload
 */

object OppoPackets {

    /** Build a complete OPPO protocol packet. */
    fun buildPacket(cmd: Int, seq: Int = 0xF0, payload: ByteArray = byteArrayOf()): ByteArray {
        val totalLen = 7 + payload.size
        val lengthBytes = if (totalLen < 0x80) 1 else 2
        val packet = ByteArray(1 + lengthBytes + totalLen)
        packet[0] = 0xAA.toByte()
        packet[1] = (if (lengthBytes == 1) totalLen else (totalLen and 0x7F) or 0x80).toByte()
        if (lengthBytes == 2) packet[2] = (totalLen shr 7).toByte()
        val commandOffset = 3 + lengthBytes
        packet[commandOffset] = cmd.toByte()
        packet[commandOffset + 1] = (cmd shr 8).toByte()
        packet[commandOffset + 2] = seq.toByte()
        packet[commandOffset + 3] = payload.size.toByte()
        packet[commandOffset + 4] = (payload.size shr 8).toByte()
        payload.copyInto(packet, commandOffset + 5)
        return packet
    }

    fun buildFindEarbuds(ring: Boolean): ByteArray =
        buildPacket(Cmd.FIND_EARBUDS, payload = byteArrayOf(if (ring) 1 else 0))

    fun buildQueryProductId(): ByteArray = buildPacket(Cmd.QUERY_PRODUCT_ID)

    fun buildHandshake(): ByteArray = buildPacket(Cmd.HANDSHAKE)

    fun buildQueryHeadsetSpatialType(): ByteArray = buildPacket(Cmd.QUERY_HEADSET_SPATIAL_TYPE)

    fun buildQueryArtworkColor(): ByteArray = buildPacket(0x010B)

    fun buildQueryAllEqualizers(): ByteArray =
        buildPacket(Cmd.QUERY_EQ_ALL, payload = byteArrayOf(0x01, 0x05))

    fun buildSaveEqualizer(
        id: Int,
        name: String,
        frequencies: List<Int>,
        gains: List<Int>,
        minValue: Int = -6,
        maxValue: Int = 6,
    ): ByteArray = buildPacket(
        Cmd.SET_EQ_DETAIL,
        payload = buildEqDetailPayload(
            if (id > 0) 2 else 1,
            id,
            name,
            frequencies,
            gains,
            minValue,
            maxValue,
        ),
    )

    fun buildDeleteEqualizer(entry: EqDevicePreset): ByteArray = buildPacket(
        Cmd.SET_EQ_DETAIL,
        payload = buildEqDetailPayload(
            3,
            entry.id,
            entry.name,
            entry.frequencies,
            entry.gains,
            entry.minValue,
            entry.maxValue,
        ),
    )

    private fun buildEqDetailPayload(
        action: Int,
        id: Int,
        name: String,
        frequencies: List<Int>,
        gains: List<Int>,
        minValue: Int,
        maxValue: Int,
    ): ByteArray {
        val safeFrequencies = frequencies.ifEmpty { EqDefaults.FREQUENCIES }.take(32)
        val nameBytes = name.toByteArray(Charsets.UTF_8).take(EqDefaults.MAX_NAME_BYTES).toByteArray()
        val lower = minValue.coerceAtMost(maxValue).coerceIn(-128, 127)
        val upper = maxValue.coerceAtLeast(lower).coerceIn(-128, 127)
        val payload = ByteArray(6 + nameBytes.size + safeFrequencies.size * 3)
        payload[0] = action.coerceIn(1, 3).toByte()
        payload[1] = lower.toByte()
        payload[2] = upper.toByte()
        payload[3] = id.coerceIn(0, 255).toByte()
        payload[4] = nameBytes.size.toByte()
        nameBytes.copyInto(payload, 5)
        payload[5 + nameBytes.size] = safeFrequencies.size.toByte()
        safeFrequencies.forEachIndexed { index, frequency ->
            val offset = 6 + nameBytes.size + index * 3
            val value = frequency.coerceIn(0, 0xFFFF)
            payload[offset] = value.toByte()
            payload[offset + 1] = (value shr 8).toByte()
            payload[offset + 2] = (gains.getOrNull(index) ?: 0).coerceIn(lower, upper).toByte()
        }
        return payload
    }
}

/**
 * ANC mode values for OPPO earphones (used in SET commands).
 * OPPO payload is 01 01 [value], except Adaptive which uses 01 01 00 08.
 */
object AncMode {
    const val OFF = 0x01
    const val NOISE_CANCELLATION = 0x02
    // ANC intensity payloads from OPPO captures: Smart/Light/Medium/Deep.
    const val NOISE_CANCELLATION_SMART = 0x80
    const val NOISE_CANCELLATION_LIGHT = 0x40
    const val NOISE_CANCELLATION_MEDIUM = 0x20
    const val NOISE_CANCELLATION_DEEP = 0x10
    const val TRANSPARENCY = 0x04
    const val ADAPTIVE_HIGH = 0x00
    const val ADAPTIVE_LOW = 0x08
}

/** ANC protocol implementation variant. */
enum class AncImplementation {
    /** Standard: 0x01=Off, 0x02=NC. */
    STANDARD,
    /** Compatible: 0x01=NC, 0x02=Off. Used by some older devices. */
    COMPATIBLE;
}

/** Noise control mode enum for UI. */
enum class NoiseControlMode {
    OFF,
    NOISE_CANCELLATION,
    NOISE_CANCELLATION_SMART,
    NOISE_CANCELLATION_LIGHT,
    NOISE_CANCELLATION_MEDIUM,
    NOISE_CANCELLATION_DEEP,
    ADAPTIVE,
    TRANSPARENCY
}

fun NoiseControlMode.isNoiseCancellation(): Boolean {
    return when (this) {
        NoiseControlMode.NOISE_CANCELLATION,
        NoiseControlMode.NOISE_CANCELLATION_SMART,
        NoiseControlMode.NOISE_CANCELLATION_LIGHT,
        NoiseControlMode.NOISE_CANCELLATION_MEDIUM,
        NoiseControlMode.NOISE_CANCELLATION_DEEP -> true
        else -> false
    }
}

/** Battery component index in response payload. */
object BatteryComponent {
    const val LEFT = 1
    const val RIGHT = 2
    const val CASE = 3
}

/** Wearing-detection component/status values in active reports. */
object WearComponent {
    const val LEFT = 1
    const val RIGHT = 2
    const val CASE = 3
}

enum class WearState(val value: Int) {
    DISCONNECTED(0x00),
    IN_CASE(0x04),
    REMOVED(0x05),
    WEARING(0x07);

    companion object {
        fun fromValue(value: Int): WearState? = entries.firstOrNull { it.value == value }
    }
}

data class WearStatus(
    val left: WearState? = null,
    val right: WearState? = null,
    val case: WearState? = null
)

/** Feature IDs used by the switch-feature command/query. */
object GameModeFeature {
    const val LOW_LATENCY = 0x06
    const val DUAL_DEVICE_CONNECTION = 0x11
    const val FREE4_SPATIAL_SOUND = 0x1B
    const val MAIN = 0x28
    /** Hi-Res / high tone quality switch (官方 App 的 setSwitchFeature(24, …))。 */
    const val HI_RES = 0x18
}

/** Spatial audio mode values. */
object SpatialAudioMode {
    const val OFF = 0x00
    const val FIXED = 0x01
    const val HEAD_TRACKING = 0x02

    fun forControl(requested: Int, supportsSpatialType: Boolean, supportsHeadTracking: Boolean): Int {
        val maxMode = if (supportsSpatialType && supportsHeadTracking) HEAD_TRACKING else FIXED
        return requested.coerceIn(OFF, maxMode)
    }
}

/** Protocol command codes. */
object Cmd {
    const val FIND_EARBUDS = 0x0400
    /** Query product id (getRemotePID). */
    const val QUERY_PRODUCT_ID = 0x0103
    /** Product id response. */
    const val PRODUCT_ID_RESPONSE = 0x8103
    const val QUERY_EQ_ALL = 0x0122
    const val SET_EQ_DETAIL = 0x0418
    /** Set ANC mode */
    const val SET_ANC = 0x0404
    /** Set game mode */
    const val SET_GAME_MODE = 0x0403
    /** Set spatial audio mode */
    const val SET_SPATIAL_AUDIO = 0x0422
    const val HANDSHAKE = 0x0100
    const val HANDSHAKE_RESPONSE = 0x8100
    const val QUERY_HEADSET_SPATIAL_TYPE = 0x012A
    const val HEADSET_SPATIAL_TYPE_RESPONSE = 0x812A
    /** Query battery */
    const val QUERY_BATTERY = 0x0106
    /** Battery response from earphone */
    const val BATTERY_RESPONSE = 0x8106
    /** Query ANC mode */
    const val QUERY_ANC_MODE = 0x010C
    /** ANC mode response */
    const val ANC_MODE_RESPONSE = 0x810C
    /** ANC mode change notification */
    const val ANC_MODE_NOTIFY = 0x0204
    /** Batch parameter query */
    const val QUERY_STATUS = 0x010D
    /** Batch parameter query response */
    const val QUERY_STATUS_RESPONSE = 0x810D
    /** Switch-feature response */
    const val SET_GAME_MODE_RESPONSE = 0x8403
    /** Earbud-initiated feature-switch push (SEND_FEATURE_SW). */
    const val FEATURE_SWITCH_NOTIFY = 0x0503
    /** Same push, some firmwares set the response bit. */
    const val FEATURE_SWITCH_NOTIFY_RESPONSE = 0x8503
    /** Spatial audio mode response */
    const val SET_SPATIAL_AUDIO_RESPONSE = 0x8422
    /** Set spatial sound switch response */
    const val SET_SPATIAL_SOUND_SWITCH_RESPONSE = 0x8403
    /** Spatial audio mode notification */
    const val SPATIAL_AUDIO_NOTIFY = 0x0510

    /** Set master EQ preset ("大师调音"). Payload `[presetId]`. */
    const val SET_EQ = 0x0406
    /** Query current EQ preset (no payload). */
    const val QUERY_EQ_PRESET = 0x010F
    /** Response to [QUERY_EQ_PRESET]. Payload `[status, preset]`. */
    const val EQ_PRESET_RESPONSE = 0x810F
    /** Unsolicited push notification when EQ preset changes. Payload `[preset]`. */
    const val EQ_PRESET_NOTIFY = 0x0504

    /** Query the bud's supported-notification bitmap (subscribe handshake step 1). */
    const val QUERY_NOTIFICATION_SUPPORT = 0x0200
    /** Reply to [QUERY_NOTIFICATION_SUPPORT]: `[status, count, id1, id2, …]`. */
    const val NOTIFICATION_SUPPORT_RESPONSE = 0x8200
    /** Subscribe to N notification IDs: payload `[count, id1, id2, …]` (handshake step 2). */
    const val REGISTER_MULTI_NOTIFICATION = 0x0205

    // ===== 手势 / 原生按键表（从 2.2.90 迁移）=====
    /** Query key/gesture binding table (欢律 TX: AA 07 00 00 08 01 seq 00 00). */
    const val QUERY_KEY_CONFIG = 0x0108
    /** Key/gesture binding table response. */
    const val KEY_CONFIG_RESPONSE = 0x8108
    /** Key binding write (欢律: payload 01 01 01 02 05 = 双击→上一首). */
    const val SET_KEY_CONFIG = 0x0401
    /** ACK for [SET_KEY_CONFIG]. */
    const val SET_KEY_CONFIG_ACK = 0x0184
}

object EqDetailsParser {
    fun parseAll(data: ByteArray): List<EqDevicePreset>? {
        if (data.size < 11 || data[0] != 0xAA.toByte()) return null
        val cmd = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        if (cmd != (Cmd.QUERY_EQ_ALL or 0x8000)) return null
        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val end = 9 + payLen
        if (payLen < 2 || data.size < end || data[9].toInt() != 0) return null
        val count = data[10].toInt() and 0xFF
        var position = 11
        val result = mutableListOf<EqDevicePreset>()
        repeat(count) {
            if (position + 5 > end) return result
            val selected = data[position].toInt() != 0
            val minValue = data[position + 1].toInt()
            val maxValue = data[position + 2].toInt()
            val id = data[position + 3].toInt() and 0xFF
            val nameLength = data[position + 4].toInt() and 0xFF
            position += 5
            if (position + nameLength >= end) return result
            val name = data.copyOfRange(position, position + nameLength).toString(Charsets.UTF_8).trim()
            position += nameLength
            val frequencyCount = data[position].toInt() and 0xFF
            position++
            if (position + frequencyCount * 3 > end) return result
            val frequencies = ArrayList<Int>(frequencyCount)
            val gains = ArrayList<Int>(frequencyCount)
            repeat(frequencyCount) { index ->
                val offset = position + index * 3
                frequencies += (data[offset].toInt() and 0xFF) or
                    ((data[offset + 1].toInt() and 0xFF) shl 8)
                gains += data[offset + 2].toInt()
            }
            position += frequencyCount * 3
            result += EqDevicePreset(id, name, selected, minValue, maxValue, frequencies, gains)
        }
        return result
    }
}

/** Parses the exact six-digit product id returned by command 0x8103. */
object ArtworkColorParser {
    fun parse(packet: ByteArray): Int? {
        if (packet.size < 11 || packet[0] != 0xAA.toByte()) return null
        val command = (packet[4].toInt() and 0xFF) or ((packet[5].toInt() and 0xFF) shl 8)
        if (command != 0x810B || packet[9].toInt() != 0) return null
        val length = (packet[7].toInt() and 0xFF) or ((packet[8].toInt() and 0xFF) shl 8)
        if (length < 2 || packet.size < 9 + length) return null
        return (packet[10].toInt() and 0xFF).takeIf { it in 0..15 }
    }
}

object ProductIdParser {
    fun parse(data: ByteArray): String? {
        if (data.size < 13 || data[0] != 0xAA.toByte()) return null
        val cmd = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        if (cmd != Cmd.PRODUCT_ID_RESPONSE) return null
        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        if (payLen != 4 || data.size < 9 + payLen || data[9].toInt() != 0) return null
        val id = (data[10].toInt() and 0xFF) or
            ((data[11].toInt() and 0xFF) shl 8) or
            ((data[12].toInt() and 0xFF) shl 16)
        return "%06X".format(id)
    }
}

/** Pre-built packets. */
object Enums {
    /** Switch to Noise Cancellation: AA 0A 00 00 04 04 00 03 00 01 01 02 */
    val ANC_NOISE_CANCEL: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.NOISE_CANCELLATION.toByte())
    )

    /** Switch to Smart Noise Cancellation: AA 0A 00 00 04 04 00 03 00 01 01 80 */
    val ANC_NOISE_CANCEL_SMART: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.NOISE_CANCELLATION_SMART.toByte())
    )

    /** Switch to Light Noise Cancellation: AA 0A 00 00 04 04 00 03 00 01 01 40 */
    val ANC_NOISE_CANCEL_LIGHT: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.NOISE_CANCELLATION_LIGHT.toByte())
    )

    /** Switch to Medium Noise Cancellation: AA 0A 00 00 04 04 00 03 00 01 01 20 */
    val ANC_NOISE_CANCEL_MEDIUM: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.NOISE_CANCELLATION_MEDIUM.toByte())
    )

    /** Switch to Deep Noise Cancellation: AA 0A 00 00 04 04 00 03 00 01 01 10 */
    val ANC_NOISE_CANCEL_DEEP: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.NOISE_CANCELLATION_DEEP.toByte())
    )

    /** Switch to Transparency: AA 0A 00 00 04 04 00 03 00 01 01 04 */
    val ANC_TRANSPARENCY: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.TRANSPARENCY.toByte())
    )

    /** Enable transparency vocal enhancement: AA 0B 00 00 04 04 57 04 00 01 01 00 02 */
    val TRANSPARENCY_VOCAL_ENHANCEMENT_ON: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC,
        seq = 0x57,
        payload = byteArrayOf(0x01, 0x01, 0x00, 0x02)
    )

    /** Disable transparency vocal enhancement: AA 0B 00 00 04 04 57 04 00 01 01 00 01 */
    val TRANSPARENCY_VOCAL_ENHANCEMENT_OFF: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC,
        seq = 0x57,
        payload = byteArrayOf(0x01, 0x01, 0x00, 0x01)
    )

    /** Switch to Off: AA 0A 00 00 04 04 00 03 00 01 01 01 */
    val ANC_OFF: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.OFF.toByte())
    )

    /** Switch to Adaptive: AA 0B 00 00 04 04 00 04 00 01 01 00 08 */
    val ANC_ADAPTIVE: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_ANC, payload = byteArrayOf(0x01, 0x01, AncMode.ADAPTIVE_HIGH.toByte(), AncMode.ADAPTIVE_LOW.toByte())
    )

    /** Query battery: AA 07 00 00 06 01 F0 00 00 */
    val QUERY_BATTERY: ByteArray = byteArrayOf(
        0xAA.toByte(), 0x07, 0x00, 0x00, 0x06, 0x01, 0xF0.toByte(), 0x00, 0x00
    )

    /** Query the bud's supported-notification bitmap. Empty payload. */
    val QUERY_NOTIFICATION_SUPPORT: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.QUERY_NOTIFICATION_SUPPORT, payload = byteArrayOf()
    )

    /** Subscribe to the given notification IDs: payload `[count, id1, id2, …]`. */
    fun registerMultiNotification(ids: ByteArray): ByteArray {
        val payload = ByteArray(ids.size + 1)
        payload[0] = ids.size.toByte()
        ids.copyInto(payload, destinationOffset = 1)
        return OppoPackets.buildPacket(cmd = Cmd.REGISTER_MULTI_NOTIFICATION, payload = payload)
    }

    /** Query ANC mode: AA 09 00 00 0C 01 00 02 00 01 01 */
    val QUERY_ANC: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.QUERY_ANC_MODE, payload = byteArrayOf(0x01, 0x01)
    )

    /** Enable game mode main switch: AA 09 00 00 03 04 00 02 00 28 01 */
    val GAME_MODE_ON: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE, payload = byteArrayOf(GameModeFeature.MAIN.toByte(), 0x01)
    )

    /** Disable game mode main switch: AA 09 00 00 03 04 00 02 00 28 00 */
    val GAME_MODE_OFF: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE, payload = byteArrayOf(GameModeFeature.MAIN.toByte(), 0x00)
    )

    /** Enable low-latency game mode: AA 09 00 00 03 04 00 02 00 06 01 */
    val GAME_LOW_LATENCY_ON: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE, payload = byteArrayOf(GameModeFeature.LOW_LATENCY.toByte(), 0x01)
    )

    /** Disable low-latency game mode: AA 09 00 00 03 04 00 02 00 06 00 */
    val GAME_LOW_LATENCY_OFF: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE, payload = byteArrayOf(GameModeFeature.LOW_LATENCY.toByte(), 0x00)
    )

    fun gameModePacket(enabled: Boolean, featureId: Int): ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE,
        payload = byteArrayOf(featureId.toByte(), if (enabled) 0x01 else 0x00),
    )

    /** Set spatial audio: AA 08 00 00 22 04 F0 01 00 [mode]. */
    fun spatialAudioPacket(mode: Int): ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_SPATIAL_AUDIO,
        payload = byteArrayOf(mode.coerceIn(SpatialAudioMode.OFF, SpatialAudioMode.HEAD_TRACKING).toByte())
    )

    /** Set master EQ preset. Payload `[presetId]`. */
    fun eqPresetPacket(presetId: Int): ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_EQ,
        payload = byteArrayOf(presetId.toByte())
    )

    /** Query current EQ preset: AA 07 00 00 0F 01 F0 00 00 */
    val QUERY_EQ: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.QUERY_EQ_PRESET, payload = byteArrayOf()
    )

    /** Set spatial sound switch: AA 09 00 00 03 04 F0 02 00 1B [00/01]. */
    fun spatialSoundSwitchPacket(enabled: Boolean): ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE,
        payload = byteArrayOf(GameModeFeature.FREE4_SPATIAL_SOUND.toByte(), if (enabled) 0x01 else 0x00)
    )

    /** Set dual-device connection: AA 09 00 00 03 04 F0 02 00 11 [00/01]. */
    fun dualDeviceConnectionPacket(enabled: Boolean): ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE,
        payload = byteArrayOf(GameModeFeature.DUAL_DEVICE_CONNECTION.toByte(), if (enabled) 0x01 else 0x00)
    )

    /**
     * Hi-Res writes use 0x18 as SEQ. The 0x8403 ACK only carries `[status]` (no feature id),
     * but echoes the request SEQ, so this is what lets us attribute the ACK to Hi-Res
     * instead of game mode / dual-device writes that share the same command.
     */
    const val HI_RES_SEQ = 0x18

    /** Set Hi-Res: AA 09 00 00 03 04 18 02 00 18 [00/01] → ACK AA 08 00 00 03 84 18 01 00 00. */
    fun hiResPacket(enabled: Boolean): ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.SET_GAME_MODE,
        seq = HI_RES_SEQ,
        payload = byteArrayOf(GameModeFeature.HI_RES.toByte(), if (enabled) 0x01 else 0x00)
    )

    /**
     * Query Hi-Res only: AA 09 00 00 0D 01 00 02 00 01 18.
     * Response 0x810D payload `[status=00, count=01, 18, state]`; parsed by [GameModeParser].
     */
    fun hiResQueryPacket(): ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.QUERY_STATUS,
        seq = 0x00,
        payload = byteArrayOf(0x01, GameModeFeature.HI_RES.toByte())
    )

    /**
     * Batch parameter query (fixed hex blob).
     * Cmd=0x010D, contains multiple param IDs including 0x28 (game mode).
     * Has built-in wake weight, no need for preceding 0x0106.
     */
    val QUERY_STATUS: ByteArray = byteArrayOf(
        0xAA.toByte(), 0x13, 0x00, 0x00, 0x0D, 0x01, 0x00, 0x0C, 0x00,
        0x0B, 0x05, 0x04, 0x0B, 0x11, 0x13, 0x18, 0x06, 0x1B, 0x1C, 0x27, 0x28
    )

    /** 查询原生按键表（0x0108），欢律 TX: AA 07 00 00 08 01 seq 00 00。 */
    val QUERY_KEY_CONFIG: ByteArray = OppoPackets.buildPacket(
        cmd = Cmd.QUERY_KEY_CONFIG, payload = byteArrayOf()
    )

    /** 写入单个原生按键绑定（0x0401，与欢律格式一致）。 */
    fun buildSetKeyConfig(side: Int, key: Int, value: Int): ByteArray =
        OppoPackets.buildPacket(
            cmd = Cmd.SET_KEY_CONFIG,
            payload = byteArrayOf(
                0x01,
                side.toByte(),
                ((key shr 8) and 0xFF).toByte(),
                (key and 0xFF).toByte(),
                value.toByte(),
            ),
        )
}

/**
 * Parser for OPPO earphone battery response packets.
 *
 * Response packet format: AA + TotalLen + 0000 + Cmd(0x8106 = 06 81) + Seq + PayLen + Payload
 * Payload consists of pairs: [Index(1B), RawValue(1B)]
 *   Index: 1=Left, 2=Right, 3=Case
 *   RawValue: battery = value & 0x7F, charging = (value & 0x80) != 0
 */
object BatteryParser {

    data class BatteryInfo(
        val level: Int,
        val isCharging: Boolean
    )

    data class BatteryResult(
        val left: BatteryInfo?,
        val right: BatteryInfo?,
        val case: BatteryInfo?
    )

    /**
     * Parse a raw packet buffer for battery response (query response, Cmd=0x8106).
     * Returns null if the packet is not a valid battery response.
     */
    fun parse(data: ByteArray): BatteryResult? {
        // Minimum packet: AA + TotalLen + 00 00 + Cmd(2) + Seq(1) + PayLen(2) = 9 bytes header
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null

        // Check command = 0x8106 (stored as 06 81 in little endian at offsets 4,5)
        val cmdLow = data[4].toInt() and 0xFF
        val cmdHigh = data[5].toInt() and 0xFF
        val cmd = cmdLow or (cmdHigh shl 8)
        if (cmd != Cmd.BATTERY_RESPONSE) return null

        // PayLen at offsets 7,8 (little endian)
        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9

        if (data.size < payloadStart + payLen) return null

        var left: BatteryInfo? = null
        var right: BatteryInfo? = null
        var case: BatteryInfo? = null

        var i = payloadStart
        while (i + 1 < payloadStart + payLen) {
            val index = data[i].toInt() and 0xFF
            val rawValue = data[i + 1].toInt() and 0xFF
            val level = rawValue and 0x7F
            val charging = (rawValue and 0x80) != 0
            val info = BatteryInfo(level, charging)

            when (index) {
                BatteryComponent.LEFT -> left = info
                BatteryComponent.RIGHT -> right = info
                BatteryComponent.CASE -> case = info
            }
            i += 2
        }

        return BatteryResult(left, right, case)
    }

    /**
     * Parse an active/unsolicited battery report (Cmd=0x0204, payload type=0x01).
     *
     * Active report format:
     * Payload[0] = 0x01 (report type: battery)
     * Payload[1] = count (number of index-value pairs)
     * Payload[2..] = [Index(1B), StatusValue(1B)] * count
     *
     * Returns null if the packet is not a valid active battery report.
     */
    fun parseActiveReport(data: ByteArray): BatteryResult? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null

        val cmdLow = data[4].toInt() and 0xFF
        val cmdHigh = data[5].toInt() and 0xFF
        val cmd = cmdLow or (cmdHigh shl 8)
        if (cmd != Cmd.ANC_MODE_NOTIFY) return null // 0x0204 = active status report

        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9
        if (data.size < payloadStart + payLen) return null
        if (payLen < 2) return null

        // Check report type = 0x01 (battery)
        val reportType = data[payloadStart].toInt() and 0xFF
        if (reportType != 0x01) return null

        val count = data[payloadStart + 1].toInt() and 0xFF
        if (payLen < 2 + count * 2) return null

        var left: BatteryInfo? = null
        var right: BatteryInfo? = null
        var case: BatteryInfo? = null

        for (j in 0 until count) {
            val idx = payloadStart + 2 + j * 2
            if (idx + 1 >= data.size) break
            val index = data[idx].toInt() and 0xFF
            val rawValue = data[idx + 1].toInt() and 0xFF
            val level = rawValue and 0x7F
            val charging = (rawValue and 0x80) != 0
            val info = BatteryInfo(level, charging)

            when (index) {
                BatteryComponent.LEFT -> left = info
                BatteryComponent.RIGHT -> right = info
                BatteryComponent.CASE -> case = info
            }
        }

        return BatteryResult(left, right, case)
    }
}

object SpatialAudioParser {
    fun parseMode(packet: ByteArray): Int? {
        if (packet.size < 10 || packet[0] != 0xAA.toByte()) return null
        val cmd = (packet[4].toInt() and 0xFF) or ((packet[5].toInt() and 0xFF) shl 8)
        val payLen = (packet[7].toInt() and 0xFF) or ((packet[8].toInt() and 0xFF) shl 8)
        if (payLen < 1 || packet.size < 9 + payLen) return null
        val modeIndex = when (cmd) {
            Cmd.SPATIAL_AUDIO_NOTIFY -> 9
            Cmd.HEADSET_SPATIAL_TYPE_RESPONSE -> {
                if (payLen < 2 || packet[9] != 0.toByte()) return null
                10
            }
            else -> return null
        }
        val mode = packet[modeIndex].toInt() and 0xFF
        return mode.takeIf { it in SpatialAudioMode.OFF..SpatialAudioMode.HEAD_TRACKING }
    }

    fun parseSetResponseStatus(packet: ByteArray): Int? {
        if (packet.size < 10 || packet[0] != 0xAA.toByte()) return null
        val cmd = (packet[4].toInt() and 0xFF) or ((packet[5].toInt() and 0xFF) shl 8)
        if (cmd != Cmd.SET_SPATIAL_AUDIO_RESPONSE) return null
        val payLen = (packet[7].toInt() and 0xFF) or ((packet[8].toInt() and 0xFF) shl 8)
        if (payLen < 1 || packet.size < 9 + payLen) return null
        return packet[9].toInt() and 0xFF
    }

    fun parseSpatialSoundSwitchSetResponse(packet: ByteArray): Boolean? {
        if (packet.size < 11 || packet[0] != 0xAA.toByte()) return null
        val cmd = (packet[4].toInt() and 0xFF) or ((packet[5].toInt() and 0xFF) shl 8)
        if (cmd != Cmd.SET_SPATIAL_SOUND_SWITCH_RESPONSE) return null
        val payLen = (packet[7].toInt() and 0xFF) or ((packet[8].toInt() and 0xFF) shl 8)
        if (payLen < 2 || packet.size < 9 + payLen) return null
        val feature = packet[9].toInt() and 0xFF
        if (feature != GameModeFeature.FREE4_SPATIAL_SOUND) return null
        return when (packet[10].toInt() and 0xFF) {
            0x00 -> false
            0x01 -> true
            else -> null
        }
    }
}

object RemoteCapabilityParser {
    // HeyMelody maps handshake bit 47 to both 0x0422 and 0x012A.
    private const val HEADSET_SPATIAL_TYPE_BIT = 47

    fun supportsHeadsetSpatialType(packet: ByteArray): Boolean? {
        if (packet.size < 9 || packet[0] != 0xAA.toByte()) return null
        val cmd = (packet[4].toInt() and 0xFF) or ((packet[5].toInt() and 0xFF) shl 8)
        if (cmd != Cmd.HANDSHAKE_RESPONSE) return null
        val payLen = (packet[7].toInt() and 0xFF) or ((packet[8].toInt() and 0xFF) shl 8)
        val bitmapByte = 1 + HEADSET_SPATIAL_TYPE_BIT / 8
        if (payLen <= bitmapByte || packet.size < 9 + payLen || packet[9] != 0.toByte()) return false
        val mask = 1 shl (HEADSET_SPATIAL_TYPE_BIT % 8)
        return packet[9 + bitmapByte].toInt() and mask != 0
    }
}

/**
 * Parser for the EQ preset, handling both:
 *  - cmd 0x0504 (unsolicited change notification, payload `[preset]`)
 *  - cmd 0x810F (response to [Cmd.QUERY_EQ_PRESET], payload `[status, preset]`)
 *
 * Buds push 0x0504 whenever EQ changes but don't push initial state on connect,
 * so we query 0x010F at connect time and parse the 0x810F response here.
 */
object EqPresetParser {
    fun parse(data: ByteArray): Int? {
        if (data.size < 10 || data[0] != 0xAA.toByte()) return null
        val cmd = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        return when (cmd) {
            Cmd.EQ_PRESET_NOTIFY -> {
                if (payLen < 1) return null
                data[9].toInt() and 0xFF
            }
            Cmd.EQ_PRESET_RESPONSE -> {
                if (payLen < 2 || data.size < 11) return null
                // payload[0] = status (0 on success), payload[1] = preset
                data[10].toInt() and 0xFF
            }
            else -> null
        }
    }
}

/** Parser for active wearing-detection reports (Cmd=0x0204, payload type=0x02). */
object WearStatusParser {
    fun parse(data: ByteArray): WearStatus? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null

        val cmdLow = data[4].toInt() and 0xFF
        val cmdHigh = data[5].toInt() and 0xFF
        val cmd = cmdLow or (cmdHigh shl 8)
        if (cmd != Cmd.ANC_MODE_NOTIFY) return null

        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9
        if (data.size < payloadStart + payLen || payLen < 2) return null

        val reportType = data[payloadStart].toInt() and 0xFF
        if (reportType != 0x02) return null

        val count = data[payloadStart + 1].toInt() and 0xFF
        if (payLen < 2 + count * 2) return null

        var left: WearState? = null
        var right: WearState? = null
        var case: WearState? = null

        for (j in 0 until count) {
            val idx = payloadStart + 2 + j * 2
            if (idx + 1 >= data.size) break
            val component = data[idx].toInt() and 0xFF
            val state = WearState.fromValue(data[idx + 1].toInt() and 0xFF) ?: continue
            when (component) {
                WearComponent.LEFT -> left = state
                WearComponent.RIGHT -> right = state
                WearComponent.CASE -> case = state
            }
        }

        return WearStatus(left, right, case).takeIf {
            it.left != null || it.right != null || it.case != null
        }
    }
}

/**
 * Parser for OPPO earphone ANC mode response/notification packets.
 *
 * Cmd: 0x810C (mode query response) or 0x0204 (mode change notification)
 * Scan payload for consecutive bytes 01 01 [Val1] with optional [Val2].
 * Val mapping: 0x08 0x00=Off, 0x02/0x80/0x40/0x20/0x10 0x00=NC,
 * 0x00 0x01/0x02=Transparency, 0x00 0x08=Adaptive.
 */
object AncModeParser {

    fun parse(data: ByteArray, implementation: AncImplementation = AncImplementation.STANDARD): NoiseControlMode? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null

        val cmdLow = data[4].toInt() and 0xFF
        val cmdHigh = data[5].toInt() and 0xFF
        val cmd = cmdLow or (cmdHigh shl 8)

        if (cmd != Cmd.ANC_MODE_RESPONSE && cmd != Cmd.ANC_MODE_NOTIFY) return null

        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9

        if (data.size < payloadStart + payLen) return null

        // For 0x0204, skip if this is a battery report (type=0x01) or button report (type=0x02)
        if (cmd == Cmd.ANC_MODE_NOTIFY && payLen > 0) {
            val reportType = data[payloadStart].toInt() and 0xFF
            if (reportType == 0x01 || reportType == 0x02) return null
        }

        // Scan for pattern: 01 01 [Val1] with optional [Val2]
        val payloadEnd = minOf(payloadStart + payLen, data.size)
        for (i in payloadStart until payloadEnd - 2) {
            if (data[i] == 0x01.toByte() && data[i + 1] == 0x01.toByte()) {
                val val1 = data[i + 2].toInt() and 0xFF
                val val2 = if (i + 3 < payloadEnd) data[i + 3].toInt() and 0xFF else 0x00

                return when {
                    val1 == 0x08 && val2 == 0x00 -> NoiseControlMode.OFF
                    val1 == 0x02 && val2 == 0x00 -> {
                        if (implementation == AncImplementation.COMPATIBLE) NoiseControlMode.OFF
                        else NoiseControlMode.NOISE_CANCELLATION
                    }
                    val1 == 0x80 && val2 == 0x00 -> NoiseControlMode.NOISE_CANCELLATION_SMART
                    val1 == 0x40 && val2 == 0x00 -> NoiseControlMode.NOISE_CANCELLATION_LIGHT
                    val1 == 0x20 && val2 == 0x00 -> NoiseControlMode.NOISE_CANCELLATION_MEDIUM
                    val1 == 0x10 && val2 == 0x00 -> NoiseControlMode.NOISE_CANCELLATION_DEEP
                    val1 == 0x00 && val2 == 0x01 -> NoiseControlMode.TRANSPARENCY
                    val1 == 0x00 && val2 == 0x02 -> NoiseControlMode.TRANSPARENCY
                    val1 == 0x01 && val2 == 0x00 -> {
                        if (implementation == AncImplementation.COMPATIBLE) NoiseControlMode.NOISE_CANCELLATION
                        else NoiseControlMode.OFF
                    }
                    val1 == 0x04 && val2 == 0x00 -> NoiseControlMode.TRANSPARENCY
                    val1 == 0x00 && val2 == 0x08 -> NoiseControlMode.ADAPTIVE
                    else -> null
                }
            }
        }
        return null
    }
}

/**
 * Parser for Transparency vocal enhancement status.
 *
 * Status can appear in 0x0404 echoes or 0x0204 notifications. The payload may be
 * plain 01 01 00 [01/02] or wrapped like 00 03 01 01 00 [01/02].
 */
object TransparencyVocalEnhancementParser {

    fun parse(data: ByteArray): Boolean? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null

        val cmdLow = data[4].toInt() and 0xFF
        val cmdHigh = data[5].toInt() and 0xFF
        val cmd = cmdLow or (cmdHigh shl 8)
        if (cmd != Cmd.SET_ANC && cmd != Cmd.ANC_MODE_NOTIFY) return null

        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9
        if (data.size < payloadStart + payLen) return null

        val payloadEnd = minOf(payloadStart + payLen, data.size)
        for (i in payloadStart until payloadEnd - 3) {
            if (data[i] == 0x01.toByte() &&
                data[i + 1] == 0x01.toByte() &&
                data[i + 2] == 0x00.toByte()
            ) {
                return when (data[i + 3].toInt() and 0xFF) {
                    0x01 -> false
                    0x02 -> true
                    else -> null
                }
            }
        }
        return null
    }
}

/**
 * Parser for game mode status from batch parameter query response (Cmd=0x810D).
 */
object GameModeParser {

    data class Status(
        val mainEnabled: Boolean?,
        val lowLatencyEnabled: Boolean?,
        val dualDeviceConnectionEnabled: Boolean? = null,
        val hiResEnabled: Boolean? = null,
        val spatialSoundEnabled: Boolean? = null,
    )

    fun parseStatus(data: ByteArray): Status? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null

        val cmdLow = data[4].toInt() and 0xFF
        val cmdHigh = data[5].toInt() and 0xFF
        val cmd = cmdLow or (cmdHigh shl 8)
        if (cmd != Cmd.QUERY_STATUS_RESPONSE) return null

        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9

        if (data.size < payloadStart + payLen) return null

        val structuredStatus = parseStructuredFeaturePairs(data, payloadStart, payLen)
        if (structuredStatus != null) return structuredStatus

        var mainEnabled: Boolean? = null
        var lowLatencyEnabled: Boolean? = null
        var dualDeviceConnectionEnabled: Boolean? = null
        var hiResEnabled: Boolean? = null
        var spatialSoundEnabled: Boolean? = null
        for (i in payloadStart until minOf(payloadStart + payLen - 1, data.size - 1)) {
            val value = data[i + 1].toInt() and 0xFF
            if (value != 0x00 && value != 0x01) continue
            when (data[i].toInt() and 0xFF) {
                GameModeFeature.MAIN -> mainEnabled = value == 0x01
                GameModeFeature.LOW_LATENCY -> lowLatencyEnabled = value == 0x01
                GameModeFeature.DUAL_DEVICE_CONNECTION -> dualDeviceConnectionEnabled = value == 0x01
                GameModeFeature.HI_RES -> hiResEnabled = value == 0x01
                GameModeFeature.FREE4_SPATIAL_SOUND -> spatialSoundEnabled = value == 0x01
            }
        }
        return if (mainEnabled != null || lowLatencyEnabled != null ||
            dualDeviceConnectionEnabled != null || hiResEnabled != null || spatialSoundEnabled != null
        ) {
            Status(mainEnabled, lowLatencyEnabled, dualDeviceConnectionEnabled, hiResEnabled, spatialSoundEnabled)
        } else {
            null
        }
    }

    private fun parseStructuredFeaturePairs(data: ByteArray, payloadStart: Int, payLen: Int): Status? {
        if (payLen < 2) return null

        val statusByte = data[payloadStart].toInt() and 0xFF
        val count = data[payloadStart + 1].toInt() and 0xFF
        if (statusByte != 0x00 || count <= 0 || payLen < 2 + count * 2) return null

        var mainEnabled: Boolean? = null
        var lowLatencyEnabled: Boolean? = null
        var dualDeviceConnectionEnabled: Boolean? = null
        var hiResEnabled: Boolean? = null
        var spatialSoundEnabled: Boolean? = null
        for (j in 0 until count) {
            val index = payloadStart + 2 + j * 2
            val featureId = data[index].toInt() and 0xFF
            val enabled = (data[index + 1].toInt() and 0xFF) == 0x01
            when (featureId) {
                GameModeFeature.MAIN -> mainEnabled = enabled
                GameModeFeature.LOW_LATENCY -> lowLatencyEnabled = enabled
                GameModeFeature.DUAL_DEVICE_CONNECTION -> dualDeviceConnectionEnabled = enabled
                GameModeFeature.HI_RES -> hiResEnabled = enabled
                GameModeFeature.FREE4_SPATIAL_SOUND -> spatialSoundEnabled = enabled
            }
        }
        return if (mainEnabled != null || lowLatencyEnabled != null ||
            dualDeviceConnectionEnabled != null || hiResEnabled != null || spatialSoundEnabled != null
        ) {
            Status(mainEnabled, lowLatencyEnabled, dualDeviceConnectionEnabled, hiResEnabled, spatialSoundEnabled)
        } else {
            null
        }
    }
}

object SwitchFeatureNotifyParser {
    /**
     * Parses the bud-initiated feature-switch push (cmd 0x0503, SEND_FEATURE_SW).
     * Returns `null` when the packet is not such a push; an empty map when it is a push
     * whose payload layout is not recognised (the caller logs the raw payload for it).
     *
     * The exact payload layout is not pinned down by the protocol record, so each plausible
     * envelope is tried against the exact payload length, and only states 0/1 are accepted:
     *  - `[status=00, count, (id, state)*count]`   (same envelope as the 0x810D response)
     *  - `[count, (id, state)*count]`
     *  - `[(id, state)*]`                          (bare, like 0x0504 / 0x0510)
     *  - `[(id, len=01, state)*]`                  (TLV)
     */
    fun parse(packet: ByteArray): Map<Int, Boolean>? {
        val command = CalibrationProtocol.commandOf(packet)
        if (command != Cmd.FEATURE_SWITCH_NOTIFY && command != Cmd.FEATURE_SWITCH_NOTIFY_RESPONSE) return null
        val payload = CalibrationProtocol.payloadOf(packet) ?: return emptyMap()
        if (payload.size < 2) return emptyMap()

        val u8 = { index: Int -> payload[index].toInt() and 0xFF }
        val candidates = sequence<List<Pair<Int, Boolean>>?> {
            if (u8(0) == 0) yield(readPairs(payload, start = 2, count = u8(1), stride = 2))
            yield(readPairs(payload, start = 1, count = u8(0), stride = 2))
            if (payload.size % 2 == 0) yield(readPairs(payload, start = 0, count = payload.size / 2, stride = 2))
            if (payload.size % 3 == 0) yield(readPairs(payload, start = 0, count = payload.size / 3, stride = 3))
        }
        val pairs = candidates.firstOrNull { it != null }
        return pairs?.toMap() ?: emptyMap()
    }

    private fun readPairs(payload: ByteArray, start: Int, count: Int, stride: Int): List<Pair<Int, Boolean>>? {
        if (count <= 0 || payload.size != start + count * stride) return null
        val result = ArrayList<Pair<Int, Boolean>>(count)
        for (index in 0 until count) {
            val offset = start + index * stride
            val featureId = payload[offset].toInt() and 0xFF
            if (stride == 3 && (payload[offset + 1].toInt() and 0xFF) != 1) return null
            val state = payload[offset + stride - 1].toInt() and 0xFF
            if (state != 0 && state != 1) return null
            result += featureId to (state == 1)
        }
        return result
    }
}

object SwitchFeatureSetParser {
    data class Result(
        val status: Int,
        val value: Int?,
        val featureId: Int? = null
    )

    private data class FeatureValue(
        val featureId: Int,
        val value: Int
    )

    fun parse(data: ByteArray): Result? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null

        val cmdLow = data[4].toInt() and 0xFF
        val cmdHigh = data[5].toInt() and 0xFF
        val cmd = cmdLow or (cmdHigh shl 8)
        if (cmd != Cmd.SET_GAME_MODE_RESPONSE) return null

        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9
        if (payLen <= 0 || data.size < payloadStart + payLen) return null

        val status = data[payloadStart].toInt() and 0xFF
        val featureValue = findSwitchFeatureValue(data, payloadStart, payLen)
        val value = featureValue?.value ?: if (payLen > 1) data[payloadStart + 1].toInt() and 0xFF else null
        return Result(status, value, featureValue?.featureId)
    }

    private fun findSwitchFeatureValue(data: ByteArray, payloadStart: Int, payLen: Int): FeatureValue? {
        val payloadEnd = minOf(payloadStart + payLen, data.size)
        for (i in payloadStart until payloadEnd - 1) {
            val featureId = data[i].toInt() and 0xFF
            val value = data[i + 1].toInt() and 0xFF
            if (featureId in setOf(
                    GameModeFeature.MAIN,
                    GameModeFeature.LOW_LATENCY,
                    GameModeFeature.DUAL_DEVICE_CONNECTION,
                    GameModeFeature.HI_RES,
                    GameModeFeature.FREE4_SPATIAL_SOUND,
                ) && (value == 0x00 || value == 0x01)
            ) {
                return FeatureValue(featureId, value)
            }
        }
        return null
    }
}

/**
 * Parser for the bud's "supported notification IDs" response (cmd 0x8200), the
 * reply to [Enums.QUERY_NOTIFICATION_SUPPORT]. Payload: `[status, count, id1, …]`.
 * Returns the raw advertised ID bytes; the caller picks which to subscribe to via
 * [Enums.registerMultiNotification]. The ID→feature mapping is the same across
 * OPPO buds, so subscribing the advertised list (minus the 0xFx debug channels)
 * enables the smart-mode current-strength notify (0x0204 type 03 key 04) read by
 * [SmartAncLevelParser] without hardcoding per-model IDs.
 */
object NotificationSupportParser {
    fun parse(data: ByteArray): ByteArray? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null
        val cmd = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        if (cmd != Cmd.NOTIFICATION_SUPPORT_RESPONSE) return null
        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9
        if (data.size < payloadStart + payLen) return null
        if (payLen < 2) return null
        val count = data[payloadStart + 1].toInt() and 0xFF
        val idsStart = payloadStart + 2
        val idsEnd = minOf(idsStart + count, payloadStart + payLen, data.size)
        if (idsEnd <= idsStart) return null
        return data.copyOfRange(idsStart, idsEnd)
    }
}

/**
 * Parser for the noise-mode notification (cmd 0x0204 type 0x03) the bud pushes
 * once subscribed. We only care about **key 0x04** = the noise-reduction level
 * that smart mode (智能切换) is currently auto-applying, so the UI can show it
 * while the user is on the Smart sub-mode (e.g. "当前: 中度降噪").
 *
 * Payload shape: `03 <key> 01 <bitmap bytes>`. The bitmap uses the same bit
 * positions as the SET command: bit 4 = 深度, 5 = 中度, 6 = 轻度. Key 0x01
 * (the user-selected mode) is ignored here — that already flows through
 * [AncModeParser].
 */
object SmartAncLevelParser {
    /** Returns the current smart-applied NC level, or null if not a key-0x04 notify. */
    fun parse(data: ByteArray): NoiseControlMode? {
        if (data.size < 9) return null
        if (data[0] != 0xAA.toByte()) return null
        val cmd = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        if (cmd != Cmd.ANC_MODE_NOTIFY) return null
        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val payloadStart = 9
        if (data.size < payloadStart + payLen || payLen < 4) return null
        if ((data[payloadStart].toInt() and 0xFF) != 0x03) return null       // report type 03
        if ((data[payloadStart + 1].toInt() and 0xFF) != 0x04) return null   // key 04 = smart-applied
        if ((data[payloadStart + 2].toInt() and 0xFF) != 0x01) return null   // bitmap encoding

        val bitmapStart = payloadStart + 3
        val bitmapEnd = payloadStart + payLen
        for (i in bitmapStart until bitmapEnd) {
            val b = data[i].toInt() and 0xFF
            if (b == 0) continue
            for (n in 0..7) {
                if ((b and (1 shl n)) == 0) continue
                val bit = (i - bitmapStart) * 8 + n
                return when (bit) {
                    4 -> NoiseControlMode.NOISE_CANCELLATION_DEEP
                    5 -> NoiseControlMode.NOISE_CANCELLATION_MEDIUM
                    6 -> NoiseControlMode.NOISE_CANCELLATION_LIGHT
                    else -> null
                }
            }
        }
        return null
    }
}

/**
 * Parses the touch/gesture report the bud pushes on command 0x0204.
 *
 * Gestures share command 0x0204 with the noise-control notify; the discriminator is the first
 * payload byte: `0x03` = noise-control report, `0xF1` = touch report. Captured on an Enco Air4 Pro
 * (firmware reporting product id 067C10) with the guided recording UI, where the gesture name was
 * chosen in the app *before* pressing, so every frame below is labelled by construction:
 *
 * ```
 * payload                          meaning
 * F1 02 01 01 01 02                tap, right         (single AND double — see below)
 * F1 01 01 02 06 02 C6 00          超长按完成/双击下一首, left  (C6 00 = 198, see below)
 * F1 02 01 03 03 02 06 01 08 01    triple tap, right  (two durations follow)
 * F1 02 01 04 08 02                ANC toggled by the bud itself, right
 * F1 01 01 06 0C 02                超长按 "volume ramp" tick, left
 * F1 02 01 06 0B 02                超长按 "volume ramp" tick, right
 *
 * Side labels re-verified on device 2026-12-05 (double-tap frames captured while the user
 * tapped a known ear: left bud → 01, right bud → 02, matching the 0x0401 write encoding).
 * The original tap/triple/ANC row labels had left/right swapped; the ramp-tick rows already
 * agreed with the corrected mapping.
 * ```
 *
 * Field layout (offsets are relative to the payload start, i.e. byte 9 of the frame):
 *
 * ```
 * offset 0      F1        touch report marker
 * offset 1      side      01 = left, 02 = right   <-- NOT part of the gesture identity
 * offset 2      01        always 1 in captures
 * offset 3      class     gesture family, see table below
 * offset 4      code      gesture within the family
 * offset 5      02        constant in every capture; purpose unknown
 * offset 6..    extra     class 02: hold duration (u16 LE, unit still unknown)
 *                         class 03: two durations, e.g. C6 00 C6 00
 * ```
 *
 * ### Why offset 1 is the side and not the gesture
 * An earlier revision read offset 5 as the side because the first two sessions only ever had `02`
 * or `03` there. A later session pressed both earbuds for every gesture and offset 5 stayed `02`
 * throughout while offset 1 alternated between `02` and `01`, which is the only byte that can be the
 * side.
 *
 * ### Tap frames: single vs double is decided by the firmware, not the module
 * The recording run showed every tap producing the same `01/01` frame. An earlier revision concluded
 * from this that the module must count taps in software to tell 单击 from 双击 — that conclusion was
 * wrong. In fact the firmware key table stores two distinct bindings (单击 `0x0101`, 双击 `0x0102`)
 * and the earbud counts taps and executes locally. The `01/01` frame is only a "tap happened"
 * notification, so the module ignores tap frames entirely and leaves single/double recognition to
 * the firmware (which also intelligently treats a double tap as resume-play while paused).
 *
 * ### class 06: the super-long-press volume ramp
 * While a super-long press is held, the bud repeats a `06/0B` (right) or `06/0C` (left) frame about
 * every second — the same cadence as the beep/volume step it plays. It is a repeat tick, not a new
 * gesture: executing it per frame would ramp the volume to 100 % from one hold. It is therefore
 * reported as [Repeat] and debounced by the dispatcher.
 *
 * ### Duration unit (待实测验证)
 * A previous revision claimed "units of 8 ms" (C6 → 198 ms). That does not survive the recorded
 * data: the same short press produced both `B8 00` (184) and `C6 00` (198), and a press the user
 * described as slow-to-trigger produced `08 01` (264). The values are monotonic with hold length but
 * the scale is unconfirmed, so they are reported raw rather than converted to milliseconds.
 */
object GestureEventParser {
    /** Which earbud produced the gesture. */
    enum class Side { LEFT, RIGHT }

    /** Gesture classes the module can act on. */
    enum class Kind { TAP, TRIPLE_TAP, LONG_PRESS, SUPER_LONG_PRESS, RAMP }

    /**
     * What the bud reported.
     *
     * [Gesture] is a touch the module is expected to handle; [LocalAction] is the bud telling us it
     * already did something itself; [Repeat] is a frame that belongs to a gesture already reported;
     * [Unrecognised] is a touch frame whose gesture identity has not been confirmed yet — logged with
     * its raw bytes but never executed.
     */
    sealed interface Report {
        val side: Side
        val raw: String
    }

    data class Gesture(override val side: Side, val kind: Kind, override val raw: String) : Report

    /** `action` is the raw code of the local action: 0x08 = ANC toggled by the bud. */
    data class LocalAction(override val side: Side, val action: Int, override val raw: String) : Report

    /** A frame belonging to a gesture that was already reported (hold tail, volume-ramp tick). */
    data class Repeat(override val side: Side, val cls: Int, val code: Int, override val raw: String) : Report

    /** A touch frame the module can identify as a touch but not yet as a specific gesture. */
    data class Unrecognised(
        override val side: Side,
        val cls: Int,
        val code: Int,
        override val raw: String,
    ) : Report

    /** True when the frame carries a touch report at all (used to claim it before ANC parsing). */
    fun looksLikeTouch(data: ByteArray): Boolean = extract(data) != null

    /** Backwards-compatible view: only gestures the module should execute. */
    fun parse(data: ByteArray): Gesture? = (report(data) as? Gesture)

    fun report(data: ByteArray): Report? {
        val fields = extract(data) ?: return null
        val side = fields.side
        val raw = fields.raw
        return when (fields.cls) {
            // `01/01` is both single and double tap; the dispatcher decides which binding applies.
            0x01 -> when (fields.code) {
                0x01 -> Gesture(side, Kind.TAP, raw)
                else -> Unrecognised(side, fields.cls, fields.code, raw)
            }
            0x02 -> when (fields.code) {
                // 2026-12-05 真机复核（Enco Air4 Pro）：双击执行绑定值 0x06（下一首）后，
                // 耳机上报与"超长按完成"完全同格式的 02/06 帧（尾部时长同在 190–260ms
                // 区间，无法从帧本身区分）。若把该帧当作超长按执行模块侧绑定，会在
                // 固件本地已切歌的同时再触发一次超长按绑定（默认右=音量加/左=音量减），
                // 复现"双击下一首 → 切歌+调音量"串扰。绑定已全部由耳机固件本地执行
                // （0x0401 写入表），模块一律不执行该帧，仅认领以免落入 ANC 解析器。
                0x06 -> Unrecognised(side, fields.cls, fields.code, raw)
                // `02/01` is the hold tail report and never appears alone.
                0x01 -> Repeat(side, fields.cls, fields.code, raw)
                else -> Unrecognised(side, fields.cls, fields.code, raw)
            }
            0x03 -> when (fields.code) {
                0x03 -> Gesture(side, Kind.TRIPLE_TAP, raw)
                else -> Unrecognised(side, fields.cls, fields.code, raw)
            }
            0x04 -> LocalAction(side, fields.code, raw)
            // Repeating tick while a super-long press stays held (volume ramp, one per second).
            0x06 -> Repeat(side, fields.cls, fields.code, raw)
            else -> Unrecognised(side, fields.cls, fields.code, raw)
        }
    }

    private class Fields(val side: Side, val cls: Int, val code: Int, val raw: String)

    private fun extract(data: ByteArray): Fields? {
        if (data.size < 15 || data[0] != 0xAA.toByte()) return null
        val cmd = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        if (cmd != Cmd.ANC_MODE_NOTIFY) return null
        val payLen = (data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8)
        val start = 9
        if (data.size < start + payLen || payLen < 6) return null
        if ((data[start].toInt() and 0xFF) != 0xF1) return null

        // Side lives at payload offset 1, not offset 5 (see the KDoc above).
        // 2026-12-05 真机复核修正：左耳双击帧为 F1 01 ...、右耳双击帧为 F1 02 ...，
        // 编码与 0x0401 写帧一致（01=左耳、02=右耳）。旧映射（01→RIGHT）会把左耳
        // 帧判成右耳——双击下一首误判为超长按时正是这一反转造成"左耳操作出音量加、
        // 右耳操作出音量减"的方向交叉。KDoc 录制表中 tap/triple/ANC 三行的左右
        // 标注系录制时记反，已随之修正；ramp tick 两行标注（按固件表音量方向推定）
        // 与新映射自洽。
        val side = when (data[start + 1].toInt() and 0xFF) {
            0x01 -> Side.LEFT
            0x02 -> Side.RIGHT
            else -> return null
        }
        val raw = data.copyOfRange(start, start + payLen).joinToString(" ") {
            "%02X".format(it.toInt() and 0xFF)
        }
        return Fields(
            side = side,
            cls = data[start + 3].toInt() and 0xFF,
            code = data[start + 4].toInt() and 0xFF,
            raw = raw,
        )
    }
}
