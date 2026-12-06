package moe.chenxy.oppopods.ui.components

import android.content.res.Configuration
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.pods.WearState
import moe.chenxy.oppopods.pods.WearStatus
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

@Composable
fun PodStatus(
    batteryParams: BatteryParams,
    wearStatus: WearStatus = WearStatus(),
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val dividerColor = if (isSystemInDarkTheme()) Color(0xFF333333) else Color(0xFFEEEEEE)
    val dividerHeight = if (compact) 40.dp else 56.dp

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BatteryColumn(
            label = stringResource(R.string.batt_left_pod),
            pod = batteryParams.left,
            wearState = wearStatus.left,
            modifier = Modifier.weight(1f),
            compact = compact
        )
        Box(
            modifier = Modifier
                .width(0.5.dp)
                .height(dividerHeight)
                .background(dividerColor)
        )
        BatteryColumn(
            label = stringResource(R.string.batt_right_pod),
            pod = batteryParams.right,
            wearState = wearStatus.right,
            modifier = Modifier.weight(1f),
            compact = compact
        )
        Box(
            modifier = Modifier
                .width(0.5.dp)
                .height(dividerHeight)
                .background(dividerColor)
        )
        BatteryColumn(
            label = stringResource(R.string.pod_case),
            pod = batteryParams.case,
            wearState = wearStatus.case,
            modifier = Modifier.weight(1f),
            compact = compact
        )
    }
}

@Composable
private fun BatteryColumn(
    label: String,
    pod: PodParams?,
    wearState: WearState?,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val isConnected = pod != null && pod.isConnected
    val level = pod?.battery ?: 0

    var lastKnownLevel by remember { mutableIntStateOf(100) }
    if (level > 0) {
        lastKnownLevel = level
    }

    // isConnected 且有有效电量(>0)才显示百分比；盒电量出盒后由控制器回填记忆值，
    // 无记忆(0)时仍显示 "-"，避免误显示 0%
    val displayLevel = if (isConnected && level > 0) "$level%" else "-"
    val iconLevel = if (isConnected) level else lastKnownLevel

    // Pad short labels (左/右) to match width of longest label (耳机盒) using ideographic spaces
    val paddedLabel = if (label.length < 3) label.padEnd(3, '\u3000') else label

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.Start,
            modifier = Modifier.padding(vertical = if (compact) 2.dp else 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = paddedLabel,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                WearStatusIcon(
                    wearState = wearState,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = displayLevel,
                fontSize = 13.sp,
                color = Color.Gray
            )
            Image(
                painter = themedPainterResource(
                    getBatteryIconRes(iconLevel, if (isConnected) pod?.isCharging == true else false)
                ),
                contentDescription = "$label $displayLevel",
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun WearStatusIcon(wearState: WearState?, modifier: Modifier = Modifier) {
    val imageVector = when (wearState) {
        WearState.WEARING -> AppIcons.Contacts
        WearState.REMOVED -> AppIcons.RemoveContact
        else -> null
    }

    Box(modifier = modifier.size(18.dp), contentAlignment = Alignment.Center) {
        if (imageVector == null) return@Box
        Icon(
            imageVector = imageVector,
            contentDescription = wearState?.name,
            modifier = Modifier.size(14.dp),
            tint = Color.Gray
        )
    }
}

private fun getBatteryIconRes(level: Int, isCharging: Boolean): Int {
    val index = when {
        level <= 10 -> 1
        level <= 20 -> 2
        level <= 30 -> 3
        level <= 40 -> 4
        level <= 50 -> 5
        level <= 60 -> 6
        level <= 70 -> 7
        level <= 80 -> 8
        level <= 90 -> 9
        else -> 10
    }
    return if (isCharging) {
        when (index) {
            1 -> R.drawable.charge_1
            2 -> R.drawable.charge_2
            3 -> R.drawable.charge_3
            4 -> R.drawable.charge_4
            5 -> R.drawable.charge_5
            6 -> R.drawable.charge_6
            7 -> R.drawable.charge_7
            8 -> R.drawable.charge_8
            9 -> R.drawable.charge_9
            else -> R.drawable.charge_10
        }
    } else {
        when (index) {
            1 -> R.drawable.common_1
            2 -> R.drawable.common_2
            3 -> R.drawable.common_3
            4 -> R.drawable.common_4
            5 -> R.drawable.common_5
            6 -> R.drawable.common_6
            7 -> R.drawable.common_7
            8 -> R.drawable.common_8
            9 -> R.drawable.common_9
            else -> R.drawable.common_10
        }
    }
}

/**
 * Loads a drawable resource respecting the app's theme override.
 * When the app theme differs from the system night mode, creates a configuration context
 * with the correct night mode to load the appropriate drawable variant (e.g. drawable-night-nodpi).
 */
@Composable
private fun themedPainterResource(@androidx.annotation.DrawableRes id: Int): Painter {
    val context = LocalContext.current
    val themeConfig = LocalConfiguration.current
    val sysNightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    val themeNightMode = themeConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK

    return if (sysNightMode == themeNightMode) {
        painterResource(id)
    } else {
        val themedResources = remember(context, themeNightMode) {
            context.createConfigurationContext(
                Configuration(context.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or themeNightMode
                }
            ).resources
        }
        remember(id, themeNightMode) {
            BitmapPainter(
                (themedResources.getDrawable(id, null) as BitmapDrawable).bitmap.asImageBitmap()
            )
        }
    }
}
