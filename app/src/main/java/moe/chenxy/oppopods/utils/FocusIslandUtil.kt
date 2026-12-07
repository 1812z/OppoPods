package moe.chenxy.oppopods.utils

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import com.xzakota.hyper.notification.focus.FocusNotification
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.PodImageLoader
import moe.chenxy.oppopods.artwork.PodImagePrefs
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.hook.Log
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams

@SuppressLint("WrongConstant")
object FocusIslandUtil {
    private const val TAG = "OppoPods-FocusIsland"
    private const val CHANNEL_ID = "oppopods_focus_island"
    private const val CHANNEL_NAME = "OppoPods Battery"
    private const val NOTIFICATION_ID = 10086
    private const val ISLAND_TIMEOUT_SECONDS = 3
    private const val DISMISS_DELAY_MS = 4000L
    private const val MODULE_PACKAGE = "moe.chenxy.oppopods"
    private const val IOS_CHARGING_GREEN = "#34C759"
    private const val PROGRESS_TRACK_LIGHT = "#1A000000"
    private const val PROGRESS_TRACK_DARK = "#29FFFFFF"
    private const val RING_ICON_DP = 24f
    private const val RING_ICON_CONTENT_RATIO = 0.72f

    fun showBatteryIsland(
        context: Context,
        prefs: SharedPreferences,
        batteryParams: BatteryParams,
        address: String,
        deviceName: String? = null,
    ): Boolean {
        try {
            val leftConnected = batteryParams.left?.isConnected == true
            val rightConnected = batteryParams.right?.isConnected == true

            // Need at least one ear connected
            if (!leftConnected && !rightConnected) return false

            val leftText = if (leftConnected) "${batteryParams.left!!.battery}" else "-"
            val rightText = if (rightConnected) "${batteryParams.right!!.battery}" else "-"

            val leftBitmap = PodImageLoader.loadIslandLeftBitmap(context, prefs, address)
            val rightBitmap = PodImageLoader.loadIslandRightBitmap(context, prefs, address)

            if (leftBitmap == null || rightBitmap == null) {
                Log.e(TAG, "Failed to decode earphone icon bitmaps")
                return false
            }

            // 使用 createWithBitmap 直接嵌入图片数据，SystemUI 无需再访问模块资源
            val leftIcon = Icon.createWithBitmap(leftBitmap)
            val rightIcon = Icon.createWithBitmap(rightBitmap)

            // 岛可展开：额外带上焦点通知展开态需要的头像、标题与进度按钮数据
            val expandable = ConfigManager.current().islandExpandable
            val caseBitmap = if (expandable) PodImageLoader.loadBoxBitmap(context, prefs, address) else null
            val caseIcon = caseBitmap?.let { Icon.createWithBitmap(it) }
            // 进度按钮图标：原图是竖长产品图，直接塞进圆形进度环会压到环上，按比例缩放后居中留白
            val density = context.resources.displayMetrics.density
            val leftActionIcon = if (expandable) {
                Icon.createWithBitmap(fitRingBitmap(leftBitmap, density))
            } else null
            val rightActionIcon = if (expandable) {
                Icon.createWithBitmap(fitRingBitmap(rightBitmap, density))
            } else null
            val caseActionIcon = caseBitmap?.let { Icon.createWithBitmap(fitRingBitmap(it, density)) }
            val leftProgress = batteryParams.left
                ?.takeIf { it.isConnected }
                ?.battery
                ?.coerceIn(0, 100)
                ?: 0
            val rightProgress = batteryParams.right
                ?.takeIf { it.isConnected }
                ?.battery
                ?.coerceIn(0, 100)
                ?: 0
            val caseConnected = batteryParams.case?.isConnected == true
            val caseProgress = batteryParams.case
                ?.takeIf { it.isConnected }
                ?.battery
                ?.coerceIn(0, 100)
                ?: 0
            val moduleContext = runCatching {
                context.createPackageContext(MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
            }.getOrNull()
            val expandedTitle = moduleContext?.getString(R.string.island_expanded_title).orEmpty()
            // 展开态标题下方的耳机名称：优先用广播带过来的系统蓝牙名称，回退到模块里保存的名称
            val expandedContent = deviceName
                ?.takeIf { it.isNotBlank() }
                ?: PodImagePrefs.find(prefs, address)?.name?.takeIf { it.isNotBlank() }
                ?: "OppoPods"

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setAllowBubbles(true)
                }
            )

            val contentParts = mutableListOf<String>()
            if (leftConnected) contentParts.add("L: ${batteryParams.left!!.battery}%")
            if (rightConnected) contentParts.add("R: ${batteryParams.right!!.battery}%")
            val contentText = contentParts.joinToString("  ")

            val extras = FocusNotification.buildV3 {
                val picLeft = createPicture("key_pic_left", leftIcon)
                val picRight = createPicture("key_pic_right", rightIcon)

                enableFloat = true
                ticker = "OppoPods"
                tickerPic = picLeft

                isShowNotification = false
                island {
                    islandProperty = 1
                    bigIslandArea {
                        imageTextInfoLeft {
                            type = 1
                            picInfo {
                                type = 1
                                pic = picLeft
                            }
                            textInfo {
                                title = leftText
                                content = "%"
                            }
                        }
                        imageTextInfoRight {
                            type = 2
                            picInfo {
                                type = 1
                                pic = picRight
                            }
                            textInfo {
                                title = rightText
                                content = "%"
                            }
                        }
                    }
                    shareData {
                        title = "OppoPods"
                        content = contentText
                        shareContent = contentText
                    }
                }

                // 展开态使用焦点通知组件：bigIslandArea 只负责摘要态，展开后由 chatInfo + actions 呈现
                if (expandable) {
                    islandFirstFloat = false
                    val profilePic = caseIcon
                        ?.let { createPicture("key_pic_case", it) }
                        ?: picLeft
                    val picLeftAction = leftActionIcon?.let { createPicture("key_pic_left_action", it) }
                    val picRightAction = rightActionIcon?.let { createPicture("key_pic_right_action", it) }
                    val picCaseAction = caseActionIcon?.let { createPicture("key_pic_case_action", it) }
                    chatInfo {
                        picProfile = profilePic
                        picProfileDark = profilePic
                        title = expandedTitle
                        content = expandedContent
                    }
                    actions {
                        // 读不到充电盒（未连接/无电量）时不显示耳机仓那一环
                        if (caseConnected) {
                            picCaseAction?.let { ringPic ->
                                addActionInfo {
                                    type = 1
                                    actionIcon = ringPic
                                    actionIconDark = ringPic
                                    progressInfo {
                                        progress = caseProgress
                                        colorProgress = IOS_CHARGING_GREEN
                                    }
                                }
                            }
                        }
                        addActionInfo {
                            type = 1
                            actionIcon = picLeftAction ?: picLeft
                            actionIconDark = picLeftAction ?: picLeft
                            progressInfo {
                                progress = leftProgress
                                colorProgress = IOS_CHARGING_GREEN
                            }
                        }
                        addActionInfo {
                            type = 1
                            actionIcon = picRightAction ?: picRight
                            actionIconDark = picRightAction ?: picRight
                            progressInfo {
                                progress = rightProgress
                                colorProgress = IOS_CHARGING_GREEN
                            }
                        }
                    }
                }
            } ?: return false
            // focus-api 1.4 未暴露文档中的进度按钮字段，补到最终 JSON，
            // 避免系统按默认动画/颜色渲染成红色。
            if (expandable) setStaticProgressOptions(extras)

            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("OppoPods")
                .setContentText(contentText)
                .setTicker("OppoPods")
                .addExtras(extras)
                .build()

            nm.notify(NOTIFICATION_ID, notification)

            Handler(Looper.getMainLooper()).postDelayed({
                try { nm.cancel(NOTIFICATION_ID) } catch (_: Exception) {}
            }, DISMISS_DELAY_MS)

            Log.d(TAG, "Focus Island shown: L=$leftText% R=$rightText% expandable=$expandable")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show Focus Island", e)
            return false
        }
    }

    /**
     * 把竖长的产品图缩进正方形画布并居中留白，避免图标铺满圆形进度环、压到圆环描边上。
     */
    private fun fitRingBitmap(source: Bitmap, density: Float): Bitmap {
        val size = (RING_ICON_DP * density).toInt().coerceAtLeast(24)
        val content = (size * RING_ICON_CONTENT_RATIO).toInt().coerceAtLeast(1)
        val scale = minOf(content.toFloat() / source.width, content.toFloat() / source.height)
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val left = (size - width) / 2
        val top = (size - height) / 2
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(
            source,
            null,
            Rect(left, top, left + width, top + height),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true },
        )
        return out
    }

    private fun setStaticProgressOptions(extras: android.os.Bundle) {
        runCatching {
            // actions 数组独立序列化在 Bundle 的 miui.focus.actions 中
            val actionsStr = extras.getString("miui.focus.actions")
            if (actionsStr != null) {
                val actions = org.json.JSONArray(actionsStr)
                for (index in 0 until actions.length()) {
                    val action = actions.optJSONObject(index) ?: continue
                    val progressInfo = action.optJSONObject("progressInfo") ?: continue
                    progressInfo.put("colorProgress", IOS_CHARGING_GREEN)
                    progressInfo.put("colorProgressDark", IOS_CHARGING_GREEN)
                    progressInfo.put("colorProgressEnd", PROGRESS_TRACK_LIGHT)
                    progressInfo.put("colorProgressEndDark", PROGRESS_TRACK_DARK)
                    progressInfo.put("isCCW", true)
                    progressInfo.put("isAutoProgress", false)
                }
                extras.putString("miui.focus.actions", actions.toString())
                return
            }

            val root = org.json.JSONObject(extras.getString("miui.focus.param") ?: return)
            val param = root.optJSONObject("param_v2") ?: return
            val actions = param.optJSONArray("actions") ?: return
            for (index in 0 until actions.length()) {
                val action = actions.optJSONObject(index) ?: continue
                val progressInfo = action.optJSONObject("progressInfo") ?: continue
                progressInfo.put("colorProgress", IOS_CHARGING_GREEN)
                progressInfo.put("colorProgressDark", IOS_CHARGING_GREEN)
                progressInfo.put("colorProgressEnd", PROGRESS_TRACK_LIGHT)
                progressInfo.put("colorProgressEndDark", PROGRESS_TRACK_DARK)
                progressInfo.put("isCCW", true)
                progressInfo.put("isAutoProgress", false)
            }
            extras.putString("miui.focus.param", root.toString())
        }.onFailure { Log.w(TAG, "Failed to configure progress button JSON", it) }
    }
}