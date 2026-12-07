package moe.chenxy.oppopods.hook

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Looper
import com.xzakota.hyper.notification.focus.FocusNotification
import moe.chenxy.oppopods.utils.FocusIslandUtil
import moe.chenxy.oppopods.artwork.PodImageLoader
import moe.chenxy.oppopods.utils.SystemApisUtils
import moe.chenxy.oppopods.utils.SystemApisUtils.cancelAsUser
import moe.chenxy.oppopods.utils.SystemApisUtils.notifyAsUser
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.pods.RfcommController
import moe.chenxy.oppopods.pods.detectDeviceCapabilities
import moe.chenxy.oppopods.utils.miuiStrongToast.MiuiStrongToastUtil

@SuppressLint("MissingPermission")
object MiBluetoothToastHook : HookContext() {

    // ANC 模式本地缓存，用于循环切换和状态同步（1=关 2=降噪 3=通透 4=自适应）
    // 通过接收 ACTION_PODS_ANC_CHANGED 广播与 RfcommController 保持同步
    private var localAncMode = 1
    private var notificationReceiverRegistered = false
    private var lastOfficialIslandShape: Triple<Boolean, Boolean, Boolean>? = null

    override fun onHook() {

        // 焦点通知总开关：关闭后不再创建/刷新通知，并撤掉已显示的通知
        if (!ConfigManager.focusNotification()) {
            Log.d("OppoPods", "focus notification disabled, skip MiBluetoothToastHook")
            return
        }

        fun deleteIntent(context: Context, bluetoothDevice: BluetoothDevice): PendingIntent? {
            val intent = Intent("com.android.bluetooth.headset.notification.cancle")
            intent.putExtra("android.bluetooth.device.extra.DEVICE", bluetoothDevice)
            return PendingIntent.getBroadcast(context, 0, intent, 201326592)
        }

        @SuppressLint("WrongConstant")
        fun createPodsNotification(
            bluetoothDevice: BluetoothDevice,
            context: Context,
            batteryParams: BatteryParams,
            showQuickActions: Boolean,
        ) {
            val miheadset_notification_Box = context.resources.getIdentifier("miheadset_notification_Box", "string", "com.xiaomi.bluetooth")
            val miheadset_notification_LeftEar = context.resources.getIdentifier("miheadset_notification_LeftEar", "string", "com.xiaomi.bluetooth")
            val miheadset_notification_RightEar = context.resources.getIdentifier("miheadset_notification_RightEar", "string", "com.xiaomi.bluetooth")
            val miheadset_notification_Disconnect = context.resources.getIdentifier("miheadset_notification_Disconnect", "string", "com.xiaomi.bluetooth")
            val system_notification_accent_color = context.resources.getIdentifier("system_notification_accent_color", "color", "android")
            try {
                val address: String = bluetoothDevice.address
                var alias: String? = bluetoothDevice.alias
                if (alias?.isEmpty() == true) {
                    alias = bluetoothDevice.name
                }

                val caseBattStr = if (batteryParams.case != null && batteryParams.case!!.isConnected)
                    "${context.resources.getString(miheadset_notification_Box)}${batteryParams.case!!.battery}%" +
                            "${if (batteryParams.case!!.isCharging) "⚡ " else " "}\n"
                else ""
                val leftEar = if (batteryParams.left != null && batteryParams.left!!.isConnected)
                    "${context.resources.getString(miheadset_notification_LeftEar)}${batteryParams.left!!.battery}%" +
                        (if (batteryParams.left!!.isCharging) "⚡" else "")
                else ""
                val leftToRight = if (batteryParams.left?.isConnected == true && batteryParams.right?.isConnected == true) " " else ""
                val rightEar = if (batteryParams.right != null && batteryParams.right!!.isConnected)
                    "$leftToRight${context.resources.getString(miheadset_notification_RightEar)}${batteryParams.right!!.battery}%" +
                        (if (batteryParams.right!!.isCharging) "⚡ " else " ")
                else ""

                val contentText: String = caseBattStr + leftEar + rightEar
                val notificationManager = context.getSystemService("notification") as NotificationManager
                notificationManager.createNotificationChannel(
                    NotificationChannel(
                        "BTHeadset$address",
                        alias,
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        setSound(null, null)
                        setAllowBubbles(true)
                    }
                )
                val bundle = Bundle()
                bundle.putParcelable("Device", bluetoothDevice)
                val disconnectIntent = Intent("com.android.bluetooth.headset.notification").apply {
                    putExtra("btData", bundle)
                    putExtra("disconnect", "1")
                    setIdentifier("BTHeadset$address")
                }
                val moduleContext = context.createPackageContext(
                    "moe.chenxy.oppopods", Context.CONTEXT_IGNORE_SECURITY
                )
                val headsetBitmap = PodImageLoader.loadBoxBitmap(context, prefs, address)
                    ?: BitmapFactory.decodeResource(moduleContext.resources, R.drawable.img_box)
                if (headsetBitmap == null) {
                    Log.e("OppoPods", "createPodsNotification: headset bitmap null")
                    return
                }
                val headsetIcon = Icon.createWithBitmap(headsetBitmap)
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    0,
                    Intent("chen.action.oppopods.show_pods_ui").apply {
                        setClassName("moe.chenxy.oppopods", "moe.chenxy.oppopods.PopupActivity")
                        putExtra("android.bluetooth.device.extra.DEVICE", bluetoothDevice)
                        putExtra("bluetoothaddress", bluetoothDevice.address)
                        putExtra("device_name", alias)
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val focusExtras = FocusNotification.buildV3 {
                    val logo = createPicture("key_headset", headsetIcon)
                    enableFloat = true
                    ticker = alias ?: ""
                    updatable = true
//                    tickerPic = logo

                    iconTextInfo {
                        animIconInfo{
                            type = 0
                            src = logo
                        }
                        title = alias ?: ""
                        content = contentText
                    }

                    island {
                        islandProperty = 1
                        bigIslandArea {
                            imageTextInfoLeft {
                                type = 1
                                picInfo {
                                    type = 1
                                    pic = logo
                                }
                            }
                            imageTextInfoRight {
                                type = 2
                                textInfo {
                                    title = alias ?: ""
                                    content = contentText
                                }
                            }
                        }
                    }


                    if (showQuickActions) {
                        val ancCycleIntent = Intent(OppoPodsAction.ACTION_CYCLE_ANC).apply {
                            setPackage("com.android.bluetooth")
                            setIdentifier("BTHeadset$address")
                            putExtra("device_name", alias ?: bluetoothDevice.name ?: "")
                        }
                        textButton {
                            addActionInfo {
                                val ancLabel = moduleContext.getString(R.string.cycle_anc)
                                val ancAction = Notification.Action.Builder(
                                    Icon.createWithResource(context, android.R.drawable.ic_lock_silent_mode),
                                    ancLabel,
                                    PendingIntent.getBroadcast(context, 1, ancCycleIntent, 201326592)
                                ).build()
                                action = createAction("key_anc_cycle", ancAction)
                                actionTitle = ancLabel
                            }
                            addActionInfo {
                                val disconnectLabel = moduleContext.getString(R.string.notification_btn_disconnect)
                                val disconnectAction = Notification.Action.Builder(
                                    Icon.createWithResource(context, android.R.drawable.ic_delete),
                                    disconnectLabel,
                                    PendingIntent.getBroadcast(context, 2, disconnectIntent, 201326592)
                                ).build()
                                action = createAction("key_disconnect", disconnectAction)
                                actionTitle = disconnectLabel
                            }
                        }
                    }
                }
                // AOD 息屏显示：左右耳电量拼合后注入 aodTitle
                if (focusExtras != null) {
                    val aodParts = mutableListOf<String>()
                    if (batteryParams.left?.isConnected == true)
                        aodParts.add("L ${batteryParams.left!!.battery}%")
                    if (batteryParams.right?.isConnected == true)
                        aodParts.add("R ${batteryParams.right!!.battery}%")
                    val aodTitle = aodParts.joinToString(" | ")
                    try {
                        val json = org.json.JSONObject(focusExtras.getString("miui.focus.param") ?: "{}")
                        val pv2 = json.optJSONObject("param_v2") ?: org.json.JSONObject()
                        pv2.put("aodTitle", aodTitle)
                        pv2.put("aodPic", "key_headset")
                        json.put("param_v2", pv2)
                        focusExtras.putString("miui.focus.param", json.toString())
                    } catch (_: Exception) {}
                }
                notificationManager.notifyAsUser(
                    "BTHeadset$address",
                    10003,
                    Notification.Builder(context, "BTHeadset$address")
                        .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                        .setWhen(0L)
                        .setTicker(alias)
                        .setDefaults(-1)
                        .setContentTitle(alias)
                        .setContentText(contentText)
                        .setContentIntent(pendingIntent)
                        .setDeleteIntent(deleteIntent(context, bluetoothDevice))
                        .setColor(context.getColor(system_notification_accent_color))
                        .apply {
                            if (showQuickActions) {
                                addAction(Notification.Action(
                                    285737079,
                                    context.resources.getString(miheadset_notification_Disconnect),
                                    PendingIntent.getBroadcast(context, 0, disconnectIntent, 201326592),
                                ))
                            }
                            focusExtras?.let { addExtras(it) }
                        }
                        .setVisibility(Notification.VISIBILITY_PUBLIC)
                        .build(),
                    SystemApisUtils.getUserAllUserHandle()
                )
            } catch (e: Exception) {
                Log.e("OppoPods", "Failed to create Pod Notification", e)
            }
        }

        fun cancelNotification(bluetoothDevice: BluetoothDevice, context: Context) {
            try {
                val address = bluetoothDevice.address
                if (address.isNotEmpty()) {
                    val notificationManager = context.getSystemService("notification") as NotificationManager
                    notificationManager.cancelAsUser("BTHeadset$address", 10003, SystemApisUtils.getUserAllUserHandle())
                }
            } catch (e: Exception) {
                Log.e("OppoPods", "Failed to cancel Pod Notification!", e)
            }
        }


        fun registerNotificationReceiver(context: Context) {
            if (notificationReceiverRegistered) return
            var lastNotification: Pair<BluetoothDevice, BatteryParams>? = null
            var lastQuickActions = ConfigManager.current().focusNotificationQuickActions
            val broadcastReceiver = object : BroadcastReceiver() {
                        override fun onReceive(p0: Context?, p1: Intent?) {
                            if (p1?.action == "chen.action.oppopods.sendstrongtoast") {
                                val batteryParams = p1.getParcelableExtra("batteryParams", BatteryParams::class.java)!!
                                when (ConfigManager.islandMode()) {
                                    ConfigManager.ISLAND_MODE_MODULE -> {
                                        val address = p1.getStringExtra("address").orEmpty()
                                        FocusIslandUtil.showBatteryIsland(
                                            context = context,
                                            prefs = prefs,
                                            batteryParams = batteryParams,
                                            address = address,
                                            deviceName = p1.getStringExtra("device_name"),
                                        )
                                    }
                                    ConfigManager.ISLAND_MODE_OFFICIAL -> {
                                        MiuiStrongToastUtil.showOfficialConnectToast(context, batteryParams)
                                        lastOfficialIslandShape = batteryShape(batteryParams)
                                    }
                                }
                            } else if (p1?.action == "chen.action.oppopods.updatepodsnotification") {
                                val batteryParams = p1.getParcelableExtra<BatteryParams>("batteryParams", BatteryParams::class.java)
                                val device = p1.getParcelableExtra("device", BluetoothDevice::class.java)
                                val config = ConfigManager.current()
                                if (!config.focusNotification) {
                                    device?.let { cancelNotification(it, context) }
                                    lastNotification = null
                                    return
                                }
                                if (device == null || batteryParams == null) return
                                if (config.islandMode == ConfigManager.ISLAND_MODE_OFFICIAL) {
                                    val shape = batteryShape(batteryParams)
                                    if (lastOfficialIslandShape == null || shape != lastOfficialIslandShape) {
                                        MiuiStrongToastUtil.showOfficialConnectToast(context, batteryParams)
                                    }
                                    lastOfficialIslandShape = shape
                                }
                                lastNotification = device to batteryParams
                                lastQuickActions = config.focusNotificationQuickActions
                                createPodsNotification(device, context, batteryParams, lastQuickActions)
                            } else if (p1?.action == OppoPodsAction.ACTION_CONFIG_CHANGED) {
                                val config = ConfigManager.refreshFromPrefs(prefs)
                                if (config.focusNotification && lastQuickActions != config.focusNotificationQuickActions) {
                                    lastQuickActions = config.focusNotificationQuickActions
                                    lastNotification?.let { (device, batteryParams) ->
                                        createPodsNotification(device, context, batteryParams, lastQuickActions)
                                    }
                                }
                            } else if (p1?.action == "chen.action.oppopods.cancelpodsnotification") {
                                val device = p1.getParcelableExtra("device", BluetoothDevice::class.java) as BluetoothDevice
                                cancelNotification(device, context)
                                if (lastNotification?.first == device) lastNotification = null
                                MiuiStrongToastUtil.hideOfficialToast(context)
                                lastOfficialIslandShape = null
                            } else if (p1?.action == OppoPodsAction.ACTION_PODS_ANC_CHANGED) {
                                // 同步耳机实际 ANC 状态到本地缓存，确保下次循环切换时状态准确
                                localAncMode = p1.getIntExtra("status", 1)
                            } else if (p1?.action == OppoPodsAction.ACTION_CYCLE_ANC) {
                                val snapshot = runCatching { RfcommController.currentStatusSnapshot() }.getOrNull()
                                val capabilities = detectDeviceCapabilities(
                                    context = p0,
                                    deviceName = snapshot?.deviceName
                                        ?: p1.getStringExtra("device_name").orEmpty(),
                                    productId = snapshot?.productId,
                                )
                                val cycle = if (capabilities.adaptiveSupported) {
                                    listOf(2, 4, 3, 1)
                                } else {
                                    listOf(2, 3, 1)
                                }
                                val currentIndex = cycle.indexOf(if (localAncMode in 5..8) 2 else localAncMode)
                                localAncMode = cycle[(currentIndex + 1).floorMod(cycle.size)]
                                Intent(OppoPodsAction.ACTION_ANC_SELECT).apply {
                                    putExtra("status", localAncMode)
                                    addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                                    p0?.sendBroadcast(this)
                                }
                            }
                        }
                    }

            val intentFilter = IntentFilter("chen.action.oppopods.sendstrongtoast")
            intentFilter.addAction("chen.action.oppopods.updatepodsnotification")
            intentFilter.addAction("chen.action.oppopods.cancelpodsnotification")
            intentFilter.addAction(OppoPodsAction.ACTION_CONFIG_CHANGED)
            intentFilter.addAction(OppoPodsAction.ACTION_CYCLE_ANC)
            intentFilter.addAction(OppoPodsAction.ACTION_PODS_CONNECTED)
            intentFilter.addAction(OppoPodsAction.ACTION_PODS_DISCONNECTED)
            intentFilter.addAction(OppoPodsAction.ACTION_PODS_ANC_CHANGED)
            context.registerReceiver(broadcastReceiver, intentFilter, Context.RECEIVER_EXPORTED)
            notificationReceiverRegistered = true
            context.sendBroadcast(Intent(OppoPodsAction.ACTION_REFRESH_STATUS).apply {
                setPackage("com.android.bluetooth")
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            })
        }

        fun hookNotificationConstructor(vararg parameterTypes: Class<*>) {
            runCatching {
                hookConstructorAfter(
                    findConstructor(
                        "com.android.bluetooth.ble.app.MiuiBluetoothNotification",
                        *parameterTypes,
                    )
                ) {
                    val context = args.filterIsInstance<Context>().firstOrNull()
                        ?: runCatching { getObjectField(instance, "mContext") as? Context }.getOrNull()
                        ?: return@hookConstructorAfter
                    registerNotificationReceiver(context)
                }
            }.onFailure {
                Log.d("OppoPods", "MiuiBluetoothNotification constructor unavailable: ${parameterTypes.joinToString { type -> type.name }}")
            }
        }

        hookNotificationConstructor(Context::class.java, Looper::class.java)
        runCatching {
            hookNotificationConstructor(
                Looper::class.java,
                findClass("com.android.bluetooth.ble.app.headset.BluetoothHeadsetService"),
            )
        }
    }

    private fun Int.floorMod(divisor: Int): Int = ((this % divisor) + divisor) % divisor

    private fun batteryShape(battery: BatteryParams): Triple<Boolean, Boolean, Boolean> = Triple(
        battery.left?.isConnected == true,
        battery.right?.isConnected == true,
        battery.case?.isConnected == true,
    )
}
