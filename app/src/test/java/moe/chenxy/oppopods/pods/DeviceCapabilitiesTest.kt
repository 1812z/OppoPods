package moe.chenxy.oppopods.pods

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DeviceCapabilitiesTest {
    private val assets = File("src/main/assets")

    private val entries by lazy {
        val models = JSONObject(assets.resolve("device_models.json").readText()).getJSONArray("whiteList")
        List(models.length()) { models.getJSONObject(it) }
    }

    private fun capabilities(name: String): ModelCapabilities =
        DeviceModelRegistry.parse(requireNotNull(DeviceModelRegistry.findByName(entries, name)))

    @Test
    fun `known models retain their capabilities`() {
        assertTrue(capabilities("OPPO Enco Free4").adaptiveSupported)
        assertFalse(capabilities("OPPO Enco Free").adaptiveSupported)
        assertTrue(capabilities("OPPO Enco Free4（丹拿版）").adaptiveSupported)
        assertTrue(capabilities("OPPO Enco X3").spatialAudioSupported)
        assertTrue(capabilities("OPPO Enco Air5").spatialSoundSwitchSupported)
    }

    @Test
    fun `gesture options and cycle sharing come from each model`() {
        for (name in listOf("OPPO Enco X4", "OnePlus Buds Pro 4")) {
            val gestures = capabilities(name).gestures
            val hold = gestures.rows.single { it.editsNoiseCycle }
            assertEquals(listOf(0, 8, 3, 17), hold.functions)
            assertEquals(4, hold.wireAction)
            assertEquals(listOf(1, 11, 2, 0), gestures.noiseModes.map { it.index })
            assertEquals(3, gestures.cycleType(1))
            assertEquals(4, gestures.cycleType(2))
        }

        val free4 = capabilities("OPPO Enco Free4").gestures
        assertTrue(free4.rows.single { it.editsNoiseCycle }.functions.isEmpty())
        assertEquals(1, free4.cycleType(1))
        assertEquals(1, free4.cycleType(2))
        assertTrue(capabilities("OnePlus Buds Clip").gestures.noiseModes.isEmpty())
        assertTrue(DeviceModelRegistry.parse(JSONObject()).gestures.rows.isEmpty())
    }

    @Test
    fun `blank names and model prefixes do not resolve`() {
        for (name in listOf(null, "", "   ", "---", "OPPO Enco Fre", "OPPO Enco Boh")) {
            assertNull(DeviceModelRegistry.findByName(entries, name))
        }
    }

    @Test
    fun `primary model name takes precedence over an alias`() {
        val aliasOwner = JSONObject(
            """{"name":"Other","children":[{"name":"Shared"}],"function":{}}"""
        )
        val primary = JSONObject("""{"name":"Shared","function":{}}""")
        assertEquals(primary, DeviceModelRegistry.findByName(listOf(aliasOwner, primary), "Shared"))
    }

    @Test
    fun `upstream models resolve to their product IDs`() {
        mapOf(
            "OPPO Enco X4" to "06EC10",
            "oppo enco bohr" to "06EC10",
            "OPPO Enco Buds3s" to "06F450",
            "OnePlus Buds Pro 4" to "067814",
            "OnePlus Buds Clip" to "06E410",
        ).forEach { (name, productId) ->
            assertEquals(productId, capabilities(name).modelId)
        }
    }

    @Test
    fun `find earbuds recognizes both catalog flags`() {
        assertTrue(capabilities("OPPO Enco X4").findEarbudsSupported)
        for (flag in listOf("heyFindDevice", "findDevice")) {
            val entry = JSONObject().put("function", JSONObject().put(flag, 1))
            assertTrue(DeviceModelRegistry.parse(entry).findEarbudsSupported)
            entry.getJSONObject("function").put(flag, 0)
            assertFalse(DeviceModelRegistry.parse(entry).findEarbudsSupported)
        }
        assertFalse(DeviceModelRegistry.parse(JSONObject()).findEarbudsSupported)
    }

    @Test
    fun `Enco X4 exposes calibration audio and equalizer capabilities`() {
        val x4 = capabilities("OPPO Enco X4")
        assertTrue(x4.adaptiveSupported)
        assertFalse(x4.legacyAnc)
        assertTrue(x4.spatialAudioSupported)
        assertTrue(x4.dualDeviceSupported)
        assertTrue(x4.calibration.fitDetection)
        assertTrue(x4.calibration.hearingEnhancement)
        assertTrue(x4.calibration.earScan)
        assertTrue(x4.customEqSupported)
        assertEquals(listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000), x4.customEqFrequencies)
        assertEquals(mapOf(0 to 42, 1 to 46, 2 to 28, 3 to 29, 7 to 43), x4.eqPresets.associate { it.id to it.modeType })
        assertEquals(mapOf(0 to 11, 1 to 2, 2 to 3, 3 to 4, 7 to 12), x4.eqPresets.associate { it.id to it.summaryId })
        assertTrue(x4.eqPresets.all { it.tag == 3 })

        for (name in listOf("eq_mode_names.json", "eq_mode_names.en.json")) {
            val mapping = JSONObject(assets.resolve(name).readText()).getJSONObject("mapping")
            assertTrue(x4.eqPresets.all { mapping.optString(it.modeType.toString()).isNotBlank() })
        }
    }

    @Test
    fun encoX4TuningKeepsPresetIdsAndAllTenSignedGains() {
        val x4 = capabilities("OPPO Enco X4")
        val classic = x4.eqPresets.single { it.summaryId == 12 }
        assertArrayEquals(
            OppoPackets.buildPacket(Cmd.SET_EQ, payload = byteArrayOf(7)),
            Enums.eqPresetPacket(classic.id),
        )

        val preset = EqDevicePreset(
            id = 8,
            name = "自定义 EQ",
            frequencies = x4.customEqFrequencies,
            gains = listOf(-6, -4, -2, 0, 1, 2, 3, 4, 5, 6),
        )
        val nameBytes = preset.name.toByteArray(Charsets.UTF_8)
        val packets = listOf(
            OppoPackets.buildSaveEqualizer(0, preset.name, preset.frequencies, preset.gains),
            OppoPackets.buildSaveEqualizer(preset.id, preset.name, preset.frequencies, preset.gains),
            OppoPackets.buildDeleteEqualizer(preset),
        )
        packets.forEachIndexed { index, packet ->
            assertEquals(Cmd.SET_EQ_DETAIL, (packet[4].toInt() and 0xFF) or (packet[5].toInt() shl 8))
            assertEquals(index + 1, packet[9].toInt())
            assertEquals(if (index == 0) 0 else preset.id, packet[12].toInt())
            assertEquals(nameBytes.size, packet[13].toInt())
            assertArrayEquals(nameBytes, packet.copyOfRange(14, 14 + nameBytes.size))
            val countOffset = 14 + nameBytes.size
            assertEquals(10, packet[countOffset].toInt())
            for (band in preset.frequencies.indices) {
                val offset = countOffset + 1 + 3 * band
                val frequency = (packet[offset].toInt() and 0xFF) or (packet[offset + 1].toInt() shl 8)
                assertEquals(preset.frequencies[band], frequency)
                assertEquals(preset.gains[band], packet[offset + 2].toInt())
            }
        }
    }

    @Test
    fun `Enco X4 product ID and adaptive ANC use the expected protocol values`() {
        val productIdPacket = OppoPackets.buildPacket(
            Cmd.PRODUCT_ID_RESPONSE,
            payload = byteArrayOf(0x00, 0x10, 0xEC.toByte(), 0x06),
        )
        assertEquals("06EC10", ProductIdParser.parse(productIdPacket))

        val x4Entry = requireNotNull(DeviceModelRegistry.findByName(entries, "OPPO Enco X4"))
        val modes = x4Entry.getJSONObject("function").getJSONArray("noiseReductionMode")
        val adaptive = (0 until modes.length()).map { modes.getJSONObject(it) }
            .single { it.getInt("modeType") == 10 }
        val mask = 1 shl adaptive.getInt("protocolIndex")
        assertArrayEquals(
            byteArrayOf(0x01, 0x01, mask.toByte(), (mask shr 8).toByte()),
            Enums.ANC_ADAPTIVE.copyOfRange(9, Enums.ANC_ADAPTIVE.size),
        )
    }
}
