package moe.chenxy.oppopods.hook

import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import moe.chenxy.oppopods.config.A2dpPreferences
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.hook.leaudio.OppoLeAudioHook
import moe.chenxy.oppopods.hook.milink.MiLinkServiceHook
import moe.chenxy.oppopods.hook.settings.SettingsLhdcHook

class HookEntry : XposedModule() {
    private val TAG = "OppoPods-HookEntry"
    private val configListeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (!param.isFirstPackage) return

        when (param.packageName) {
            "com.android.bluetooth" -> {
                loadHook(OppoLeAudioHook(), param.defaultClassLoader, param.packageName)
                loadHook(HeadsetStateDispatcher, param.defaultClassLoader, param.packageName)
                loadHook(BluetoothUpstreamHeadsetHook(), param.defaultClassLoader, param.packageName)
                loadHook(ForceStatusBarHeadsetIconGuard, param.defaultClassLoader, param.packageName)
                runCatching {
                    A2dpSampleRateHook(getRemotePreferences(A2dpPreferences.PREFS_NAME)).apply {
                        module = this@HookEntry
                        appClassLoader = param.defaultClassLoader
                        onHook()
                    }
                }.onFailure { Log.w(TAG, "A2DP sample rate hook unavailable", it) }
            }
            // 蓝牙设备详情页：让 OPPO 耳机显示被 MIUI 白名单藏掉的「高清音频 / LHDC」开关。
            "com.android.settings" -> loadHook(SettingsLhdcHook, param.defaultClassLoader, param.packageName)
            "com.milink.service" -> loadHook(MiLinkServiceHook, param.defaultClassLoader, param.packageName)
            "com.xiaomi.bluetooth" -> {
                loadHook(MiBluetoothToastHook, param.defaultClassLoader, param.packageName)
                loadHook(BluetoothUpstreamHeadsetHook(), param.defaultClassLoader, param.packageName)
                // 新版 HyperOS 的 HeadsetIconShowManager 在该进程内隐藏 wireless_headset 图标。
                loadHook(ForceStatusBarHeadsetIconGuard, param.defaultClassLoader, param.packageName)
            }
        }
    }

    private fun loadHook(hook: HookContext, classLoader: ClassLoader, packageName: String) {
        Log.module = this
        hook.module = this
        hook.appClassLoader = classLoader
        hook.packageName = packageName
        hook.prefs = getRemotePreferences("oppopods_settings")
        Log.d(TAG, "loadHook package=$packageName hook=${hook.javaClass.simpleName}")
        ConfigManager.init(hook.prefs)
        val configListener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, key ->
            if (key == ConfigManager.PREF_KEY_CONFIG_JSON) {
                ConfigManager.refreshFromPrefs(sharedPreferences)
            }
        }
        configListeners.add(configListener)
        hook.prefs.registerOnSharedPreferenceChangeListener(configListener)
        hook.onHook()
    }
}
