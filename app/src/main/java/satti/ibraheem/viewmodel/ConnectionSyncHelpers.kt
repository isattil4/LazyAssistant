package satti.ibraheem.viewmodel

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemBroadcastEvent
import satti.ibraheem.network.CompanionStatusResult
import satti.ibraheem.network.CompanionUpdateCheckResult
import satti.ibraheem.network.TofuCertStore

internal suspend fun syncProfileMetadataAndCertPin(
    targetProfile: PcProfile,
    statusResult: CompanionStatusResult,
    dao: PcProfileDao
): PcProfile? {
    if (!statusResult.isOnline) return null

    val resolvedRole = statusResult.deviceRole.ifBlank { targetProfile.role }
    val resolvedPrefix = statusResult.subnetPrefixLength ?: targetProfile.subnetPrefixLength
    val resolvedServerId = statusResult.serverId.ifBlank { targetProfile.serverId }
    val resolvedDiscoveryKey = statusResult.discoveryKey.ifBlank { targetProfile.discoveryKey }

    if (resolvedServerId.isNotBlank()) {
        if (!statusResult.peerCertFingerprint.isNullOrBlank()) {
            TofuCertStore.recordServerFingerprint(resolvedServerId, statusResult.peerCertFingerprint)
        } else {
            TofuCertStore.recordServerPin(resolvedServerId, targetProfile.host)
        }
    }

    val changed = resolvedRole != targetProfile.role ||
        resolvedPrefix != targetProfile.subnetPrefixLength ||
        resolvedServerId != targetProfile.serverId ||
        resolvedDiscoveryKey != targetProfile.discoveryKey
    if (!changed) return null

    val updatedProfile = targetProfile.copy(
        role = resolvedRole,
        subnetPrefixLength = resolvedPrefix,
        serverId = resolvedServerId,
        discoveryKey = resolvedDiscoveryKey
    )
    dao.updateProfile(PcProfileEntity.fromDomainEncrypted(updatedProfile))
    return updatedProfile
}

internal suspend fun fetchOnlineTelemetrySnapshot(
    targetProfile: PcProfile,
    devId: String,
    devName: String,
    systemRepo: PcSystemRepository,
    uiState: MutableStateFlow<LazyAssUiState>,
    onHandleRejectionError: (String?) -> Unit
) = coroutineScope {
    val audioDeferred = async { systemRepo.getSystemAudio(targetProfile) }
    val brightnessDeferred = async { systemRepo.getDisplayBrightnessStatus(targetProfile) }
    val clientsDeferred = async { systemRepo.getClients(targetProfile, devId, devName) }

    audioDeferred.await()
        .onSuccess { audio -> uiState.update { it.copy(systemAudio = audio) } }
        .onFailure { err -> onHandleRejectionError(err.message) }

    brightnessDeferred.await()
        .onSuccess { brightnessState ->
            uiState.update {
                it.copy(
                    displayBrightnessState = brightnessState,
                    displayBrightness = brightnessState.effectiveBrightness
                )
            }
        }
        .onFailure { err -> onHandleRejectionError(err.message) }

    clientsDeferred.await().onSuccess { clients ->
        uiState.update { it.copy(connectedClients = clients) }
    }
}

internal fun applySystemEventToState(
    event: SystemBroadcastEvent,
    lastKnownStateVersion: Long,
    uiState: MutableStateFlow<LazyAssUiState>,
    vlcPlaybackRepo: VlcPlaybackRepository,
    onPowerTimerScheduled: (PowerAction, Int) -> Unit,
    onPowerTimerCancelled: () -> Unit,
    onRefreshConnectedClients: () -> Unit,
    devId: String = "",
    onImmediatePowerOff: () -> Unit = {}
): Long {
    uiState.update { it.copy(isSseConnected = true) }
    if (event.version < lastKnownStateVersion) return lastKnownStateVersion

    uiState.update { current ->
        var updatedAudio = current.systemAudio
        if (event.volume != null) {
            updatedAudio = updatedAudio.copy(volume = event.volume, isMuted = event.muted ?: false)
        } else if (event.muted != null) {
            updatedAudio = updatedAudio.copy(isMuted = event.muted)
        }
        var updatedBrightness = current.displayBrightness
        var updatedBrightnessState = current.displayBrightnessState
        if (event.brightness != null) {
            updatedBrightness = event.brightness
            updatedBrightnessState = updatedBrightnessState.copy(currentBrightness = event.brightness)
        }
        val nextRole = if (
            event.event == "client_role_changed" &&
            !event.targetDeviceId.isNullOrBlank() &&
            event.targetDeviceId == devId &&
            !event.targetRole.isNullOrBlank()
        ) {
            event.targetRole
        } else {
            current.deviceRole
        }
        current.copy(
            systemAudio = updatedAudio,
            displayBrightness = updatedBrightness,
            displayBrightnessState = updatedBrightnessState,
            guestVlcOnly = event.guestVlcOnly ?: current.guestVlcOnly,
            deviceRole = nextRole,
            stateVersion = event.version,
            isSseConnected = true
        )
    }

    if (event.vlcEndAction != null) {
        vlcPlaybackRepo.updateEndActionFromSystemEvent(event.vlcEndAction)
    }
    if (event.event == "power_action" || event.event == "initial_state") {
        when (event.powerAction?.lowercase()) {
            "cancel" -> onPowerTimerCancelled()
            "shutdown" -> if ((event.powerDelaySeconds ?: 0) > 0) {
                onPowerTimerScheduled(PowerAction.SHUTDOWN, event.powerDelaySeconds!!)
            } else if (event.event == "initial_state") {
                onPowerTimerCancelled()
            } else {
                onImmediatePowerOff()
            }
            "restart" -> if ((event.powerDelaySeconds ?: 0) > 0) {
                onPowerTimerScheduled(PowerAction.RESTART, event.powerDelaySeconds!!)
            } else if (event.event == "initial_state") {
                onPowerTimerCancelled()
            } else {
                onImmediatePowerOff()
            }
            "hibernate", "sleep" -> if (event.event == "power_action") {
                onImmediatePowerOff()
            }
            null -> if (event.event == "initial_state") {
                onPowerTimerCancelled()
            }
        }
    }
    if (event.event == "client_paired" || event.event == "client_revoked" || event.event == "client_role_changed") {
        onRefreshConnectedClients()
    }
    return event.version
}

internal fun emitRefreshFeedback(
    isManual: Boolean,
    modeMismatch: String?,
    online: Boolean,
    vlcConnected: Boolean,
    targetName: String,
    targetHost: String,
    latencyMs: Long?,
    onTriggerSuccessHaptic: () -> Unit,
    onTriggerErrorHaptic: () -> Unit,
    onShowNotification: (String, Boolean) -> Unit
) {
    if (!isManual) {
        if (modeMismatch != null) onTriggerErrorHaptic()
        return
    }
    when {
        modeMismatch != null -> {
            onTriggerErrorHaptic()
            onShowNotification("⚠️ Connection Mode Mismatch: $modeMismatch", true)
        }
        online || vlcConnected -> {
            onTriggerSuccessHaptic()
            onShowNotification("Connected to $targetName (${latencyMs ?: 0}ms)", false)
        }
        else -> {
            onTriggerErrorHaptic()
            onShowNotification("Connection failed: PC is unreachable at $targetHost", true)
        }
    }
}

internal fun formatCompanionUpdateOutcome(res: CompanionUpdateCheckResult): Pair<String, Boolean> {
    val statusMsg = when (res.status) {
        "update_available" -> res.availableUpdate?.let { "Update ready: v${it.version}" }
            ?: "PC companion update available"
        "up_to_date" -> "PC companion is up to date"
        "unconfigured" -> res.error ?: "Update feed is not configured on PC"
        "offline" -> res.error ?: "PC cannot reach update feed right now"
        "error" -> res.error ?: "Update check failed on PC"
        else -> res.error ?: "Update check completed"
    }
    val isErr = res.status == "error" || res.status == "offline"
    return statusMsg to isErr
}

internal enum class RejectionKind { NONE, REVOKED, AUTH_FAIL, POLICY_REJECT }

internal fun classifyRejectionMessage(msg: String): RejectionKind {
    val isRevoked = msg.contains("revoked", ignoreCase = true)
    val isAuthFail = isRevoked ||
        msg.contains("Authentication required", ignoreCase = true) ||
        msg.contains("Unauthorized", ignoreCase = true)
    return when {
        isRevoked -> RejectionKind.REVOKED
        isAuthFail -> RejectionKind.AUTH_FAIL
        msg.contains("Mismatch", ignoreCase = true) ||
            msg.contains("Forbidden", ignoreCase = true) ||
            msg.contains("TLS certificate changed", ignoreCase = true) -> RejectionKind.POLICY_REJECT
        else -> RejectionKind.NONE
    }
}

internal fun applyConnectionStatusResult(
    current: LazyAssUiState,
    targetProfile: PcProfile,
    statusResult: CompanionStatusResult,
    vlcRes: satti.ibraheem.model.VlcStatus,
    vlcStreamAlreadyActive: Boolean
): LazyAssUiState {
    val online = statusResult.isOnline
    val effectiveVlcOnline = online && vlcRes.isConnected
    val modeMismatch = statusResult.modeMismatchWarning
    return current.copy(
        isCompanionOnline = online,
        companionLatencyMs = statusResult.latencyMs,
        companionServerVersion = if (online) statusResult.serverVersion else null,
        companionApiVersion = if (online) statusResult.apiVersion else null,
        companionUpdateAvailable = if (online) statusResult.availableUpdate else null,
        lastCompanionUpdateCheckStatus = if (online) current.lastCompanionUpdateCheckStatus else null,
        isVlcOnline = effectiveVlcOnline,
        vlcLatencyMs = if (effectiveVlcOnline) {
            vlcRes.latencyMs ?: if (vlcStreamAlreadyActive) current.vlcLatencyMs else null
        } else {
            null
        },
        vlcStatus = if (effectiveVlcOnline) vlcRes else current.vlcStatus.copy(
            isConnected = false,
            latencyMs = null,
            subtitleScalePercent = 100,
            hasReportedSubtitleScale = false
        ),
        isCheckingConnection = false,
        isManualRefreshing = false,
        lastCheckedTimestamp = System.currentTimeMillis(),
        modeMismatchWarning = modeMismatch,
        deviceRole = when {
            online -> statusResult.deviceRole
            statusResult.isAuthRejected -> "guest"
            else -> current.deviceRole
        },
        guestVlcOnly = when {
            online -> statusResult.guestVlcOnly
            statusResult.isAuthRejected -> false
            else -> current.guestVlcOnly
        },
        connectedClients = if (statusResult.isAuthRejected) emptyList() else current.connectedClients,
        stateVersion = statusResult.stateVersion,
        isSseConnected = if (online) current.isSseConnected else false,
        connectionError = if (!online) {
            modeMismatch ?: "Target ${targetProfile.host} unreachable. Verify PC IP and server script."
        } else {
            modeMismatch
        }
    )
}

internal suspend fun handleSystemEventItem(
    event: SystemBroadcastEvent,
    profile: PcProfile,
    devId: String,
    lastKnownStateVersion: Long,
    uiState: MutableStateFlow<LazyAssUiState>,
    vlcPlaybackRepo: VlcPlaybackRepository,
    pairingCoordinator: DevicePairingCoordinator,
    onPowerTimerScheduled: (PowerAction, Int) -> Unit,
    onPowerTimerCancelled: () -> Unit,
    onRefreshConnectedClients: () -> Unit,
    onImmediatePowerOff: () -> Unit = {}
): Long = when {
    event.event == "stream_disconnected" -> {
        uiState.update { it.copy(isSseConnected = false) }
        lastKnownStateVersion
    }
    event.event == "auth_rejected" -> {
        pairingCoordinator.handleCurrentDeviceRevoked(profile, event.powerAction)
        lastKnownStateVersion
    }
    event.event == "client_revoked" && event.targetDeviceId == devId -> {
        pairingCoordinator.handleCurrentDeviceRevoked(profile)
        lastKnownStateVersion
    }
    else -> applySystemEventToState(
        event = event,
        lastKnownStateVersion = lastKnownStateVersion,
        uiState = uiState,
        vlcPlaybackRepo = vlcPlaybackRepo,
        onPowerTimerScheduled = onPowerTimerScheduled,
        onPowerTimerCancelled = onPowerTimerCancelled,
        onRefreshConnectedClients = onRefreshConnectedClients,
        devId = devId,
        onImmediatePowerOff = onImmediatePowerOff
    )
}

internal fun applyRejectionState(current: LazyAssUiState, msg: String, isAuthFail: Boolean): LazyAssUiState =
    current.copy(
        modeMismatchWarning = msg,
        isCompanionOnline = if (isAuthFail) false else current.isCompanionOnline,
        isSseConnected = if (isAuthFail) false else current.isSseConnected,
        isVlcOnline = if (isAuthFail) false else current.isVlcOnline,
        deviceRole = if (isAuthFail) "guest" else current.deviceRole,
        guestVlcOnly = if (isAuthFail) false else current.guestVlcOnly,
        connectedClients = if (isAuthFail) emptyList() else current.connectedClients
    )
