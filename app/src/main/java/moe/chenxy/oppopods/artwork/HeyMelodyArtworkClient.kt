package moe.chenxy.oppopods.artwork

import android.graphics.BitmapFactory
import android.net.Network
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Downloads the 2D control package from HeyMelody and reads its declared images. */
internal class HeyMelodyArtworkClient(private val network: Network) {
    private companion object {
        private const val TAG = "OppoPods-ArtworkApi"
        private const val API_HOST = "iot-earbuds-cn.heytapmobi.com"
        private const val API_BASE = "https://$API_HOST/"
        private const val APP_KEY = "&*%earphone-OP7u3423**%$"
        private const val COMPAT_VERSION = 17006004

        private val DOWNLOAD_HOSTS = setOf(
            "iot-earbuds-cn.heytapimage.com",
            "iot-heythings-cn.heytapimage.com",
        )
        private val PRODUCT_ID = Regex("^[0-9A-Fa-f]{6}$")

        private const val MAX_METADATA = 1L * 1024 * 1024
        private const val MAX_ARCHIVE = 64L * 1024 * 1024
        private const val MAX_IMAGE = 8L * 1024 * 1024
        private const val MAX_MEMBERS = 2048
    }

    fun downloadControl(productId: String, color: Int, target: File): ControlArtwork? {
        return if (downloadResource(productId, color, target, model = false)) readControl(target) else null
    }

    fun downloadModel(productId: String, color: Int, target: File): ByteArray? {
        return if (downloadResource(productId, color, target, model = true)) readModel(target) else null
    }

    private fun downloadResource(productId: String, color: Int, target: File, model: Boolean): Boolean {
        if (!PRODUCT_ID.matches(productId) || color !in 0..15) return false
        val module = if (model) ",\"moduleId\":\"14\"" else ""
        val body = """{"platform":"android","channel":"2","versionCode":"$COMPAT_VERSION","productId":"$productId","color":"$color"$module}"""
        val endpoint = if (model) "fetch" else "control"
        val response = postJson(endpoint, body) ?: return false
        if (response.optInt("code", -1) != 0) return false
        val data = response.optJSONObject("data") ?: return false
        val url = data.optString(if (model) "resourceUrl" else "cartoonUrl").trim()
        val hash = data.optString("sha256").lowercase().trim()
        if (!isAllowedDownloadUri(url) || hash.length != 64 || hash.any { it !in "0123456789abcdef" }) return false
        return downloadToFile(url, hash, target)
    }

    /**
     * 下载并校验资源包。成功返回 true，文件已写入 [target]；失败会删除半成品。
     * 重定向只允许跳到欢律图片域名，最多 3 次。
     */
    private fun downloadToFile(url: String, sha256: String, target: File): Boolean {
        var current = runCatching { URL(url) }.getOrNull() ?: return false
        var redirects = 0
        while (true) {
            if (!isAllowedDownloadUri(current.toString())) return false
            val connection = runCatching {
                (network.openConnection(current) as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 8_000
                    readTimeout = 15_000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "*/*")
                }
            }.getOrNull() ?: return false
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                    if (location.isNullOrBlank() || redirects >= 3) return false
                    redirects += 1
                    current = runCatching { URL(current, location) }.getOrNull() ?: return false
                    continue
                }
                if (code !in 200..299) {
                    Log.w(TAG, "download rejected: HTTP $code ${url}")
                    return false
                }
                val length = connection.contentLengthLong
                if (length > MAX_ARCHIVE) {
                    Log.w(TAG, "download too large: $length")
                    return false
                }
                target.parentFile?.mkdirs()
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(81920)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_ARCHIVE) throw IOException("archive exceeds limit")
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                if (actual != sha256) {
                    Log.w(TAG, "Artwork checksum mismatch")
                    target.delete()
                    return false
                }
                return true
            } catch (error: Exception) {
                Log.w(TAG, "download failed: ${url}", error)
                target.delete()
                return false
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun readControl(zip: File): ControlArtwork? = runCatching {
        ZipFile(zip).use { archive ->
            if (archive.size() > MAX_MEMBERS) return null
            val config = readEntryBytes(archive, "config.json", MAX_METADATA) ?: return null
            val root = JSONObject(config.toString(StandardCharsets.UTF_8))
            fun image(key: String): ByteArray? {
                val path = findPath(root.opt(key)) ?: return null
                val bytes = readEntryBytes(archive, path, MAX_IMAGE) ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                return bytes.takeIf {
                    bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096 &&
                        bounds.outWidth.toLong() * bounds.outHeight <= 8_388_608L
                }
            }
            val detail = image("detailImageRes") ?: image("boxImageRes") ?: return null
            val left = image("leftImageRes") ?: return null
            val right = image("rightImageRes") ?: return null
            ControlArtwork(
                images = mapOf(PodImageResource.BOX to detail, PodImageResource.LEFT to left, PodImageResource.RIGHT to right),
                previews = GestureArtwork.readPreviews(root) { path ->
                    runCatching { readEntryBytes(archive, path, GestureArtwork.MAX_PREVIEW_BYTES.toLong()) }.getOrNull()
                },
            )
        }
    }.onFailure { Log.w(TAG, "Could not read artwork package", it) }.getOrNull()

    private fun readModel(zip: File): ByteArray? = runCatching {
        ZipFile(zip).use { archive ->
            if (archive.size() > MAX_MEMBERS) return null
            val config = readEntryBytes(archive, "config.json", MAX_METADATA) ?: return null
            val root = JSONObject(config.toString(StandardCharsets.UTF_8))
            for (key in listOf("model3D", "modelWebp")) {
                val path = findPath(root.opt(key)) ?: continue
                val bytes = readEntryBytes(archive, path, MAX_ARCHIVE) ?: continue
                if (isArtworkWebp(bytes) || VfxModel.parse(bytes) != null) return bytes
            }
            null
        }
    }.onFailure { Log.w(TAG, "Could not read model package", it) }.getOrNull()

    private fun isAllowedDownloadUri(value: String): Boolean = runCatching {
        val url = URL(value)
        url.protocol.equals("https", ignoreCase = true) && url.host in DOWNLOAD_HOSTS &&
            url.userInfo == null && (url.port == -1 || url.port == 443)
    }.getOrDefault(false)

    private fun postJson(endpoint: String, body: String): JSONObject? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(API_BASE + "v1/earphone/resource/$endpoint")
            if (url.host != API_HOST) return null
            connection = (network.openConnection(url) as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("appid", "earphone")
                setRequestProperty("sv", "v1")
                setRequestProperty("ts", System.currentTimeMillis().toString())
                setRequestProperty("nonce", UUID.randomUUID().toString())
                setRequestProperty("sign", sign(body))
            }
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "metadata HTTP $code")
                return null
            }
            val bytes = connection.inputStream.use { readLimited(it, MAX_METADATA) }
            JSONObject(bytes.toString(StandardCharsets.UTF_8))
        } catch (error: Exception) {
            Log.w(TAG, "metadata request failed", error)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun sign(body: String): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(APP_KEY.toByteArray(StandardCharsets.UTF_8), "HmacSHA1"))
        val hash = mac.doFinal(body.toByteArray(StandardCharsets.UTF_8))
        return hash.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun findPath(node: Any?, depth: Int = 0): String? {
        if (node == null || depth > 8) return null
        return when (node) {
            is JSONObject -> {
                val path = node.optString("path", "")
                if (path.isNotBlank()) {
                    path
                } else {
                    var found: String? = null
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        found = findPath(node.opt(keys.next()), depth + 1)
                        if (found != null) break
                    }
                    found
                }
            }
            is JSONArray -> {
                var found: String? = null
                for (index in 0 until node.length()) {
                    found = findPath(node.opt(index), depth + 1)
                    if (found != null) break
                }
                found
            }
            is String -> node.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    private fun readEntryBytes(archive: ZipFile, name: String, limit: Long): ByteArray? {
        if (!isSafeArchivePath(name)) return null
        var entry = archive.getEntry(name)
        if (entry == null && !name.substringAfterLast('/').contains('.')) {
            entry = archive.getEntry("$name.png")
        }
        if (entry == null || entry.isDirectory) return null
        if (entry.size > limit) return null
        return archive.getInputStream(entry).use { readLimited(it, limit) }
    }

    private fun isSafeArchivePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || path.contains('\\')) return false
        if (path.contains(':')) return false
        return path.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    private fun readLimited(input: InputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(81920)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw IOException("resource exceeds limit")
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }
}
