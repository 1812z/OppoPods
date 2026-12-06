package moe.chenxy.oppopods.pods

import org.json.JSONObject

data class GestureRow(
    val action: Int,
    val button: Int,
    val wireAction: Int,
    val functions: List<Int>,
    val shared: Boolean,
    val isCall: Boolean,
    val editsNoiseCycle: Boolean = false,
    val defaultFunction: Int? = null,
)

data class GestureNoiseMode(val index: Int, val modeType: Int) {
    val bit: Int get() = 1 shl index
}

data class GestureCapability(
    val rows: List<GestureRow> = emptyList(),
    val noiseModes: List<GestureNoiseMode> = emptyList(),
    val sharedCycle: Boolean = false,
) {
    fun cycleType(side: Int): Int = if (sharedCycle) 1 else side + 2

    fun supportsCycle(mask: Int): Boolean {
        val allowed = noiseModes.fold(0) { result, mode -> result or mode.bit }
        return mask and allowed == mask && mask.countOneBits() in 1..3
    }
}

internal object GestureCatalog {
    // Official model configuration bits, in display order, mapped to RFCOMM function IDs.
    private val functions = listOf(
        9 to 0, 7 to 8, 2 to 1, 5 to 5, 6 to 6, 0 to 3, 3 to 11, 4 to 12,
        10 to 7, 11 to 10, 12 to 13, 13 to 17, 15 to 22, 16 to 18, 18 to 28, 19 to 29,
    )
    private val holdFunctions = functions.filter { it.second in setOf(0, 8, 3, 17) }

    fun parse(config: JSONObject?): GestureCapability {
        if (config == null) return GestureCapability()
        val holdType = config.optInt("longPressType")
        val noiseModes = parseNoiseModes(config)
        val rows = buildList {
            for (key in listOf("control", "callControl")) {
                val entries = config.optJSONArray(key) ?: continue
                val isCall = key == "callControl"
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue
                    val action = entry.optInt("action")
                    val hold = !isCall && action in setOf(11, 20, 25, 27)
                    if (hold && noiseModes.isEmpty()) continue
                    if (!isCall && (action in setOf(7, 8, 12, 13, 14, 15) ||
                            action == 4 && config.optInt("longPressVolume") == 1)
                    ) continue
                    var support = entry.optInt("support")
                    if (isCall && action in setOf(30, 34) && support and (1 shl 17) != 0) continue
                    if (!isCall && action in setOf(3, 18) && config.optInt("zenMode") == 3) {
                        support = support and (1 shl 16).inv()
                    }
                    val offered = if (hold) supported(holdType, holdFunctions) else supported(support, functions)
                    if (offered.isEmpty() && !hold) continue
                    val wireAction = when (action) {
                        11, 19, 20, 27 -> 4
                        16, 28, 32 -> 1
                        17, 26, 29, 33, 36 -> 2
                        18, 30, 34 -> 3
                        22, 31, 35 -> 6
                        else -> action
                    }
                    if (wireAction !in 1..6 && wireAction != 25 && wireAction != 37) continue
                    val default = supported(entry.optInt("defaultFunction"), functions).firstOrNull()
                    add(GestureRow(
                        action = action,
                        button = if (isCall && action >= 28) 6 else 1,
                        wireAction = wireAction,
                        functions = offered,
                        shared = isCall || entry.optInt("showEar") == 1,
                        isCall = isCall,
                        editsNoiseCycle = hold,
                        defaultFunction = default ?: offered.lastOrNull { isCall && it != 0 },
                    ))
                }
            }
        }
        return GestureCapability(
            rows = rows,
            noiseModes = noiseModes.takeIf { rows.any(GestureRow::editsNoiseCycle) }.orEmpty(),
            sharedCycle = holdType == 0,
        )
    }

    private fun supported(mask: Int, mapping: List<Pair<Int, Int>>): List<Int> =
        mapping.mapNotNull { (bit, id) -> id.takeIf { mask and (1 shl bit) != 0 } }

    private fun parseNoiseModes(config: JSONObject): List<GestureNoiseMode> {
        val modes = config.optJSONArray("noiseReductionMode") ?: return emptyList()
        val order = if (config.optInt("noiseReductionUIVersion") == 2) {
            listOf(4, 3, 5, 7, 10, 2, 6, 1)
        } else {
            listOf(4, 3, 5, 7, 10, 1, 2, 6)
        }
        return (0 until modes.length()).mapNotNull { i ->
            val mode = modes.optJSONObject(i) ?: return@mapNotNull null
            val type = mode.optInt("modeType")
            val index = mode.optInt("protocolIndex", -1)
            if (index !in 0..31 || type !in order || mode.optInt("decidedByDevice") == 1 ||
                mode.optBoolean("decidedByDevice")
            ) return@mapNotNull null
            GestureNoiseMode(index, type)
        }.sortedBy { order.indexOf(it.modeType) }.distinctBy { it.index }
    }
}

internal data class GestureAssignment(val side: Int, val button: Int, val action: Int, val function: Int)

internal fun List<GestureAssignment>.functionFor(row: GestureRow, side: Int): Int? =
    reportedFunctionFor(row, side) ?: row.defaultFunction

internal fun List<GestureAssignment>.reportedFunctionFor(row: GestureRow, side: Int): Int? =
    (firstOrNull { it.side == side && it.button == row.button && it.action == row.wireAction }
        ?: firstOrNull { it.side == 4 && it.button == row.button && it.action == row.wireAction }
        ?: firstOrNull { row.shared && it.button == row.button && it.action == row.wireAction })
        ?.function

internal object GestureProtocol {
    private const val QUERY_FUNCTIONS = 0x0108
    private const val SET_FUNCTION = 0x0401
    private const val NOISE_CYCLE = 2

    fun queryFunctions() = OppoPackets.buildPacket(QUERY_FUNCTIONS, payload = byteArrayOf(2, 3, 1))

    fun setFunction(row: GestureRow, side: Int, function: Int) = OppoPackets.buildPacket(
        SET_FUNCTION,
        payload = byteArrayOf(1, (if (row.shared) 4 else side).toByte(), row.button.toByte(),
            row.wireAction.toByte(), function.toByte()),
    )

    fun queryCycle(type: Int) = OppoPackets.buildPacket(
        Cmd.QUERY_ANC_MODE, payload = byteArrayOf(NOISE_CYCLE.toByte(), type.toByte()),
    )

    fun setCycle(type: Int, mask: Int): ByteArray {
        val count = (Int.SIZE_BITS - mask.countLeadingZeroBits() + 7) / 8
        val bits = ByteArray(count) { i -> (mask ushr (i * 8)).toByte() }
        return OppoPackets.buildPacket(
            Cmd.SET_ANC, payload = byteArrayOf(NOISE_CYCLE.toByte(), type.toByte()) + bits,
        )
    }

    sealed interface Report {
        data class Functions(val assignments: List<GestureAssignment>) : Report
        data class Cycle(val type: Int, val mask: Int) : Report
    }

    fun parse(packet: ByteArray): Report? {
        val command = CalibrationProtocol.commandOf(packet)
        if (command != (QUERY_FUNCTIONS or 0x8000) && command != (Cmd.QUERY_ANC_MODE or 0x8000) &&
            command != CalibrationProtocol.CMD_EVENT_NOTIFY
        ) return null
        val payload = CalibrationProtocol.payloadOf(packet) ?: return null
        val status = if (command == CalibrationProtocol.CMD_EVENT_NOTIFY) 3 else 0
        if (payload.size < 2 || payload[0].toInt() != status) return null
        if (command == (QUERY_FUNCTIONS or 0x8000)) {
            val count = payload[1].toInt() and 0xFF
            if (payload.size < 2 + 4 * count) return null
            return Report.Functions(List(count) { i ->
                val offset = 2 + 4 * i
                GestureAssignment(
                    payload[offset].toInt() and 0xFF, payload[offset + 1].toInt() and 0xFF,
                    payload[offset + 2].toInt() and 0xFF, payload[offset + 3].toInt() and 0xFF,
                )
            })
        }
        if (payload.size < 4 || payload[1].toInt() != NOISE_CYCLE) return null
        val type = payload[2].toInt()
        if (type !in listOf(1, 3, 4)) return null
        var mask = 0
        for (i in 3 until minOf(payload.size, 7)) {
            mask = mask or ((payload[i].toInt() and 0xFF) shl ((i - 3) * 8))
        }
        return Report.Cycle(type, mask)
    }
}
