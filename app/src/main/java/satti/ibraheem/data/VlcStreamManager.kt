package satti.ibraheem.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.VlcStatus

internal class VlcStreamManager(
    private val host: VlcSessionHost
) {
    private val _reconnectionState = MutableStateFlow(ReconnectionState())
    val reconnectionState: StateFlow<ReconnectionState> = _reconnectionState.asStateFlow()

    private var streamJob: Job? = null

    fun isStreamActive(): Boolean = streamJob?.isActive == true

    fun resetReconnection() {
        _reconnectionState.value = ReconnectionState()
    }

    fun stopStream() {
        streamJob?.cancel()
        streamJob = null
        _reconnectionState.value = ReconnectionState()
    }

    fun startStream(
        profile: PcProfile,
        isSimulatedMode: Boolean,
        onStatus: (VlcStatus) -> Unit,
        onError: (String) -> Unit
    ) {
        streamJob?.cancel()
        if (isSimulatedMode) {
            _reconnectionState.value = ReconnectionState()
            return
        }

        streamJob = host.scope.launch {
            val (devId, devName) = host.ensureDeviceIdentity()
            var attempt = 0

            while (isActive) {
                var streamFailed = false
                var failureReason = "VLC stream disconnected"

                try {
                    host.mediaRepo.streamVlcEvents(profile, devId, devName).collect { newStatus ->
                        if (newStatus.isSseTransportError) {
                            streamFailed = true
                            failureReason = newStatus.errorMessage ?: "VLC stream disconnected"
                            host.updateStatus(host.currentStatus.copy(isConnected = false))
                            return@collect
                        } else {
                            attempt = 0
                            _reconnectionState.value = ReconnectionState()
                            host.updateStatus(newStatus)
                            onStatus(host.currentStatus)
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    streamFailed = true
                    failureReason = e.localizedMessage ?: "VLC event stream disconnected"
                    host.updateStatus(host.currentStatus.copy(isConnected = false))
                }

                if (!isActive || !streamFailed) break

                if (!host.isCompanionOnline) {
                    _reconnectionState.value = ReconnectionState()
                    onError(failureReason)
                    break
                }

                if (isAuthFailure(failureReason)) {
                    _reconnectionState.value = ReconnectionState(
                        isReconnecting = false,
                        attempt = 0,
                        maxAttempts = MAX_ATTEMPTS,
                        nextRetrySeconds = 0,
                        hasExhaustedRetries = true,
                        lastError = failureReason
                    )
                    host.emitCommandError(failureReason)
                    onError(failureReason)
                    break
                }

                if (attempt < MAX_ATTEMPTS) {
                    val delaySeconds = BACKOFF_DELAYS.getOrElse(attempt) { 10 }
                    attempt += 1

                    _reconnectionState.value = ReconnectionState(
                        isReconnecting = true,
                        attempt = attempt,
                        maxAttempts = MAX_ATTEMPTS,
                        nextRetrySeconds = delaySeconds,
                        hasExhaustedRetries = false,
                        lastError = failureReason
                    )

                    for (sec in delaySeconds downTo 1) {
                        if (!isActive || !host.isCompanionOnline) break
                        _reconnectionState.update { it.copy(nextRetrySeconds = sec) }
                        delay(1000L)
                    }

                    if (!isActive || !host.isCompanionOnline) {
                        if (!host.isCompanionOnline) _reconnectionState.value = ReconnectionState()
                        break
                    }
                    _reconnectionState.update { it.copy(nextRetrySeconds = 0) }
                } else {
                    _reconnectionState.value = ReconnectionState(
                        isReconnecting = false,
                        attempt = MAX_ATTEMPTS,
                        maxAttempts = MAX_ATTEMPTS,
                        nextRetrySeconds = 0,
                        hasExhaustedRetries = true,
                        lastError = failureReason
                    )
                    onError("Connection lost after $MAX_ATTEMPTS retry attempts. Tap Refresh to reconnect.")
                    break
                }
            }
        }
    }

    private fun isAuthFailure(reason: String): Boolean {
        return reason.contains("revoked", ignoreCase = true) ||
            reason.contains("Authentication required", ignoreCase = true) ||
            reason.contains("Unauthorized", ignoreCase = true) ||
            reason.contains("Forbidden", ignoreCase = true)
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        val BACKOFF_DELAYS = listOf(2, 5, 10)
    }
}
