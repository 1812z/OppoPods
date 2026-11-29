package moe.chenxy.oppopods.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.bluetooth.ACTION_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.ACTION_QUERY_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.A2dpStatus
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_ADDRESS
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.MediaTransport
import moe.chenxy.oppopods.bluetooth.activeMediaTransport
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 当前活跃音频通道使用的编码名（LC3 / LHDC / LDAC / AAC / SBC …），未连接或未知时返回 null。
 */
internal fun A2dpStatus.currentCodecName(): String? = when (activeMediaTransport()) {
    MediaTransport.A2DP -> codec ?: legacyCodecName(codecId)
    MediaTransport.LE_AUDIO -> leAudio?.codecName
    null -> leAudio?.takeIf { it.active }?.codecName ?: codec ?: legacyCodecName(codecId)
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
 * 轮询指定设备的音频编码状态；address 为空时不查询。
 */
@Composable
internal fun rememberActiveCodec(address: String?): String? {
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
    return snapshot?.currentCodecName()
}

/**
 * 灰色半透明小圆角徽标。
 */
@Composable
internal fun CodecBadge(codec: String, modifier: Modifier = Modifier) {
    Text(
        text = codec,
        modifier = modifier
            .background(
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                shape = RoundedCornerShape(4.dp),
            )
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        fontSize = 10.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
