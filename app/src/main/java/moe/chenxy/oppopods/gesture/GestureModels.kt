package moe.chenxy.oppopods.gesture

import kotlinx.serialization.Serializable

/** Which earbud a gesture belongs to. HeyMelody configures the two sides independently. */
enum class GestureSide(val value: String) {
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromValue(value: String?): GestureSide =
            entries.firstOrNull { it.value == value } ?: RIGHT
    }
}

/** Whether the binding applies during a call (通话状态) or for media playback (非通话状态). */
enum class GestureState(val value: String) {
    MEDIA("media"),
    CALL("call");

    companion object {
        fun fromValue(value: String?): GestureState =
            entries.firstOrNull { it.value == value } ?: MEDIA
    }
}

/**
 * Touch gestures exposed by Enco Air4 Pro. [superLong] is the "超长按" hold that the HeyMelody app
 * gates behind a separate switch; when it is off, holding the bud only toggles noise control.
 *
 * The Air4 Pro does **not** send a distinct frame for single and double tap: both arrive as the same
 * `01/01` touch report (confirmed by a guided recording run, seven 单击 presses and seven 双击
 * presses all producing byte-identical frames). [SINGLE_TAP] therefore has no protocol evidence of
 * its own; keep it in the list because HeyMelody offers it, but treat any 单击 binding as
 * 待实测验证.
 */
enum class GestureType(val value: String, val order: Int) {
    SINGLE_TAP("single_tap", 0),
    DOUBLE_TAP("double_tap", 1),
    TRIPLE_TAP("triple_tap", 2),
    LONG_PRESS("long_press", 3),
    SUPER_LONG_PRESS("super_long_press", 4);

    /** True when this row is confirmed by captured frames. */
    val protocolConfirmed: Boolean
        get() = this != SINGLE_TAP

    companion object {
        fun fromValue(value: String?): GestureType? = entries.firstOrNull { it.value == value }

        /** Row order used by the HeyMelody gesture page: single → double → triple → long → super long. */
        val displayOrder: List<GestureType> get() = entries.sortedBy { it.order }
    }
}

/**
 * Functions that can be bound to a gesture. The set is the union of what OPPO documents for
 * Enco Air4 Pro (media keys, ANC/transparency toggle, volume keys, voice assistant, game mode,
 * photography assist) and the call actions that only make sense in the call state.
 *
 * [mediaOnly] / [callOnly] are used by the picker to hide impossible combinations — OPPO keeps the
 * two states separate in HeyMelody for the same reason.
 */
enum class GestureFunction(
    val value: String,
    val mediaOnly: Boolean = false,
    val callOnly: Boolean = false,
    /** Officially this function is only offered on one gesture (OPPO: 拍照辅助 = 双击专属). */
    val doubleTapOnly: Boolean = false,
) {
    NONE("none"),
    PLAY_PAUSE("play_pause", mediaOnly = true),
    PREVIOUS_TRACK("previous_track", mediaOnly = true),
    NEXT_TRACK("next_track", mediaOnly = true),
    ANC_TOGGLE("anc_toggle"),
    VOLUME_UP("volume_up"),
    VOLUME_DOWN("volume_down"),
    VOICE_ASSISTANT("voice_assistant"),
    GAME_MODE("game_mode", mediaOnly = true),
    PHOTO_ASSIST("photo_assist", mediaOnly = true, doubleTapOnly = true),
    ANSWER_CALL("answer_call", callOnly = true),
    HANG_UP_CALL("hang_up_call", callOnly = true),
    REJECT_CALL("reject_call", callOnly = true);

    fun availableIn(state: GestureState): Boolean = when (state) {
        GestureState.MEDIA -> !callOnly
        GestureState.CALL -> !mediaOnly
    };

    /** Official availability: state gate + gesture gate (拍照辅助只在双击出现，与官方一致). */
    fun availableFor(state: GestureState, gesture: GestureType): Boolean =
        availableIn(state) && !(doubleTapOnly && gesture != GestureType.DOUBLE_TAP);

    companion object {
        fun fromValue(value: String?): GestureFunction =
            entries.firstOrNull { it.value == value } ?: NONE

        fun optionsFor(state: GestureState): List<GestureFunction> =
            entries.filter { it.availableIn(state) }.sortedBy { it.ordinal }
    }
}

/** One persisted row: "right / media / double tap → next track". */
@Serializable
data class GestureBinding(
    val side: String = GestureSide.RIGHT.value,
    val state: String = GestureState.MEDIA.value,
    val gesture: String = GestureType.DOUBLE_TAP.value,
    val function: String = GestureFunction.NONE.value,
) {
    fun key(): String = "${side}/${state}/${gesture}"

    fun normalized(): GestureBinding = copy(
        side = GestureSide.fromValue(side).value,
        state = GestureState.fromValue(state).value,
        gesture = GestureType.fromValue(gesture)?.value ?: GestureType.DOUBLE_TAP.value,
        function = GestureFunction.fromValue(function).value,
    )
}

/**
 * Whole gesture configuration for one device model.
 *
 * [superLongPressEnabled] mirrors the HeyMelody switch: OPPO ships "超长按" disabled, and while it is
 * disabled the super-long row shows no binding in the app. Exports below keep the values untouched
 * so turning the switch back on restores the previous binding instead of silently resetting it.
 */
@Serializable
data class GestureConfig(
    val superLongPressEnabled: Boolean = false,
    val bindings: List<GestureBinding> = defaultBindings(),
) {
    fun functionOf(side: GestureSide, state: GestureState, gesture: GestureType): GestureFunction =
        bindings.firstOrNull {
            it.side == side.value && it.state == state.value && it.gesture == gesture.value
        }?.let { GestureFunction.fromValue(it.function) } ?: GestureFunction.NONE

    fun withFunction(
        side: GestureSide,
        state: GestureState,
        gesture: GestureType,
        function: GestureFunction,
    ): GestureConfig {
        val key = GestureBinding(side.value, state.value, gesture.value).key()
        val updated = bindings.toMutableList()
        val index = updated.indexOfFirst { it.key() == key }
        val row = GestureBinding(side.value, state.value, gesture.value, function.value)
        if (index >= 0) updated[index] = row else updated += row
        return copy(bindings = updated.toList())
    }

    fun withSuperLongPressEnabled(enabled: Boolean): GestureConfig = copy(superLongPressEnabled = enabled)

    /** Restore the HeyMelody factory layout for the Air4 Pro. */
    fun resetToDefault(): GestureConfig = GestureConfig()

    fun normalized(): GestureConfig {
        val existing = bindings.map { it.normalized() }.distinctBy { it.key() }
        val merged = (existing + defaultBindings()).distinctBy { it.key() }
        return copy(bindings = merged)
    }

    companion object {
        /**
         * Media defaults matched to the firmware key table read back from the buds (0x8108):
         * 单击 = play/pause (both buds), 双击 = next track (right) / previous track (left),
         * long press = ANC toggle, super long press = left volume down / right volume up.
         * Call defaults are kept as shipped and not yet verified on device.
         */
        fun defaultBindings(): List<GestureBinding> = buildList {
            GestureSide.entries.forEach { side ->
                add(GestureBinding(side.value, GestureState.MEDIA.value, GestureType.SINGLE_TAP.value, GestureFunction.PLAY_PAUSE.value))
                add(
                    GestureBinding(
                        side.value, GestureState.MEDIA.value, GestureType.DOUBLE_TAP.value,
                        if (side == GestureSide.LEFT) GestureFunction.PREVIOUS_TRACK.value else GestureFunction.NEXT_TRACK.value,
                    )
                )
                add(GestureBinding(side.value, GestureState.MEDIA.value, GestureType.TRIPLE_TAP.value, GestureFunction.NONE.value))
                add(
                    GestureBinding(
                        side.value, GestureState.MEDIA.value, GestureType.LONG_PRESS.value,
                        GestureFunction.ANC_TOGGLE.value,
                    )
                )
                add(
                    GestureBinding(
                        side.value, GestureState.MEDIA.value, GestureType.SUPER_LONG_PRESS.value,
                        if (side == GestureSide.LEFT) GestureFunction.VOLUME_DOWN.value else GestureFunction.VOLUME_UP.value,
                    )
                )

                add(GestureBinding(side.value, GestureState.CALL.value, GestureType.SINGLE_TAP.value, GestureFunction.NONE.value))
                add(
                    GestureBinding(
                        side.value, GestureState.CALL.value, GestureType.DOUBLE_TAP.value,
                        GestureFunction.ANSWER_CALL.value,
                    )
                )
                add(
                    GestureBinding(
                        side.value, GestureState.CALL.value, GestureType.TRIPLE_TAP.value,
                        GestureFunction.HANG_UP_CALL.value,
                    )
                )
                add(
                    GestureBinding(
                        side.value, GestureState.CALL.value, GestureType.LONG_PRESS.value,
                        GestureFunction.REJECT_CALL.value,
                    )
                )
                add(GestureBinding(side.value, GestureState.CALL.value, GestureType.SUPER_LONG_PRESS.value, GestureFunction.VOLUME_UP.value))
            }
        }
    }
}
