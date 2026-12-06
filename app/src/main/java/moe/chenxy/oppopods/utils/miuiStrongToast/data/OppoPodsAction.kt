package moe.chenxy.oppopods.utils.miuiStrongToast.data

object OppoPodsAction {
    const val ACTION_PODS_SPATIAL_AUDIO_CAPABILITY_CHANGED = "chen.action.oppopods.pods_spatial_audio_capability_changed"
    const val EXTRA_SUPPORTS_SPATIAL_AUDIO = "supports_spatial_audio"
    const val ACTION_PODS_UI_INIT = "chen.action.oppopods.ui_init"
    const val ACTION_PODS_UI_CLOSED = "chen.action.oppopods.ui_closed"
    const val ACTION_MODULE_BLUETOOTH_SERVICE_ALIVE = "chen.action.oppopods.module_bluetooth_service_alive"
    const val EXTRA_LE_AUDIO_ADDRESSES = "le_audio_addresses"
    const val ACTION_PODS_CONNECTED = "chen.action.oppopods.pods_connected"
    const val ACTION_PODS_CONNECTION_POPUP = "chen.action.oppopods.pods_connection_popup"
    const val EXTRA_CONNECTION_POPUP_EVENT_TIME = "connection_popup_event_time"
    const val ACTION_PODS_ARTWORK_COLOR = "chen.action.oppopods.pods_artwork_color"
    const val ACTION_PODS_DISCONNECTED = "chen.action.oppopods.pods_disconnected"
    const val ACTION_CONNECT_POD_REQUEST = "chen.action.oppopods.connect_pod_request"
    const val ACTION_DISCONNECT_POD_REQUEST = "chen.action.oppopods.disconnect_pod_request"
    const val ACTION_PODS_CONNECTION_STATE_CHANGED = "chen.action.oppopods.pods_connection_state_changed"
    const val ACTION_PODS_BATTERY_CHANGED = "chen.action.oppopods.pods_battery_changed"
    const val ACTION_PODS_WEAR_STATUS_CHANGED = "chen.action.oppopods.pods_wear_status_changed"
    const val ACTION_ANC_SELECT = "chen.action.oppopods.anc_select"
    const val ACTION_PODS_ANC_CHANGED = "chen.action.oppopods.pods_anc_select"
    const val ACTION_GET_PODS_MAC = "chen.action.oppopods.get_pods_mac"
    const val ACTION_PODS_MAC_RECEIVED = "chen.action.oppopods.get_pods_mac"
    const val ACTION_REFRESH_STATUS = "chen.action.oppopods.refresh_status"
    const val ACTION_GAME_MODE_SET = "chen.action.oppopods.game_mode_set"
    const val ACTION_PODS_GAME_MODE_CHANGED = "chen.action.oppopods.pods_game_mode_changed"
    const val ACTION_TRANSPARENCY_VOCAL_ENHANCEMENT_SET = "chen.action.oppopods.transparency_vocal_enhancement_set"
    const val ACTION_PODS_TRANSPARENCY_VOCAL_ENHANCEMENT_CHANGED = "chen.action.oppopods.pods_transparency_vocal_enhancement_changed"
    const val ACTION_SPATIAL_AUDIO_SET = "chen.action.oppopods.spatial_audio_set"
    const val ACTION_PODS_SPATIAL_AUDIO_CHANGED = "chen.action.oppopods.pods_spatial_audio_changed"
    const val ACTION_EQ_PRESET_SET = "chen.action.oppopods.eq_preset_set"
    const val ACTION_PODS_EQ_PRESET_CHANGED = "chen.action.oppopods.pods_eq_preset_changed"
    const val ACTION_EQ_PRESET_SAVE = "chen.action.oppopods.eq_preset_save"
    const val ACTION_EQ_PRESET_DELETE = "chen.action.oppopods.eq_preset_delete"
    const val ACTION_PODS_SMART_ANC_LEVEL_CHANGED = "chen.action.oppopods.pods_smart_anc_level_changed"
    const val ACTION_FIND_EARBUDS_SET = "chen.action.oppopods.find_earbuds_set"
    const val ACTION_PODS_FIND_EARBUDS_STATE = "chen.action.oppopods.pods_find_earbuds_state"
    const val ACTION_DUAL_DEVICE_CONNECTION_SET = "chen.action.oppopods.dual_device_connection_set"
    const val ACTION_PODS_DUAL_DEVICE_CONNECTION_CHANGED = "chen.action.oppopods.pods_dual_device_connection_changed"
    const val ACTION_HI_RES_SET = "chen.action.oppopods.hi_res_set"
    const val ACTION_PODS_HI_RES_CHANGED = "chen.action.oppopods.pods_hi_res_changed"
    const val ACTION_CYCLE_ANC = "chen.action.oppopods.cycle_anc"
    const val ACTION_AUTO_GAME_MODE_CHANGED = "chen.action.oppopods.auto_game_mode_changed"
    const val ACTION_RFCOMM_LOG_CONNECT = "chen.action.oppopods.rfcomm_log_connect"
    const val ACTION_RFCOMM_LOG_DISCONNECT = "chen.action.oppopods.rfcomm_log_disconnect"
    const val ACTION_RFCOMM_LOG_CLEAR = "chen.action.oppopods.rfcomm_log_clear"
    const val ACTION_RFCOMM_LOG = "chen.action.oppopods.rfcomm_log"
    const val ACTION_RFCOMM_DEBUG_SEND = "chen.action.oppopods.rfcomm_debug_send"
    // Adaptive模式开关状态变更广播，用于跨进程同步偏好设置（App → com.android.bluetooth / com.xiaomi.bluetooth）
    const val ACTION_ADAPTIVE_MODE_CHANGED = "chen.action.oppopods.adaptive_mode_changed"
    const val ACTION_CONFIG_CHANGED = "chen.action.oppopods.config_changed"
    const val EXTRA_CALIBRATION_PROFILE = "calibration_profile_json"
    const val ACTION_CALIBRATION_COMMAND = "chen.action.oppopods.calibration_command"
    const val ACTION_PODS_CALIBRATION_STATE = "chen.action.oppopods.pods_calibration_state"
    const val EXTRA_CALIBRATION_JSON = "calibration_json"
    const val EXTRA_CALIBRATION_COMMAND = "calibration_command"
    const val EXTRA_CALIBRATION_HEARD = "calibration_heard"
    const val EXTRA_CALIBRATION_LEVEL = "calibration_level"
    const val EXTRA_CALIBRATION_RELEASED = "calibration_released"
    const val EXTRA_CALIBRATION_ENABLED = "calibration_enabled"
    const val EXTRA_CALIBRATION_NAME = "calibration_name"
    const val EXTRA_CALIBRATION_PREVIEW = "calibration_preview"
    const val EXTRA_EQ_ENTRIES_JSON = "eq_entries_json"

    // ===== 手势模块（从 2.2.90 迁移）=====
    /** 手势设置页进入/退出：期间保持 RFCOMM 链路热连接，与欢律行为一致。 */
    const val ACTION_GESTURE_EDIT_ACTIVE = "chen.action.oppopods.gesture_edit_active"
    /** 原生按键表写入：UI → 蓝牙进程（socket 持有方）。 */
    const val ACTION_KEY_BINDING_SET = "chen.action.oppopods.key_binding_set"
    /** 模块日志跨进程镜像：hook 进程 → App，供手势抓包与日志导出使用。 */
    const val ACTION_MODULE_LOG = "chen.action.oppopods.module_log"
    const val ACTION_MODULE_LOG_CLEAR = "chen.action.oppopods.module_log_clear"
    /** 录入窗口开关：UI 与蓝牙进程同步（帧在蓝牙进程解析）。 */
    const val ACTION_GESTURE_CAPTURE_CHANGED = "chen.action.oppopods.gesture_capture_changed"
    const val EXTRA_GESTURE_CAPTURE_OPEN = "gesture_capture_open"
    const val EXTRA_GESTURE_CAPTURE_GESTURE = "gesture_capture_gesture"
    const val EXTRA_GESTURE_CAPTURE_SIDE = "gesture_capture_side"
    const val EXTRA_GESTURE_CAPTURE_STATE = "gesture_capture_state"
    /** 录入结果回传：蓝牙进程 → App（报告要进导出文件）。 */
    const val ACTION_GESTURE_CAPTURE_REPORT = "chen.action.oppopods.gesture_capture_report"
    const val EXTRA_GESTURE_CAPTURE_REPORT_TEXT = "gesture_capture_report_text"
    /** 抓包让路：耳机只接受一条 RFCOMM，抓包期间模块暂停自动重连。 */
    const val ACTION_GESTURE_CAPTURE_YIELD = "chen.action.oppopods.gesture_capture_yield"
    const val EXTRA_GESTURE_CAPTURE_YIELD_ACTIVE = "gesture_capture_yield_active"
    /** 欢律进程占用 RFCOMM 时发来的让路通知。 */
    const val ACTION_MELODY_YIELD = "chen.action.oppopods.melody_yield"
    /** 原生按键表(0x8108)从蓝牙进程推给 UI， Ungated 广播。 */
    const val ACTION_NATIVE_KEY_CONFIG = "chen.action.oppopods.native_key_config"
    /** 按键表查询：UI 进程 → 蓝牙进程，进入手势页时立即向耳机发 0x0108。
     *  UI 进程内没有 RFCOMM socket，直接调 queryKeyConfig() 静默失效（真机 23:21-23:24 抓帧证实）。 */
    const val ACTION_KEY_CONFIG_QUERY = "chen.action.oppopods.key_config_query"
    /** 手势动作：游戏模式状态在 App 进程，改由 App 执行。 */
    const val ACTION_GESTURE_TOGGLE_GAME_MODE = "chen.action.oppopods.gesture_toggle_game_mode"
    /** 手势配置变更：App → hook 进程，无需等下次连接即重读。 */
    const val ACTION_GESTURE_CONFIG_CHANGED = "chen.action.oppopods.gesture_config_changed"
    /** 通话状态：用于选择「通话状态」列的手势绑定。 */
    const val ACTION_GESTURE_CALL_STATE_CHANGED = "chen.action.oppopods.gesture_call_state_changed"
}
