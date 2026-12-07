package moe.chenxy.oppopods.pods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryParserTest {
    @Test
    fun readsEncoX4QueryResponse() {
        val packet = "AA 0F 00 00 06 81 F0 08 00 00 03 01 C6 02 C6 03 46"
            .split(' ').map { it.toInt(16).toByte() }.toByteArray()

        assertEquals(
            BatteryParser.BatteryResult(
                BatteryParser.BatteryInfo(70, true),
                BatteryParser.BatteryInfo(70, true),
                BatteryParser.BatteryInfo(70, false),
            ),
            BatteryParser.parse(packet),
        )
    }

    @Test
    fun rejectsFailedOrTruncatedQueryResponse() {
        assertNull(BatteryParser.parse(response(0x03, 0x00)))
        assertNull(BatteryParser.parse(response(0x00, 0x02, 0x01, 90)))
    }

    @Test
    fun ignoresCaseBytesBeyondTheDeclaredEntries() {
        val battery = checkNotNull(BatteryParser.parse(response(0x00, 0x02, 0x01, 90, 0x02, 90, 0x03, 0x00)))

        assertEquals(BatteryParser.BatteryInfo(90, false), battery.left)
        assertEquals(BatteryParser.BatteryInfo(90, false), battery.right)
        assertNull(battery.case)
    }

    @Test
    fun preservesExplicitZeroCaseLevel() {
        val battery = checkNotNull(BatteryParser.parse(response(0x00, 0x01, 0x03, 0x00)))

        assertEquals(BatteryParser.BatteryInfo(0, false), battery.case)
    }

    private fun response(vararg payload: Byte): ByteArray =
        OppoPackets.buildPacket(Cmd.BATTERY_RESPONSE, payload = payload)
}
