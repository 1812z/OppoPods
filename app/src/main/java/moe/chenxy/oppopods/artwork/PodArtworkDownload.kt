package moe.chenxy.oppopods.artwork

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Network
import android.os.PersistableBundle
import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.OppoPodsApp
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.pods.DeviceModelRegistry

internal object PodArtworkDownload {
    const val ACTION_AUTO_DOWNLOAD = "chen.action.oppopods.download_pod_artwork"
    private const val AUTO_DOWNLOAD_PREF = "auto_pod_artwork_download"
    private val productIdPattern = Regex("[0-9A-Fa-f]{6}")

    enum class Status { WAITING, DOWNLOADING, DONE, FAILED }

    private val _status = MutableStateFlow<Map<String, Status>>(emptyMap())
    val status = _status.asStateFlow()

    fun isAutoEnabled(context: Context): Boolean = prefs(context).getBoolean(AUTO_DOWNLOAD_PREF, true)

    fun setAutoEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(AUTO_DOWNLOAD_PREF, enabled).apply()
        if (enabled) return
        val scheduler = scheduler(context)
        scheduler.allPendingJobs.filter { job ->
            job.service.className == PodArtworkDownloadService::class.java.name &&
                !job.extras.getBoolean("manual")
        }.forEach { job ->
            scheduler.cancel(job.id)
            job.extras.getString("address")?.let { updateStatus(it, null) }
        }
    }

    fun identifyModel(context: Context, reportedId: String?, name: String): String? =
        reportedId?.takeIf { it != "000000" && productIdPattern.matches(it) }?.uppercase()
            ?: DeviceModelRegistry.byDeviceName(context, name)?.modelId?.takeIf(productIdPattern::matches)

    fun onEarbudsConnected(
        context: Context,
        address: String,
        name: String,
        reportedProductId: String?,
        color: Int?,
        connectedAt: Long,
    ) {
        val productId = identifyModel(context, reportedProductId, name) ?: return
        runCatching {
            context.sendBroadcast(Intent(ACTION_AUTO_DOWNLOAD).apply {
                setClassName(BuildConfig.APPLICATION_ID, PodArtworkConnectionReceiver::class.java.name)
                putExtra("address", address)
                putExtra("device_name", name)
                putExtra("product_id", productId)
                putExtra("artwork_color", color ?: -1)
                putExtra("connected_at", connectedAt)
            })
        }.onFailure { Log.w("OppoPods-Images", "Could not request earphone artwork", it) }
    }

    fun schedule(
        context: Context,
        address: String,
        name: String,
        productId: String,
        color: Int?,
        manual: Boolean,
        connectedAt: Long = 0L,
    ) {
        val key = address.uppercase()
        if (!BluetoothAdapter.checkBluetoothAddress(key) || !productIdPattern.matches(productId)) return
        if (!manual && !needsAutomaticDownload(context, key, connectedAt)) return
        val scheduler = scheduler(context)
        val id = jobId(key)
        val component = ComponentName(context, PodArtworkDownloadService::class.java)
        scheduler.getPendingJob(id)?.let { pending ->
            if (pending.service == component) return
            scheduler.cancel(id)
        }
        val extras = PersistableBundle().apply {
            putString("address", key)
            putString("name", name)
            putString("product_id", productId)
            putInt("color", color ?: -1)
            putBoolean("manual", manual)
            putLong("connected_at", connectedAt)
            putLong("requested_at", System.currentTimeMillis())
        }
        fun job(expedited: Boolean): JobInfo =
            JobInfo.Builder(id, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setExtras(extras)
                .setExpedited(expedited)
                .build()
        val expedited = manual && runCatching {
            scheduler.schedule(job(true)) == JobScheduler.RESULT_SUCCESS
        }.getOrDefault(false)
        val scheduled = expedited || runCatching { scheduler.schedule(job(false)) == JobScheduler.RESULT_SUCCESS }
            .onFailure { Log.w("OppoPods-Images", "Could not schedule artwork download", it) }
            .getOrDefault(false)
        updateStatus(key, if (scheduled) Status.WAITING else Status.FAILED)
    }

    fun cancel(context: Context, address: String) {
        val key = address.uppercase()
        scheduler(context).cancel(jobId(key))
        updateStatus(key, null)
    }

    fun updateStatus(address: String, value: Status?) {
        _status.update { if (value == null) it - address else it + (address to value) }
    }

    fun prefs(context: Context) = context.getSharedPreferences(ConfigManager.PREFS_NAME, Context.MODE_PRIVATE)

    private fun needsAutomaticDownload(context: Context, address: String, connectedAt: Long): Boolean {
        val prefs = prefs(context)
        if (!isAutoEnabled(context) || connectedAt <= PodImagePrefs.clearedAt(prefs, address)) return false
        val saved = PodImagePrefs.find(prefs, address)
        return PodImageResource.entries.any { saved?.hasImage(it) != true }
    }

    private fun scheduler(context: Context) = requireNotNull(context.getSystemService(JobScheduler::class.java))

    private fun jobId(address: String): Int = 0x50000000 or (address.hashCode() and 0x0FFFFFFF)

    suspend fun download(
        context: Context,
        network: Network,
        address: String,
        name: String,
        productId: String,
        preferredColor: Int,
        manual: Boolean,
        connectedAt: Long,
        requestedAt: Long,
    ): Status? = withContext(Dispatchers.IO) {
        val client = HeyMelodyArtworkClient(network)
        val modelDefault = when (productId.uppercase()) {
            "067410", "06C010" -> 3
            else -> 1
        }
        val colors = (listOf(preferredColor, modelDefault, 1, 2, 3, 0, 4, 5, 6, 7)).filter { it in 0..15 }.distinct()
        val prefs = prefs(context)
        val temp = File.createTempFile("earphone-artwork-", ".zip", context.cacheDir)
        try {
            for (color in colors) {
                ensureActive()
                if (!manual && !needsAutomaticDownload(context, address, connectedAt)) return@withContext null
                val images = client.downloadImages(productId, color, temp) ?: continue
                ensureActive()
                if (!manual && !needsAutomaticDownload(context, address, connectedAt)) return@withContext null
                if (PodImagePrefs.clearedAt(prefs, address) >= requestedAt) return@withContext null
                PodImagePrefs.saveImageBytes(
                    context, prefs, OppoPodsApp.xposedService, address, name, images,
                    onlyMissing = !manual,
                    requestedAt = requestedAt,
                )
                return@withContext Status.DONE
            }
            Status.FAILED
        } finally {
            temp.delete()
        }
    }
}

class PodArtworkConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PodArtworkDownload.ACTION_AUTO_DOWNLOAD) return
        val address = intent.getStringExtra("address") ?: return
        val productId = intent.getStringExtra("product_id") ?: return
        PodArtworkDownload.schedule(
            context = context,
            address = address,
            name = intent.getStringExtra("device_name").orEmpty(),
            productId = productId,
            color = intent.getIntExtra("artwork_color", -1).takeIf { it >= 0 },
            manual = false,
            connectedAt = intent.getLongExtra("connected_at", 0),
        )
    }
}

class PodArtworkDownloadService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val extras = params.extras
        val address = extras.getString("address") ?: return false
        val product = extras.getString("product_id") ?: return false
        val network = params.network ?: run {
            PodArtworkDownload.updateStatus(address, PodArtworkDownload.Status.FAILED)
            return false
        }
        PodArtworkDownload.updateStatus(address, PodArtworkDownload.Status.DOWNLOADING)
        jobs[params.jobId] = scope.launch {
            val status = try {
                PodArtworkDownload.download(
                    applicationContext, network, address, extras.getString("name").orEmpty(), product,
                    extras.getInt("color"), extras.getBoolean("manual"), extras.getLong("connected_at"),
                    extras.getLong("requested_at"),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("OppoPods-Images", "Artwork download failed", error)
                PodArtworkDownload.Status.FAILED
            }
            currentCoroutineContext().ensureActive()
            PodArtworkDownload.updateStatus(address, status)
            jobs.remove(params.jobId)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        val retry = params.stopReason == JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY
        params.extras.getString("address")?.let {
            PodArtworkDownload.updateStatus(it, if (retry) PodArtworkDownload.Status.WAITING else null)
        }
        return retry
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
