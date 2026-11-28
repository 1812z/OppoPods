package moe.chenxy.oppopods

import android.app.Application
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import moe.chenxy.oppopods.config.A2dpPreferences
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.config.ConnectionPopupPreferences
import moe.chenxy.oppopods.artwork.PodImagePrefs
import moe.chenxy.oppopods.utils.AppVisibility
import java.util.concurrent.CopyOnWriteArraySet

class OppoPodsApp : Application(), XposedServiceHelper.OnServiceListener {
    override fun onCreate() {
        super.onCreate()
        AppVisibility.install(this)
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        Log.d(TAG, "LSPosed service bound api=${service.apiVersion} framework=${service.frameworkName}/${service.frameworkVersionCode}")
        xposedService = service
        val prefs = getSharedPreferences(ConfigManager.PREFS_NAME, MODE_PRIVATE)
        PodImagePrefs.syncToService(prefs, service)
        ConnectionPopupPreferences.sync(prefs, service)
        AppVisibility.republish()
        A2dpPreferences.sync(getSharedPreferences(A2dpPreferences.PREFS_NAME, MODE_PRIVATE), service)
        notifyListeners(service)
    }

    override fun onServiceDied(service: XposedService) {
        if (xposedService == service) {
            Log.d(TAG, "LSPosed service died")
            xposedService = null
            notifyListeners(null)
        }
    }

    private fun notifyListeners(service: XposedService?) {
        listeners.forEach { it(service) }
    }

    companion object {
        private const val TAG = "OppoPods-App"

        @Volatile
        var xposedService: XposedService? = null
            private set

        private val listeners = CopyOnWriteArraySet<(XposedService?) -> Unit>()

        fun addServiceListener(listener: (XposedService?) -> Unit) {
            listeners.add(listener)
            listener(xposedService)
        }

        fun removeServiceListener(listener: (XposedService?) -> Unit) {
            listeners.remove(listener)
        }
    }
}
