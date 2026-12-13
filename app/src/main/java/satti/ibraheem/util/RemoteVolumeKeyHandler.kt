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
    val deltaPercent: Int = 0,
    val triggerHaptic: Boolean = false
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
        hasActiveTarget: Boolean,
        allowSystemVolume: Boolean = true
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
        if ((!isDashboard && !isVlc) || (isDashboard && !allowSystemVolume)) {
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

        // Vibrate only on initial press (repeatCount == 0), never during key-repeat holds.
        val isInitialPress = repeatCount == 0
        return when {
            isDashboard && isVolumeUp -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_SYSTEM_UP,
                consumeEvent = true,
                deltaPercent = REMOTE_VOLUME_STEP_PERCENT,
                triggerHaptic = isInitialPress
            )
            isDashboard && isVolumeDown -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_SYSTEM_DOWN,
                consumeEvent = true,
                deltaPercent = -REMOTE_VOLUME_STEP_PERCENT,
                triggerHaptic = isInitialPress
            )
            isVlc && isVolumeUp -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_VLC_UP,
                consumeEvent = true,
                deltaPercent = REMOTE_VOLUME_STEP_PERCENT,
                triggerHaptic = isInitialPress
            )
            else -> RemoteVolumeKeyDecision(
                action = RemoteVolumeKeyAction.STEP_VLC_DOWN,
                consumeEvent = true,
                deltaPercent = -REMOTE_VOLUME_STEP_PERCENT,
                triggerHaptic = isInitialPress
            )
        }
    }
}

/**
 * Tracks an in-progress hardware volume key press/hold so vibrations occur only at the start
 * of the press and at release after holding (never repeatedly while held down).
 */
class RemoteVolumeKeySession {
    private var activeKeyCode: Int? = null
    private var sawHoldRepeat: Boolean = false

    fun evaluate(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        flags: Int = 0,
        isEnabled: Boolean,
        currentTabName: String,
        hasBlockingOverlay: Boolean,
        hasActiveTarget: Boolean,
        allowSystemVolume: Boolean = true
    ): RemoteVolumeKeyDecision {
        val decision = RemoteVolumeKeyHandler.evaluate(
            keyCode = keyCode,
            action = action,
            repeatCount = repeatCount,
            isEnabled = isEnabled,
            currentTabName = currentTabName,
            hasBlockingOverlay = hasBlockingOverlay,
            hasActiveTarget = hasActiveTarget,
            allowSystemVolume = allowSystemVolume
        )

        if (decision.action == RemoteVolumeKeyAction.PASS_THROUGH) {
            if (keyCode == activeKeyCode) {
                reset()
            }
            return decision
        }

        return when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeatCount == 0) {
                    activeKeyCode = keyCode
                    sawHoldRepeat = false
                    decision.copy(triggerHaptic = true)
                } else {
                    activeKeyCode = keyCode
                    sawHoldRepeat = true
                    decision.copy(triggerHaptic = false)
                }
            }
            KeyEvent.ACTION_UP -> {
                val isCanceled = (flags and KeyEvent.FLAG_CANCELED) != 0
                val triggerEndHaptic = !isCanceled && activeKeyCode == keyCode && sawHoldRepeat
                reset()
                decision.copy(triggerHaptic = triggerEndHaptic)
            }
            else -> decision
        }
    }

    fun reset() {
        activeKeyCode = null
        sawHoldRepeat = false
    }
}
