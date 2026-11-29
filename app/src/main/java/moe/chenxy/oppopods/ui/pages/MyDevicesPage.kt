package moe.chenxy.oppopods.ui.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.ui.rememberArtworkPainter
import moe.chenxy.oppopods.ui.components.AppearanceButton
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.CodecBadge
import moe.chenxy.oppopods.ui.components.rememberActiveCodec
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val grayscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
internal fun MyDevicesPage(
    modifier: Modifier,
    devices: List<EarphonePref>,
    bluetoothEnabled: Boolean,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    connectedAddress: String,
    connectingAddress: String?,
    battery: BatteryParams,
    contentPadding: PaddingValues,
    bottomContentPadding: Dp,
    onOpenDevice: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: (String) -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = bottomContentPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!hasPermission) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.bt_permission_required))
                    AppearanceButton(stringResource(R.string.grant_permission), onRequestPermission)
                }
            }
        } else if (devices.isEmpty()) {
            item {
                Text(
                    text = stringResource(
                        if (bluetoothEnabled) R.string.my_devices_empty else R.string.bluetooth_disabled
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        items(devices, key = { it.address }) { device ->
            val connected = device.address.equals(connectedAddress, ignoreCase = true)
            val connecting = device.address.equals(connectingAddress, ignoreCase = true)
            val activeCodec = rememberActiveCodec(connectedAddress.takeIf { connected && hasPermission })
            AppearanceCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 96.dp)
                            .clickable(enabled = connected, role = Role.Button, onClick = onOpenDevice)
                            .alpha(if (connected) 1f else 0.55f)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = rememberArtworkPainter(device.boxImagePath, R.drawable.img_box, sampleSize = 4),
                            contentDescription = null,
                            modifier = Modifier.size(60.dp),
                            contentScale = ContentScale.Fit,
                            colorFilter = if (connected) null else grayscale,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = device.name.ifBlank { stringResource(R.string.unknown_device) },
                                    modifier = Modifier.weight(1f, fill = false),
                                    color = MiuixTheme.colorScheme.onSurface,
                                    style = MiuixTheme.textStyles.headline1,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                activeCodec?.let { CodecBadge(it) }
                            }
                            if (connected) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    DeviceBattery(R.string.batt_left_pod, battery.left)
                                    DeviceBattery(R.string.batt_right_pod, battery.right)
                                    DeviceBattery(R.string.pod_case, battery.case)
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.earphone_disconnected),
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    style = MiuixTheme.textStyles.body2,
                                )
                            }
                        }
                    }
                    if (connecting) {
                        InfiniteProgressIndicator(size = 24.dp)
                    } else {
                        val enabled = hasPermission && bluetoothEnabled && connectingAddress == null
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .clickable(enabled = enabled, role = Role.Button) {
                                    if (connected) onDisconnect(device.address) else onConnect(device.address)
                                }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(
                                    if (connected) R.string.earphone_disconnect else R.string.connect
                                ),
                                color = if (enabled) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                style = MiuixTheme.textStyles.button,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceBattery(label: Int, pod: PodParams?) {
    Column {
        Text(
            text = stringResource(label),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2,
        )
        Text(
            text = pod?.battery?.takeIf { it in 0..100 && (pod.isConnected || (label == R.string.pod_case && it > 0)) }?.let {
                stringResource(R.string.earphone_battery_percentage, it)
            } ?: stringResource(R.string.earphone_battery_unknown),
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.body2,
        )
    }
}
