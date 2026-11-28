package moe.chenxy.oppopods.ui.pages

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.bluetooth.ACTION_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.ACTION_QUERY_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.A2dpLockState
import moe.chenxy.oppopods.bluetooth.A2dpStatus
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_ADDRESS
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.supportsA2dpSampleRate
import moe.chenxy.oppopods.config.A2dpPreference
import moe.chenxy.oppopods.config.A2dpPreferences
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_16
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_24
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_32
import moe.chenxy.oppopods.config.A2dpPreferences.RATE_48_KHZ
import moe.chenxy.oppopods.config.A2dpPreferences.RATE_192_KHZ
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearanceDropdown
import moe.chenxy.oppopods.ui.components.AppearanceItemMargin
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun A2dpParametersPage(
    padding: PaddingValues,
    address: String,
    name: String,
    service: XposedService?,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(A2dpPreferences.PREFS_NAME, Context.MODE_PRIVATE) }
    var target by remember(address, prefs) { mutableStateOf(A2dpPreferences.load(prefs)[address] ?: A2dpPreference()) }
    fun save(preference: A2dpPreference) {
        A2dpPreferences.update(prefs, service, address, preference)
        target = preference
    }
    var snapshot by remember(address) { mutableStateOf<A2dpStatus?>(null) }
    var receivedAt by remember(address) { mutableLongStateOf(0L) }
    var timedOut by remember(address) { mutableStateOf(false) }

    DisposableEffect(context, address) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getStringExtra(EXTRA_A2DP_ADDRESS) != address) return
                val raw = intent.getStringExtra(EXTRA_A2DP_STATUS) ?: return
                val status = runCatching { Json.decodeFromString<A2dpStatus>(raw) }.getOrNull() ?: return
                snapshot = status
                receivedAt = SystemClock.elapsedRealtime()
                timedOut = false
            }
        }
        context.registerReceiver(
            receiver, IntentFilter(ACTION_A2DP_STATUS), "android.permission.BLUETOOTH_PRIVILEGED",
            null, Context.RECEIVER_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(context, address) {
        val startedAt = SystemClock.elapsedRealtime()
        while (true) {
            if (SystemClock.elapsedRealtime() - maxOf(receivedAt, startedAt) >= 6_000) {
                snapshot = null
                timedOut = true
            }
            context.sendBroadcast(Intent(ACTION_QUERY_A2DP_STATUS).apply {
                setPackage("com.android.bluetooth")
                putExtra(EXTRA_A2DP_ADDRESS, address)
            })
            delay(2_000)
        }
    }

    val status = snapshot
    val state = when {
        timedOut -> A2dpLockState.UNAVAILABLE
        status == null || status.requestedRate != target.rate || status.requestedBits != target.bits -> A2dpLockState.WAITING
        else -> status.state
    }
    val rates = listOf(0) + A2dpPreferences.rates
    val depths = listOf(0) + A2dpPreferences.bitDepths
    val unknown = stringResource(R.string.a2dp_unknown)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
        SmallTitle(stringResource(R.string.a2dp_current_audio))
        AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
            BasicComponent(
                title = name.ifBlank { stringResource(R.string.a2dp_connection_status) },
                summary = stringResource(state.label(target.rate)),
            )
            if (status != null && status.rate != 0) {
                val channel = when (status.channel) {
                    1 -> stringResource(R.string.a2dp_mono)
                    2 -> stringResource(R.string.a2dp_stereo)
                    else -> unknown
                }
                BasicComponent(
                    title = status.codec ?: unknown,
                    summary = listOf(
                        rateLabel(status.rate),
                        bitDepthLabel(status.bits),
                        channel,
                    ).joinToString(" · "),
                )
                val supportedRates = A2dpPreferences.rates.filter { supportsA2dpSampleRate(status.supportedRates, it) }
                BasicComponent(
                    title = stringResource(R.string.a2dp_supported_rates),
                    summary = supportedRates.map { rateLabel(it) }.joinToString(" / ").ifEmpty { unknown },
                )
                val supportedDepths = listOf(BITS_16, BITS_24, BITS_32).filter { (status.supportedBits and it) != 0 }
                BasicComponent(
                    title = stringResource(R.string.a2dp_supported_bits),
                    summary = supportedDepths.map { bitDepthLabel(it) }.joinToString(" / ").ifEmpty { unknown },
                )
            }
        }
        SmallTitle(stringResource(R.string.a2dp_settings_title))
        AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
            AppearanceDropdown(
                title = stringResource(R.string.a2dp_target_rate),
                items = rates.map { rateLabel(it) },
                selectedIndex = rates.indexOf(target.rate),
                onSelectedIndexChange = { index -> save(target.copy(rate = rates[index])) },
            )
            AppearanceDropdown(
                title = stringResource(R.string.a2dp_target_bits),
                items = depths.map { depth ->
                    if (depth == 0) stringResource(R.string.a2dp_follow_system) else bitDepthLabel(depth)
                },
                selectedIndex = depths.indexOf(target.bits),
                onSelectedIndexChange = { index -> save(target.copy(bits = depths[index])) },
            )
            if (!target.followsSystem) {
                BasicComponent(
                    title = stringResource(R.string.a2dp_apply_now),
                    insideMargin = AppearanceItemMargin,
                    enabled = service != null,
                    onClick = { save(target) },
                )
            }
            if (service == null) {
                BasicComponent(
                    title = stringResource(R.string.a2dp_sync_pending),
                )
            }
        }
    }
}

@Composable
private fun rateLabel(rate: Int): String = stringResource(
    when (rate) {
        0 -> R.string.a2dp_follow_system
        1 -> R.string.a2dp_rate_44
        RATE_48_KHZ -> R.string.a2dp_rate_48
        4 -> R.string.a2dp_rate_88
        8 -> R.string.a2dp_rate_96
        RATE_192_KHZ -> R.string.a2dp_rate_192
        else -> R.string.a2dp_unknown
    },
)

@Composable
private fun bitDepthLabel(bits: Int): String = when (bits) {
    BITS_16 -> stringResource(R.string.a2dp_bit_depth, 16)
    BITS_24 -> stringResource(R.string.a2dp_bit_depth, 24)
    BITS_32 -> stringResource(R.string.a2dp_bit_depth, 32)
    else -> stringResource(R.string.a2dp_unknown)
}

private fun A2dpLockState.label(targetRate: Int) = when (this) {
    A2dpLockState.DISCONNECTED -> R.string.a2dp_state_disconnected
    A2dpLockState.WAITING -> R.string.a2dp_state_waiting
    A2dpLockState.INACTIVE -> R.string.a2dp_state_inactive
    A2dpLockState.SHARED -> R.string.a2dp_state_shared
    A2dpLockState.SYSTEM -> R.string.a2dp_follow_system
    A2dpLockState.LOCKED -> R.string.a2dp_state_locked
    A2dpLockState.UNSUPPORTED -> R.string.a2dp_state_unsupported
    A2dpLockState.UNSUPPORTED_RATE -> if (targetRate > RATE_48_KHZ) {
        R.string.a2dp_state_unsupported_hi_res
    } else {
        R.string.a2dp_state_unsupported_rate
    }
    A2dpLockState.UNSUPPORTED_BITS -> R.string.a2dp_state_unsupported_bits
    A2dpLockState.UNSUPPORTED_COMBINATION -> R.string.a2dp_state_unsupported_combination
    A2dpLockState.APPLYING -> R.string.a2dp_state_applying
    A2dpLockState.FAILED -> R.string.a2dp_state_failed
    A2dpLockState.UNAVAILABLE -> R.string.a2dp_state_unavailable
}
