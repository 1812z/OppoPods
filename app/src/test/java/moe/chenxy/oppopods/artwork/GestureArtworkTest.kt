package moe.chenxy.oppopods.artwork

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GestureArtworkTest {
    private val preview = """{"w":408,"h":660,"fr":60,"ip":0,"op":120,"layers":[{"ty":2}],
        "assets":[{"id":"bud","p":"data:image/png;base64,abcd","w":816,"h":1320}]}""".encodeToByteArray()

    @Test
    fun `control manifests choose each ear and action independently`() {
        val config = JSONObject(
            """{"leftLottieResList":[{"type":16,"path":"res/raw/model_left.json"}],
                "rightLottieResList":[{"type":20,"path":"res/raw/model_right.json"}]}""",
        )
        val files = mapOf(
            "res/raw/model_left.json" to preview,
            "res/raw/model_right.json" to preview,
            "res/raw/control_guide_double_pinch_right.json" to preview,
        )
        val found = GestureArtwork.readPreviews(config, files::get)
        assertEquals(setOf("left_16", "right_20", "right_17"), found.keys)
        assertArrayEquals(preview, found["left_16"])
    }

    @Test
    fun `invalid previews leave the static artwork available`() {
        val config = JSONObject(
            """{"leftLottieResList":[{"type":16,"path":"res/raw/../../outside.json"}],
                "rightLottieResList":[{"type":20,"path":"res/raw/truncated.json"}]}""",
        )
        val requested = mutableListOf<String>()
        val found = GestureArtwork.readPreviews(config) { path ->
            requested += path
            when (path) {
                "res/raw/truncated.json" -> "{".encodeToByteArray()
                "res/raw/control_guide_slide_down_left.json" -> preview
                else -> null
            }
        }
        assertFalse(requested.any { ".." in it })
        assertEquals(setOf("left_5"), found.keys)
    }
}
