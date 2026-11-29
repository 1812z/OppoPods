package moe.chenxy.oppopods.ui.popup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class NotificationPopupVisibility {
    private enum class Phase { Waiting, Ready, Open, Closing, Closed }

    private var phase by mutableStateOf(Phase.Waiting)

    val waiting get() = phase == Phase.Waiting
    val show get() = phase == Phase.Ready || phase == Phase.Open
    val isOpen get() = phase == Phase.Open
    val closed get() = phase == Phase.Closed

    fun requestOpen() {
        // The initial timeout and connection status can arrive after a dismissal.
        if (phase == Phase.Waiting) phase = Phase.Ready
    }

    fun onWindowShown() {
        if (phase == Phase.Ready) phase = Phase.Open
    }

    fun dismiss() {
        when (phase) {
            Phase.Waiting, Phase.Ready -> phase = Phase.Closed
            Phase.Open -> phase = Phase.Closing
            Phase.Closing, Phase.Closed -> Unit
        }
    }

    fun onDismissFinished() {
        if (phase == Phase.Closing) phase = Phase.Closed
    }
}
