package satti.ibraheem.model

import androidx.compose.runtime.Immutable

@Immutable
data class ReconnectionState(
    val isReconnecting: Boolean = false,
    val attempt: Int = 0,
    val maxAttempts: Int = 3,
    val nextRetrySeconds: Int = 0,
    val hasExhaustedRetries: Boolean = false,
    val lastError: String? = null
) {
    val statusText: String
        get() = when {
            isReconnecting && nextRetrySeconds > 0 -> "Reconnecting in ${nextRetrySeconds}s (Attempt $attempt/$maxAttempts)..."
            isReconnecting -> "Reconnecting (Attempt $attempt/$maxAttempts)..."
            hasExhaustedRetries -> "Connection lost after $maxAttempts attempts. Tap Refresh to reconnect."
            else -> ""
        }
}
