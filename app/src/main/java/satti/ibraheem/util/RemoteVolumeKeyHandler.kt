package satti.ibraheem.util

import android.view.KeyEvent

enum class RemoteVolumeKeyAction {
    STEP_SYSTEM_UP,
    STEP_SYSTEM_DOWN,
    STEP_VLC_UP,
    STEP_VLC_DOWN,
    CONSUME_ONLY,
    PASS_THROUGH
}

data class RemoteVolumeKeyDecision(
    val action: RemoteVolumeKeyAction,
    val consumeEvent: Boolean,
    val deltaPercent: Int = 0
)

/**
 * Pure decision helper determining whether physical Volume Up/Down presses
 * should control PC Master Volume (Dashboard tab) or VLC Volume (VLC tab).
 */
object RemoteVolumeKeyHandler {

    const val REMOTE_VOLUME_STEP_PERCENT = 5

    fun evaluate(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        isEnabled: Boolean,
        currentTabName: String,
        hasBlockingOverlay: Boolean,
        hasActiveTarget: Boolean
    ): RemoteVolumeKeyDecision {
        val isVolumeUp = keyCode == KeyEvent.KEYCODE_VOLUME_UP
        val isVolumeDown = keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!isVolumeUp && !isVolumeDown) {
            return RemoteVolumeKeyDecision(RemoteVolumeKeyAction.PASS_THROUGH, consumeEvent = false)
        }

        if (!isEnabled || hasBlockingOverlay || !hasActiveTarget) {
            return RemoteVolumeKeyDecision(RemoteVolumeKeyAction.PASS_THROUGH, consumeEvent = false)
        }

        val isDashboard = currentTabName == "DASHBOARD"
        val isVlc = currentTabName == "VLC"
        if (!isDashboard && !isVlc) {
            return RemoteVolumeKeyDecision(RemoteVolumeKeyAction.PASS_THROUGH, consumeEvent = false)
        }

        if (action == KeyEvent.ACTION_UP) {
            return RemoteVolumeKeyDecision(RemoteVolumeKeyAction.CONSUME_ONLY, consumeEvent = true)
        }

        if (action != KeyEvent.ACTION_DOWN) {
            return RemoteVolumeKeyDecision(RemoteVolumeKeyAction.PASS_THROUGH, consumeEvent = false)
        }

        // Throttle long-press key repeats to every other repeat event to avoid flooding LAN HTTP requests
        if (repeatCount > 0 && repeatCount % 2 != 0) {
            return RemoteVolumeKeyDecision(RemoteVolumeKeyAction.CONSUME_ONLY, consumeEvent = true)
        }

        return when {
            isDashboard && isVolumeUp -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_SYSTEM_UP,
                consumeEvent = true,
                deltaPercent = REMOTE_VOLUME_STEP_PERCENT
            )
            isDashboard && isVolumeDown -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_SYSTEM_DOWN,
                consumeEvent = true,
                deltaPercent = -REMOTE_VOLUME_STEP_PERCENT
            )
            isVlc && isVolumeUp -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_VLC_UP,
                consumeEvent = true,
                deltaPercent = REMOTE_VOLUME_STEP_PERCENT
            )
            else -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_VLC_DOWN,
                consumeEvent = true,
                deltaPercent = -REMOTE_VOLUME_STEP_PERCENT
            )
        }
    }
}
