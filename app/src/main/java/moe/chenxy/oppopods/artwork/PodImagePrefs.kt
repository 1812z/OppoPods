package moe.chenxy.oppopods.artwork

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import io.github.libxposed.service.XposedService
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.bluetooth.EarphoneAddresses
import moe.chenxy.oppopods.config.ConfigManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

enum class PodImageResource(val fileSuffix: String) {
    BOX("box"),
    LEFT("left"),
    RIGHT("right"),
}

@Serializable
data class PodModelArtwork(
    val path: String,
    val productId: String,
    val color: Int,
)

@Serializable
data class EarphonePref(
    val address: String,
    val name: String,
    val boxImagePath: String? = null,
    val leftImagePath: String? = null,
    val rightImagePath: String? = null,
    val lastConnectedAt: Long = System.currentTimeMillis(),
    val customBoxImage: Boolean = false,
    val modelArtwork: PodModelArtwork? = null,
    val gesturePreviews: Map<String, String>? = null,
) {
    internal fun heroModelFile(productId: String?, color: Int?): File? =
        if (customBoxImage && hasImage(PodImageResource.BOX)) null else modelFile(productId, color)

    internal fun modelFile(productId: String?, color: Int?): File? =
        modelArtwork?.takeIf {
            (productId == null || it.productId.equals(productId, ignoreCase = true)) &&
                (color == null || it.color == color)
        }?.let { File(it.path).takeIf { file -> file.isFile } }

    fun hasImage(resource: PodImageResource): Boolean =
        imagePath(resource)?.let { File(it).isFile } == true

    fun imagePath(resource: PodImageResource): String? = when (resource) {
        PodImageResource.BOX -> boxImagePath
        PodImageResource.LEFT -> leftImagePath
        PodImageResource.RIGHT -> rightImagePath
    }
}

object PodImagePrefs {
    const val AUTHORITY = "moe.chenxy.oppopods.podimages"
    const val PREF_KEY_EARPHONES = "earphone_prefs_json"
    private const val IMAGE_DIR = "pod_images"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(prefs: SharedPreferences): List<EarphonePref> {
        val raw = prefs.getString(PREF_KEY_EARPHONES, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(EarphonePref.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    internal fun visibleEarphones(
        history: List<EarphonePref>,
        addresses: EarphoneAddresses,
    ): List<EarphonePref> = history.mapNotNull { entry ->
        addresses.controlAddress(entry.address)?.let { it to entry }
    }.groupBy({ it.first }, { it.second }).map { (classic, group) ->
        val preferred = group.firstOrNull { it.address.equals(classic, ignoreCase = true) } ?: group.first()
        val box = group.firstOrNull { it.customBoxImage && it.boxImagePath != null }
            ?: preferred.takeIf { it.boxImagePath != null }
            ?: group.firstOrNull { it.boxImagePath != null }
        preferred.copy(
            address = classic,
            name = preferred.name.ifBlank { group.firstNotNullOfOrNull { it.name.takeIf(String::isNotBlank) }.orEmpty() },
            boxImagePath = box?.boxImagePath,
            customBoxImage = box?.customBoxImage == true,
            leftImagePath = preferred.leftImagePath ?: group.firstNotNullOfOrNull { it.leftImagePath },
            rightImagePath = preferred.rightImagePath ?: group.firstNotNullOfOrNull { it.rightImagePath },
            modelArtwork = preferred.modelArtwork ?: group.firstNotNullOfOrNull { it.modelArtwork },
            gesturePreviews = preferred.gesturePreviews ?: group.firstNotNullOfOrNull { it.gesturePreviews },
            lastConnectedAt = group.maxOf { it.lastConnectedAt },
        )
    }.sortedByDescending { it.lastConnectedAt }

    fun find(prefs: SharedPreferences, address: String): EarphonePref? {
        if (address.isBlank()) return null
        return load(prefs).firstOrNull { it.address.equals(address, ignoreCase = true) }
    }

    fun imageDir(context: Context): File = File(context.filesDir, IMAGE_DIR).apply { mkdirs() }

    @Synchronized
    fun upsertConnected(
        prefs: SharedPreferences,
        service: XposedService?,
        address: String,
        name: String,
    ): List<EarphonePref> {
        if (address.isBlank()) return load(prefs)
        val current = load(prefs)
        val existing = current.firstOrNull { it.address.equals(address, ignoreCase = true) }
        val updated = (existing ?: EarphonePref(address = address, name = name)).copy(
            name = name.ifBlank { existing?.name.orEmpty() },
            lastConnectedAt = System.currentTimeMillis(),
        )
        val normalized = listOf(updated) + current.filterNot { it.address.equals(address, ignoreCase = true) }
        return persist(prefs, service, normalized)
    }

    fun saveImage(
        context: Context,
        prefs: SharedPreferences,
        service: XposedService?,
        address: String,
        name: String,
        resource: PodImageResource,
        uri: Uri,
    ) {
        require(address.isNotBlank())
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val image = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longestEdge = maxOf(info.size.width, info.size.height)
            if (longestEdge > 1_536) {
                decoder.setTargetSize(
                    (info.size.width.toLong() * 1_536 / longestEdge).toInt().coerceAtLeast(1),
                    (info.size.height.toLong() * 1_536 / longestEdge).toInt().coerceAtLeast(1),
                )
            }
        }
        val bytes = try {
            ByteArrayOutputStream().use { output ->
                check(image.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            image.recycle()
        }
        saveImageBytes(context, prefs, service, address, name, mapOf(resource to bytes))
    }

    @Synchronized
    fun saveImageBytes(
        context: Context,
        prefs: SharedPreferences,
        service: XposedService?,
        address: String,
        name: String,
        images: Map<PodImageResource, ByteArray>,
        onlyMissing: Boolean = false,
        requestedAt: Long? = null,
    ): List<EarphonePref> {
        if (requestedAt != null && clearedAt(prefs, address) >= requestedAt) return load(prefs)
        val existing = find(prefs, address)
        return updateImages(context, prefs, service, address, name, customBoxImage = requestedAt == null) { resource, file ->
            val bytes = images[resource]?.takeIf { it.isNotEmpty() } ?: return@updateImages false
            if (onlyMissing && existing?.hasImage(resource) == true) return@updateImages false
            file.writeBytes(bytes)
            true
        }
    }

    @Synchronized
    internal fun saveControlArtwork(
        context: Context,
        prefs: SharedPreferences,
        service: XposedService?,
        address: String,
        name: String,
        artwork: ControlArtwork,
        onlyMissing: Boolean = false,
        requestedAt: Long? = null,
    ): List<EarphonePref> {
        if (requestedAt != null && clearedAt(prefs, address) >= requestedAt) return load(prefs)
        val existing = find(prefs, address)
        val previews = artwork.previews.takeUnless { onlyMissing && existing?.gesturePreviews != null }
        return updateImages(
            context, prefs, service, address, name,
            customBoxImage = requestedAt == null,
            gesturePreviews = previews,
        ) { resource, file ->
            val bytes = artwork.images[resource] ?: return@updateImages false
            if (onlyMissing && existing?.hasImage(resource) == true) return@updateImages false
            file.writeBytes(bytes)
            true
        }
    }

    @Synchronized
    internal fun saveModel(
        context: Context,
        prefs: SharedPreferences,
        address: String,
        name: String,
        productId: String,
        color: Int,
        bytes: ByteArray,
        requestedAt: Long,
    ): Boolean {
        if (clearedAt(prefs, address) >= requestedAt) return false
        val current = load(prefs)
        val existing = current.firstOrNull { it.address.equals(address, ignoreCase = true) }
        val dir = imageDir(context).canonicalFile
        val file = File.createTempFile("${address.safeFileName()}_model_", ".bin", dir)
        try {
            file.writeBytes(bytes)
            val updated = (existing ?: EarphonePref(address = address, name = name)).copy(
                modelArtwork = PodModelArtwork(file.absolutePath, productId, color),
            )
            save(prefs, if (existing == null) listOf(updated) + current
                else current.map { if (it === existing) updated else it })
        } catch (error: Exception) {
            file.delete()
            throw error
        }
        deleteArtworkFile(existing?.modelArtwork?.path, dir)
        return true
    }

    @Synchronized
    fun clearImages(context: Context, prefs: SharedPreferences, service: XposedService?, address: String) {
        prefs.edit().putLong(clearKey(address), System.currentTimeMillis()).apply()
        updateImages(
            context, prefs, service, address, "",
            clearedImages = PodImageResource.entries.toSet(),
            clearModel = true,
        ) { _, _ -> false }
    }

    fun clearedAt(prefs: SharedPreferences, address: String): Long = prefs.getLong(clearKey(address), 0L)

    private fun clearKey(address: String) = "pod_images_cleared_at_${address.uppercase()}"

    @Synchronized
    fun syncToService(prefs: SharedPreferences, service: XposedService) {
        if (prefs.contains(PREF_KEY_EARPHONES)) syncRemote(service, load(prefs))
    }

    private fun persist(
        prefs: SharedPreferences,
        service: XposedService?,
        earphones: List<EarphonePref>,
    ): List<EarphonePref> {
        val saved = save(prefs, earphones)
        if (service != null) syncRemote(service, saved)
        return saved
    }

    private fun syncRemote(service: XposedService, earphones: List<EarphonePref>) {
        runCatching { service.getRemotePreferences(ConfigManager.PREFS_NAME)?.let { save(it, earphones) } }
            .onFailure { android.util.Log.w("OppoPods-Images", "Could not sync earphone pictures", it) }
    }

    private fun updateImages(
        context: Context,
        prefs: SharedPreferences,
        service: XposedService?,
        address: String,
        name: String,
        clearedImages: Set<PodImageResource> = emptySet(),
        customBoxImage: Boolean = false,
        clearModel: Boolean = false,
        gesturePreviews: Map<String, ByteArray>? = null,
        write: (PodImageResource, File) -> Boolean,
    ): List<EarphonePref> {
        val current = load(prefs)
        if (address.isBlank()) return current
        val existing = current.firstOrNull { it.address.equals(address, ignoreCase = true) }
        val dir = imageDir(context).canonicalFile
        var updated = existing ?: EarphonePref(address = address, name = name)
        if (clearModel) updated = updated.copy(modelArtwork = null, gesturePreviews = null)
        val created = mutableListOf<File>()
        try {
            PodImageResource.entries.forEach { resource ->
                val file = File(dir, "${address.safeFileName()}_${resource.fileSuffix}_${UUID.randomUUID()}.img")
                created += file
                if (write(resource, file)) {
                    require(file.length() > 0) { "Empty earphone picture" }
                    updated = updated.withImagePath(resource, file.absolutePath, customBoxImage)
                } else if (resource in clearedImages) {
                    updated = updated.withImagePath(resource, null, false)
                }
            }
            if (gesturePreviews != null) {
                val previews = gesturePreviews.mapValues { (_, bytes) ->
                    val file = File.createTempFile("${address.safeFileName()}_gesture_", ".json", dir)
                    created += file
                    file.writeBytes(bytes)
                    file.absolutePath
                }
                updated = updated.copy(gesturePreviews = previews)
            }
        } catch (error: Exception) {
            created.forEach { it.delete() }
            throw error
        }
        if (updated == existing) return current
        updated = updated.copy(name = name.ifBlank { updated.name })
        val normalized = if (existing == null) listOf(updated) + current
            else current.map { if (it === existing) updated else it }
        val saved = persist(prefs, service, normalized)
        PodImageResource.entries.forEach { resource ->
            val oldPath = existing?.imagePath(resource) ?: return@forEach
            if (oldPath == updated.imagePath(resource)) return@forEach
            deleteArtworkFile(oldPath, dir)
        }
        if (clearModel) deleteArtworkFile(existing?.modelArtwork?.path, dir)
        if (clearModel || gesturePreviews != null) {
            existing?.gesturePreviews?.values?.forEach { deleteArtworkFile(it, dir) }
        }
        return saved
    }

    private fun deleteArtworkFile(path: String?, dir: File) {
        if (path == null) return
        runCatching {
            val file = File(path).canonicalFile
            if (file.parentFile == dir) file.delete()
        }
    }

    private fun save(prefs: SharedPreferences, earphones: List<EarphonePref>): List<EarphonePref> {
        val normalized = earphones.distinctBy { it.address.uppercase() }
        prefs.edit()
            .putString(PREF_KEY_EARPHONES, json.encodeToString(ListSerializer(EarphonePref.serializer()), normalized))
            .apply()
        return normalized
    }

    private fun EarphonePref.withImagePath(
        resource: PodImageResource,
        path: String?,
        customBoxImage: Boolean,
    ): EarphonePref = when (resource) {
        PodImageResource.BOX -> copy(boxImagePath = path, customBoxImage = customBoxImage)
        PodImageResource.LEFT -> copy(leftImagePath = path)
        PodImageResource.RIGHT -> copy(rightImagePath = path)
    }

    private fun String.safeFileName(): String = replace(Regex("[^A-Za-z0-9._-]"), "_")
}

fun EarphonePref.imageUri(resource: PodImageResource): Uri? {
    val path = imagePath(resource) ?: return null
    val fileName = File(path).name.takeIf { it.isNotBlank() } ?: return null
    return Uri.Builder()
        .scheme("content")
        .authority(PodImagePrefs.AUTHORITY)
        .appendPath(fileName)
        .build()
}
