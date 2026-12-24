package satti.ibraheem.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.TofuCertStore
import satti.ibraheem.util.QrConnectionPayload

internal class DevicePairingCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val prefsRepo: LazyAssPreferencesRepository,
    private val systemRepo: PcSystemRepository,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val dao: PcProfileDao,
    private val demoCoordinator: DemoTelemetryCoordinator,
    private val onResetTrackingForProfileSwitch: () -> Unit,
    private val onStopStreams: () -> Unit,
    private val onRefreshConnectionStatus: (Boolean) -> Unit,
    private val onHandleRejectionError: (String?) -> Unit,
    private val onSyncDemoOverride: (Boolean?) -> Unit,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit
) {
    private var clientsJob: Job? = null

    suspend fun handleCurrentDeviceRevoked(profile: PcProfile, customMessage: String? = null) {
        val msg = customMessage?.takeIf { it.isNotBlank() }
            ?: "Access revoked: This device was revoked by the PC host. Re-pair with the 6-character Admin code or QR code to reconnect."
        onStopStreams()
        prefsRepo.setDeviceRole("guest")
        prefsRepo.setDeviceToken("")
        val revokedProfile = if (
            profile.authToken.isNotBlank() ||
            profile.discoveryKey.isNotBlank() ||
            !profile.role.equals("guest", ignoreCase = true)
        ) {
            val cleared = profile.copy(authToken = "", discoveryKey = "", role = "guest")
            dao.updateProfile(PcProfileEntity.fromDomainEncrypted(cleared))
            cleared
        } else {
            profile
        }
        vlcPlaybackRepo.setActiveProfile(revokedProfile, uiState.value.isSimulatedMode)
        uiState.update {
            it.copy(
                selectedProfile = if (it.selectedProfile?.id == revokedProfile.id) revokedProfile else it.selectedProfile,
                isCompanionOnline = false,
                companionServerVersion = null,
                companionApiVersion = null,
                companionUpdateAvailable = null,
                isCheckingCompanionUpdate = false,
                lastCompanionUpdateCheckStatus = null,
                isVlcOnline = false,
                isSseConnected = false,
                deviceRole = "guest",
                guestVlcOnly = false,
                connectedClients = emptyList(),
                modeMismatchWarning = msg,
                connectionError = msg
            )
        }
        onTriggerErrorHaptic()
        onShowNotification("⚠️ $msg", true)
    }

    fun pairDevice(
        pin: String,
        requestedRole: String = "",
        sig: String = "",
        ts: Long = 0L,
        certFp: String = ""
    ) {
        if (uiState.value.isSimulatedMode) {
            demoCoordinator.pairDemoDevice(pin)
            return
        }

        val profile = uiState.value.selectedProfile ?: return
        onTriggerClickHaptic()
        scope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            val resolvedCertFp = certFp.trim().lowercase().ifBlank {
                TofuCertStore.getServerFingerprint(profile.serverId)
                    ?: TofuCertStore.getPinnedFingerprint(profile.host)
                    ?: ""
            }
            uiState.update { it.copy(isExecutingAction = true) }
            val res = systemRepo.pairDevice(profile, pin, devId, devName, requestedRole, sig, ts, resolvedCertFp)
            uiState.update { it.copy(isExecutingAction = false) }
            res.onSuccess { pairRes ->
                onTriggerSuccessHaptic()
                prefsRepo.setDeviceRole(pairRes.role)
                val newAuthToken = pairRes.token.ifBlank { profile.authToken }
                if (pairRes.token.isNotBlank()) {
                    prefsRepo.setDeviceToken(pairRes.token)
                }
                val resolvedServerId = pairRes.serverId.ifBlank { profile.serverId }
                val resolvedDiscoveryKey = pairRes.discoveryKey.ifBlank { profile.discoveryKey }
                if (resolvedServerId.isNotBlank()) {
                    TofuCertStore.recordServerPin(resolvedServerId, profile.host)
                }
                val updatedProfile = profile.copy(
                    authToken = newAuthToken,
                    role = pairRes.role,
                    serverId = resolvedServerId,
                    discoveryKey = resolvedDiscoveryKey
                )
                dao.updateProfile(PcProfileEntity.fromDomainEncrypted(updatedProfile))
                uiState.update {
                    it.copy(
                        selectedProfile = updatedProfile,
                        deviceRole = pairRes.role,
                        modeMismatchWarning = null
                    )
                }
                vlcPlaybackRepo.setActiveProfile(updatedProfile, uiState.value.isSimulatedMode)
                onShowNotification("Paired with ${profile.name} as ${pairRes.role.uppercase()}", false)
                refreshConnectedClients()
                onRefreshConnectionStatus(false)
            }.onFailure { err ->
                onTriggerErrorHaptic()
                onShowNotification(formatPairingErrorMessage(err.message, profile.host), true)
            }
        }
    }

    internal companion object {
        fun formatPairingErrorMessage(rawMessage: String?, host: String): String {
            val detail = rawMessage?.trim().orEmpty()
            val lower = detail.lowercase()
            return when {
                lower.contains("expired") || (lower.contains("signature") && lower.contains("qr")) ->
                    "Pairing failed: QR code expired. Click Refresh QR on your PC dashboard and scan again."
                lower.contains("invalid pin") || lower.contains("wrong pin") || lower.contains("incorrect pin") || lower.contains("invalid code") ->
                    "Pairing failed: Invalid code. Click Show next to Admin Code on your PC dashboard and retry."
                lower.contains("rate limit") || lower.contains("too many") || lower.contains("locked") ->
                    "Pairing failed: Too many attempts. Wait a minute, then retry or scan a fresh QR code."
                lower.contains("certificate") || lower.contains("tls") || lower.contains("ssl") ->
                    "Pairing failed: Certificate mismatch for $host. Scan a fresh QR code from the PC dashboard to re-trust."
                lower.contains("timeout") || lower.contains("timed out") || lower.contains("failed to connect") ||
                    lower.contains("refused") || lower.contains("unreachable") ->
                    "Pairing failed: Can't reach $host. Check both devices share Wi-Fi and allow the server port through the PC firewall."
                lower.contains("invalid signature") || lower.contains("unauthorized") ->
                    "Pairing failed: Code no longer valid. Refresh the QR code on your PC or enter the 6-character Admin code."
                detail.isNotBlank() ->
                    "Pairing failed: $detail"
                else ->
                    "Pairing failed: Unable to complete pairing with $host. Refresh the PC QR code and try again."
            }
        }
    }

    fun connectFromQrPayload(payload: QrConnectionPayload) {
        scope.launch {
            onTriggerSuccessHaptic()
            val cleanQrFp = payload.certFingerprint.trim().lowercase()
            if (cleanQrFp.isNotBlank()) {
                TofuCertStore.replaceHostPin(payload.host, cleanQrFp)
                if (payload.serverId.isNotBlank()) {
                    TofuCertStore.recordServerFingerprint(payload.serverId, cleanQrFp)
                }
            } else {
                TofuCertStore.clearPin(payload.host)
            }

            val existingList = dao.getAllProfiles().first()
            val baseDomain = payload.toDomainProfile()
            val existingByServerId = if (payload.serverId.isNotBlank()) {
                existingList.firstOrNull { it.serverId == payload.serverId }
            } else null

            val (finalProfile, statusToast) = if (existingByServerId != null) {
                val existingDomain = existingByServerId.toDomain()
                val merged = existingDomain.copy(
                    name = baseDomain.name.ifBlank { existingDomain.name },
                    host = baseDomain.host,
                    agentPort = baseDomain.agentPort,
                    vlcPort = if (payload.vlcPort > 0) payload.vlcPort else existingDomain.vlcPort,
                    useHttps = payload.useHttps,
                    authToken = existingDomain.authToken,
                    macAddress = payload.macAddress.ifBlank { existingDomain.macAddress },
                    isWolEnabled = payload.macAddress.isNotBlank() || existingDomain.isWolEnabled,
                    osType = baseDomain.osType,
                    role = payload.role,
                    subnetPrefixLength = baseDomain.subnetPrefixLength,
                    serverId = payload.serverId
                )
                dao.updateProfile(PcProfileEntity.fromDomainEncrypted(merged))
                merged to "Updated & connected to ${merged.name} as ${payload.role.uppercase()}"
            } else {
                val nameCount = existingList.count { it.name.startsWith(baseDomain.name) }
                val uniqueName = if (nameCount > 0) {
                    "${baseDomain.name} (${payload.role.replaceFirstChar { it.uppercase() }}${if (nameCount > 1) " $nameCount" else ""})"
                } else {
                    baseDomain.name
                }
                val profileToSave = baseDomain.copy(
                    id = 0L,
                    name = uniqueName,
                    isDefault = existingList.isEmpty(),
                    useHttps = payload.useHttps,
                    role = payload.role
                )
                val newId = dao.insertProfile(PcProfileEntity.fromDomainEncrypted(profileToSave))
                val inserted = profileToSave.copy(id = newId)
                inserted to "Added & connected to ${inserted.name} as ${payload.role.uppercase()}"
            }

            onResetTrackingForProfileSwitch()
            onSyncDemoOverride(false)

            uiState.update {
                it.copy(
                    selectedProfile = finalProfile,
                    deviceRole = payload.role,
                    isSimulatedMode = false,
                    demoModeUserExplicitlyEnabled = false,
                    modeMismatchWarning = null
                )
            }
            vlcPlaybackRepo.setActiveProfile(finalProfile, false)
            prefsRepo.setDemoModeExplicit(false)
            prefsRepo.setDeviceRole(payload.role)

            onShowNotification(statusToast, false)

            val pairPin = payload.pin.trim().uppercase().ifBlank { if (payload.role == "guest") "guest" else "" }
            if (finalProfile.authToken.isBlank() || payload.pin.isNotBlank() || payload.sig.isNotBlank()) {
                pairDevice(
                    pin = pairPin,
                    requestedRole = payload.role,
                    sig = payload.sig,
                    ts = payload.ts,
                    certFp = cleanQrFp
                )
            } else {
                onRefreshConnectionStatus(true)
            }
        }
    }

    fun revokeClient(targetDeviceId: String) {
        if (!uiState.value.deviceRole.equals("admin", ignoreCase = true)) {
            onTriggerErrorHaptic()
            onShowNotification("Admin role required to revoke devices.", true)
            return
        }
        if (uiState.value.isSimulatedMode) {
            demoCoordinator.revokeDemoClient(targetDeviceId)
            return
        }
        val profile = uiState.value.selectedProfile ?: return
        onTriggerClickHaptic()
        scope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            systemRepo.revokeClient(profile, targetDeviceId, devId, devName)
                .onSuccess {
                    onTriggerSuccessHaptic()
                    onShowNotification("Revoked device remote access", false)
                    refreshConnectedClients()
                }
                .onFailure { err ->
                    onTriggerErrorHaptic()
                    onShowNotification("Revoke failed: ${err.message}", true)
                }
        }
    }

    fun updateDeviceName(newName: String) {
        onTriggerClickHaptic()
        scope.launch {
            prefsRepo.setDeviceName(newName)
            val resolvedId = uiState.value.deviceId.ifBlank { prefsRepo.getDeviceId() }
            CompanionHttpHelper.setDefaultDeviceIdentity(resolvedId, newName)
            vlcPlaybackRepo.setDeviceIdentity(resolvedId, newName)
            uiState.update { state ->
                val updatedClients = state.connectedClients.map { client ->
                    if (client.deviceId == resolvedId) client.copy(name = newName) else client
                }
                state.copy(
                    deviceId = resolvedId,
                    deviceName = newName,
                    connectedClients = updatedClients
                )
            }
            onShowNotification("Device name updated to '$newName'", false)
            refreshConnectedClients()
        }
    }

    fun refreshConnectedClients() {
        if (uiState.value.isSimulatedMode) {
            demoCoordinator.refreshDemoClients()
            return
        }
        val profile = uiState.value.selectedProfile ?: return
        if (!uiState.value.deviceRole.equals("admin", ignoreCase = true)) {
            clientsJob?.cancel()
            uiState.update { it.copy(connectedClients = emptyList()) }
            return
        }
        clientsJob?.cancel()
        clientsJob = scope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            systemRepo.getClients(profile, devId, devName)
                .onSuccess { clients ->
                    uiState.update { it.copy(connectedClients = clients) }
                }
                .onFailure { err ->
                    val msg = err.message.orEmpty()
                    if (msg.contains("403") || msg.contains("Forbidden", ignoreCase = true)) {
                        uiState.update { it.copy(connectedClients = emptyList()) }
                    } else {
                        onHandleRejectionError(err.message)
                    }
                }
        }
    }

    fun onCleared() {
        clientsJob?.cancel()
    }
}
