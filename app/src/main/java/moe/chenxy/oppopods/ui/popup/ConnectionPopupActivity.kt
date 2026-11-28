package moe.chenxy.oppopods.ui.popup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.core.view.WindowCompat
import java.util.function.Consumer
import kotlinx.coroutines.delay
import moe.chenxy.oppopods.artwork.PodImagePrefs
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.config.ConnectionPopupPreferences
import moe.chenxy.oppopods.ui.AppLocale
import moe.chenxy.oppopods.ui.AppTheme
import moe.chenxy.oppopods.ui.AppearanceSettings
import moe.chenxy.oppopods.ui.LocalAppearance
import moe.chenxy.oppopods.ui.components.AppearanceModalHost
import moe.chenxy.oppopods.utils.AppVisibility
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction
import top.yukonga.miuix.kmp.glass.GlassDialogDefaults
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

private const val DISMISS_DELAY_MS = 8_000L
private const val BLUETOOTH_SENDER_PERMISSION = "android.permission.BLUETOOTH_PRIVILEGED"
private var mostRecentConnection = 0L

class ConnectionPopupActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences(ConfigManager.PREFS_NAME, Context.MODE_PRIVATE) }
    private var earphone by mutableStateOf<PopupEarphone?>(null)
    private var connectedAt by mutableLongStateOf(0L)
    private var dismissRequested by mutableStateOf(false)
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent) {
            val device = earphone ?: return
            if (!device.address.equals(intent.getStringExtra("address"), ignoreCase = true)) return
            when (intent.action) {
                OppoPodsAction.ACTION_PODS_BATTERY_CHANGED -> {
                    intent.getParcelableExtra("status", BatteryParams::class.java)?.let {
                        earphone = device.copy(battery = it)
                    }
                }
                OppoPodsAction.ACTION_PODS_CONNECTED,
                OppoPodsAction.ACTION_PODS_ARTWORK_COLOR -> {
                    earphone = device.copy(
                        name = intent.getStringExtra("device_name")?.takeIf { it.isNotBlank() } ?: device.name,
                        productId = intent.popupProductId() ?: device.productId,
                        color = intent.popupColor() ?: device.color,
                    )
                }
                OppoPodsAction.ACTION_PODS_DISCONNECTED -> dismissRequested = true
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val restoredConnection = savedInstanceState?.getLong(OppoPodsAction.EXTRA_CONNECTION_POPUP_EVENT_TIME)
        if (!acceptRequest(intent, restoredConnection)) {
            finish()
            return
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.isNavigationBarContrastEnforced = false
        registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(OppoPodsAction.ACTION_PODS_BATTERY_CHANGED)
                addAction(OppoPodsAction.ACTION_PODS_CONNECTED)
                addAction(OppoPodsAction.ACTION_PODS_ARTWORK_COLOR)
                addAction(OppoPodsAction.ACTION_PODS_DISCONNECTED)
            },
            BLUETOOTH_SENDER_PERMISSION,
            null,
            Context.RECEIVER_EXPORTED,
        )
        receiverRegistered = true

        val appearance = AppearanceSettings(prefs)
        val themeMode = when (prefs.getInt("theme_mode", 0)) {
            1 -> ColorSchemeMode.Light
            2 -> ColorSchemeMode.Dark
            else -> ColorSchemeMode.System
        }
        setContent {
            val settings = rememberConnectionPopupSettings(prefs)
            var artwork by remember(prefs) { mutableStateOf(PodImagePrefs.load(prefs)) }
            DisposableEffect(prefs) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == PodImagePrefs.PREF_KEY_EARPHONES) artwork = PodImagePrefs.load(prefs)
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            LaunchedEffect(connectedAt) {
                delay((connectedAt + DISMISS_DELAY_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                dismissRequested = true
            }
            LaunchedEffect(dismissRequested, connectedAt) {
                if (dismissRequested) {
                    delay(600L)
                    finish()
                }
            }

            AppLocale.Provider(language = prefs.getInt("app_language", AppLocale.SYSTEM)) {
                CompositionLocalProvider(LocalAppearance provides appearance) {
                    AppTheme(
                        colorSchemeMode = themeMode,
                        accentMode = prefs.getInt("accent_mode", 0),
                        seedColor = Color(appearance.seedColor),
                    ) {
                        val radius = with(LocalDensity.current) { appearance.interfaceGlass.radius.roundToPx() }
                        val blur = rememberWindowBlur(
                            window,
                            radius.takeIf { appearance.glassEnabled && appearance.interfaceGlass.enabled } ?: 0,
                        )
                        val color = GlassDialogDefaults.containerColor()
                        AppearanceModalHost(captureScene = false) {
                            earphone?.let { device ->
                                ConnectionPopup(
                                    device = device,
                                    resources = artwork.firstOrNull { it.address.equals(device.address, ignoreCase = true) },
                                    settings = settings,
                                    show = !dismissRequested,
                                    containerColor = if (blur) {
                                        color.copy(alpha = 0.70f + 0.24f * appearance.interfaceGlass.tintStrength)
                                    } else {
                                        color
                                    },
                                    onDismiss = { dismissRequested = true },
                                    onDismissFinished = { if (dismissRequested) finish() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (acceptRequest(intent)) {
            setIntent(intent)
        } else if (AppVisibility.isAppVisible) {
            // The user is now inside the module UI, so a lingering popup makes no sense.
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        // Same idea: once one of our own screens takes over, the popup should go away.
        if (AppVisibility.isAppVisible) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(OppoPodsAction.EXTRA_CONNECTION_POPUP_EVENT_TIME, connectedAt)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (receiverRegistered) unregisterReceiver(receiver)
        super.onDestroy()
    }

    private fun acceptRequest(intent: Intent, restoredConnection: Long? = null): Boolean {
        val event = intent.freshConnectionEvent() ?: return false
        if (event <= mostRecentConnection && event != restoredConnection) return false
        if (!ConnectionPopupPreferences.isEnabled(prefs)) return false
        // Falls back to the in-process state in case the preference was not synced yet.
        if (AppVisibility.isAppVisible) return false
        val address = intent.getStringExtra("address")?.takeIf { it.isNotBlank() } ?: return false
        val battery = intent.getParcelableExtra("status", BatteryParams::class.java) ?: return false
        mostRecentConnection = event
        connectedAt = event
        earphone = PopupEarphone(
            address = address,
            name = intent.getStringExtra("device_name").orEmpty(),
            productId = intent.popupProductId(),
            color = intent.popupColor(),
            battery = battery,
        )
        dismissRequested = false
        return true
    }
}

class ConnectionPopupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = intent.freshConnectionEvent() ?: return
        if (event <= mostRecentConnection || !Settings.canDrawOverlays(context)) return
        val prefs = context.getSharedPreferences(ConfigManager.PREFS_NAME, Context.MODE_PRIVATE)
        if (!ConnectionPopupPreferences.isEnabled(prefs)) return
        if (AppVisibility.isAppVisible) return
        runCatching {
            context.startActivity(
                Intent(intent).setClass(context, ConnectionPopupActivity::class.java)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { Log.w("OppoPods-Popup", "Could not launch connection popup", it) }
    }
}

private fun Intent.freshConnectionEvent(): Long? {
    if (action != OppoPodsAction.ACTION_PODS_CONNECTION_POPUP) return null
    val receivedAt = getLongExtra(OppoPodsAction.EXTRA_CONNECTION_POPUP_EVENT_TIME, 0L)
    return receivedAt.takeIf { it > 0L && SystemClock.elapsedRealtime() - it in 0L until DISMISS_DELAY_MS }
}

private fun Intent.popupProductId(): String? =
    getStringExtra("product_id")?.takeIf { it.isNotBlank() && it != "000000" }

private fun Intent.popupColor(): Int? =
    getIntExtra("artwork_color", -1).takeIf { it in 0..15 }

@Composable
private fun rememberWindowBlur(window: Window, radius: Int): Boolean {
    if (radius <= 0) return false
    val manager = window.windowManager
    var enabled by remember(manager) { mutableStateOf(manager.isCrossWindowBlurEnabled) }
    DisposableEffect(window, radius) {
        val listener = Consumer<Boolean> { enabled = it }
        manager.addCrossWindowBlurEnabledListener(window.context.mainExecutor, listener)
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.attributes = window.attributes.apply { setBlurBehindRadius(radius.coerceAtMost(80)) }
        onDispose {
            manager.removeCrossWindowBlurEnabledListener(listener)
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        }
    }
    return enabled
}
