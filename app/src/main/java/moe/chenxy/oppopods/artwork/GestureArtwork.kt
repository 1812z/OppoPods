package moe.chenxy.oppopods.artwork

import org.json.JSONObject

internal data class ControlArtwork(
    val images: Map<PodImageResource, ByteArray>,
    val previews: Map<String, ByteArray>,
)

internal object GestureArtwork {
    const val MAX_PREVIEW_BYTES = 1024 * 1024
    const val MAX_CONFIG_BYTES = 1024 * 1024
    private val rawPath = Regex("res/raw/[a-zA-Z0-9_-]+\\.json")
    private val fallbackNames = mapOf(
        1 to "single_tap",
        2 to "double_tap",
        3 to "triple_tap",
        4 to "long_press",
        5 to "slide_up",
        16 to "single_pinch",
        17 to "double_pinch",
        18 to "triple_pinch",
        20 to "long_pinch",
    )

    fun key(side: Int, action: Int): String = "${if (side == 1) "left" else "right"}_$action"

    fun readPreviews(config: JSONObject?, read: (String) -> ByteArray?): Map<String, ByteArray> = buildMap {
        val loaded = mutableMapOf<String, ByteArray?>()
        fun load(path: String): ByteArray? {
            if (!rawPath.matches(path)) return null
            if (!loaded.containsKey(path)) loaded[path] = read(path)?.takeIf(::isPreview)
            return loaded[path]
        }
        for ((side, name) in listOf(1 to "left", 2 to "right")) {
            val list = config?.optJSONArray("${name}LottieResList")
            for (i in 0 until minOf(list?.length() ?: 0, 40)) {
                val entry = list?.optJSONObject(i) ?: continue
                val type = entry.optInt("type")
                if (type !in 1..37) continue
                load(entry.optString("path"))?.let { put(key(side, type), it) }
            }
            for ((action, suffix) in fallbackNames) {
                val key = key(side, action)
                if (key in this) continue
                val path = "res/raw/control_guide_${suffix}_$name.json"
                val animation = load(path) ?: if (action == 5) {
                    load("res/raw/control_guide_slide_down_$name.json")
                } else null
                if (animation != null) put(key, animation)
            }
        }
    }

    // Preview files are self-contained. External image references cannot be rendered from a loose JSON file.
    private fun isPreview(bytes: ByteArray): Boolean = bytes.isNotEmpty() && bytes.size <= MAX_PREVIEW_BYTES &&
        runCatching {
            val root = JSONObject(bytes.toString(Charsets.UTF_8))
            val layers = root.getJSONArray("layers")
            val images = root.optJSONArray("assets")
            val width = root.optInt("w")
            val height = root.optInt("h")
            val rate = root.optDouble("fr")
            val duration = root.optDouble("op") - root.optDouble("ip")
            width in 1..2048 && height in 1..2048 && rate in 1.0..120.0 &&
                duration in 1.0..(rate * 30) && layers.length() in 1..150 &&
                (0 until (images?.length() ?: 0)).all { i ->
                    val image = images?.optJSONObject(i) ?: return@all false
                    !image.has("p") || (image.optString("p").startsWith("data:image/") &&
                        image.optInt("w") in 1..2048 && image.optInt("h") in 1..2048)
                }
        }.getOrDefault(false)
}
