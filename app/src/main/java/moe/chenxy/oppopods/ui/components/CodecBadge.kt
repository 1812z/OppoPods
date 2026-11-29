package moe.chenxy.oppopods.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.bluetooth.ACTION_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.ACTION_QUERY_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.A2dpStatus
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_ADDRESS
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.MediaTransport
import moe.chenxy.oppopods.bluetooth.activeMediaTransport
import moe.chenxy.oppopods.bluetooth.leAudioRatesHz
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 当前活跃音频通道的编码名（LC3 / LHDC / LDAC / AAC / SBC …）与采样率（"48kHz"）。
 */
internal data class ActiveAudio(val codec: String, val rateLabel: String?)

/**
 * 当前活跃音频通道使用的编码与采样率，未连接或未知时返回 null。
 */
internal fun A2dpStatus.activeAudio(): ActiveAudio? {
    val le = leAudio
    fun le(): ActiveAudio? {
        val name = le?.codecName ?: return null
        return ActiveAudio(name, le.output?.rate?.let(::leRateHz)?.let(::sampleRateLabel))
    }
    fun a2dp(): ActiveAudio? {
        val name = codec ?: legacyCodecName(codecId) ?: return null
        return ActiveAudio(name, a2dpRateHz(rate)?.let(::sampleRateLabel))
    }
    return when (activeMediaTransport()) {
        MediaTransport.A2DP -> a2dp()
        MediaTransport.LE_AUDIO -> le()
        null -> if (le?.active == true) le() ?: a2dp() else a2dp() ?: le()
    }
}

// A2DP sampleRate 位掩码：bit0=44.1k … bit5=192k
private val a2dpRatesHz = listOf(44100, 48000, 88200, 96000, 176400, 192000)

private fun a2dpRateHz(mask: Int): Int? =
    a2dpRatesHz.indices.mapNotNull { i -> a2dpRatesHz[i].takeIf { mask and (1 shl i) != 0 } }.maxOrNull()

private fun leRateHz(bit: Int): Int? =
    leAudioRatesHz.getOrNull(bit.takeIf { it > 0 && it.countOneBits() == 1 }?.countTrailingZeroBits() ?: -1)

private fun sampleRateLabel(hz: Int): String {
    val kHz = hz / 1000.0
    return if (kHz % 1.0 == 0.0) "${kHz.toInt()}kHz" else "${kHz}kHz"
}

private fun legacyCodecName(codecId: String?): String? = when (codecId) {
    "legacy:1" -> "SBC"
    "legacy:2" -> "AAC"
    "legacy:3" -> "aptX"
    "legacy:4" -> "aptX HD"
    "legacy:5" -> "LDAC"
    else -> null
}

/**
 * 轮询指定设备的音频编码状态（编码 + 采样率）；address 为空时不查询。
 */
@Composable
internal fun rememberActiveAudio(address: String?): ActiveAudio? {
    val context = LocalContext.current
    val json = remember { Json { ignoreUnknownKeys = true } }
    var snapshot by remember(address) { mutableStateOf<A2dpStatus?>(null) }
    var receivedAt by remember(address) { mutableLongStateOf(0L) }
    val target = address?.takeIf { it.isNotBlank() }

    DisposableEffect(context, target) {
        if (target == null) return@DisposableEffect onDispose { }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != ACTION_A2DP_STATUS || intent.getStringExtra(EXTRA_A2DP_ADDRESS) != target) return
                val raw = intent.getStringExtra(EXTRA_A2DP_STATUS) ?: return
                val status = runCatching { json.decodeFromString<A2dpStatus>(raw) }.getOrNull() ?: return
                snapshot = status
                receivedAt = SystemClock.elapsedRealtime()
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter(ACTION_A2DP_STATUS),
            "android.permission.BLUETOOTH_PRIVILEGED", null, Context.RECEIVER_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    LaunchedEffect(context, target) {
        if (target == null) return@LaunchedEffect
        val startedAt = SystemClock.elapsedRealtime()
        while (true) {
            if (SystemClock.elapsedRealtime() - maxOf(receivedAt, startedAt) >= 6_000) snapshot = null
            context.sendBroadcast(Intent(ACTION_QUERY_A2DP_STATUS).apply {
                setPackage("com.android.bluetooth")
                putExtra(EXTRA_A2DP_ADDRESS, target)
            })
            delay(2_000)
        }
    }
    return snapshot?.activeAudio()
}

/**
 * 灰色半透明小圆角徽标容器。
 */
@Composable
private fun BadgeBox(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .background(
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                shape = RoundedCornerShape(4.dp),
            )
            .heightIn(min = 16.dp)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

private val BadgeContentColor: Color
    @Composable get() = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.7f)

/**
 * 编码名文字徽标（LC3 / LHDC / AAC / SBC …）。
 */
@Composable
internal fun CodecBadge(codec: String, modifier: Modifier = Modifier) {
    BadgeBox(modifier) {
        Text(
            text = codec,
            color = BadgeContentColor,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun HiResBadge(modifier: Modifier = Modifier) {
    BadgeBox(modifier) {
        Image(
            painter = painterResource(R.drawable.ic_hires_logo),
            contentDescription = stringResource(R.string.hi_res_audio),
            modifier = Modifier.size(width = 25.dp, height = 11.dp),
            colorFilter = ColorFilter.tint(BadgeContentColor),
        )
    }
}
