package satti.ibraheem.viewmodel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcDiscoveryRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.CompanionStatusResult
import satti.ibraheem.network.TofuCertStore
import satti.ibraheem.util.AppLogger

internal class HostRebindCoordinator(
    private val context: Context?,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val isAppInForeground: StateFlow<Boolean>,
    private val prefsRepo: LazyAssPreferencesRepository,
    private val systemRepo: PcSystemRepository,
    private val discoveryRepo: PcDiscoveryRepository,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val dao: PcProfileDao,
    private val onNetworkShifted: () -> Unit,
    private val onRebindSucceeded: (PcProfile) -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        internal const val AUTO_REBIND_COOLDOWN_MS = 20_000L
        private const val SUBNET_PROBE_CONCURRENCY = 24
    }

    private data class VerifiedMatch(
        val host: String,
        val port: Int,
        val status: CompanionStatusResult
    )

    private var rebindJob: Job? = null

    @Volatile
    private var lastAutoAttemptAtMs: Long = 0L

    @Volatile
    var pendingNetworkShiftRebind: Boolean = false
        private set

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var activeWifiHandle: Long? = null

    @Volatile
    private var sawWifiLoss: Boolean = false

    fun registerNetworkCallback() {
        val appContext = context ?: return
        if (networkCallback != null) return
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val newHandle = network.networkHandle
                    val prevHandle = activeWifiHandle
                    val networkChanged = sawWifiLoss || (prevHandle != null && prevHandle != newHandle)
                    activeWifiHandle = newHandle
                    sawWifiLoss = false
                    if (networkChanged) {
                        AppLogger.i("HostRebind", "Wi-Fi transition detected; marking rebind eligible")
                        pendingNetworkShiftRebind = true
                        lastAutoAttemptAtMs = 0L
                        scope.launch {
                            delay(350L)
                            if (isAppInForeground.value && !uiState.value.isSimulatedMode) {
                                onNetworkShifted()
                            }
                        }
                    }
                }

                override fun onLost(network: Network) {
                    if (activeWifiHandle == network.networkHandle || activeWifiHandle == null) {
                        sawWifiLoss = true
                        pendingNetworkShiftRebind = true
                        lastAutoAttemptAtMs = 0L
                    }
                }
            }
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            AppLogger.w("HostRebind", "Unable to register Wi-Fi callback: ${e.message}")
        }
    }

    fun onTargetUnreachable(profile: PcProfile, isManualRefresh: Boolean) {
        if (uiState.value.isSimulatedMode || !isAppInForeground.value) return
        if (rebindJob?.isActive == true) return

        val now = clockMs()
        val cooldownExpired = (now - lastAutoAttemptAtMs) >= AUTO_REBIND_COOLDOWN_MS
        val eligible = pendingNetworkShiftRebind ||
            isManualRefresh ||
            (profile.serverId.isNotBlank() && cooldownExpired)
        if (!eligible || (!pendingNetworkShiftRebind && !isManualRefresh && !cooldownExpired)) {
            return
        }

        lastAutoAttemptAtMs = now
        rebindJob = scope.launch {
            attemptRebind(profile = profile, isManual = false)
        }
    }

    internal fun hasPinnedHttpsIdentity(profile: PcProfile): Boolean {
        if (!profile.useHttps || profile.serverId.isBlank()) return false
        return !TofuCertStore.getServerFingerprint(profile.serverId).isNullOrBlank()
    }

    fun findMovedPc() {
        val state = uiState.value
        if (state.isSimulatedMode) {
            onShowNotification("Simulated demo mode is active.", false)
            return
        }
        val profile = state.selectedProfile
        if (profile == null) {
            onTriggerErrorHaptic()
            onShowNotification("Select or add a PC profile first.", true)
            return
        }
        if (!hasPinnedHttpsIdentity(profile)) {
            onTriggerErrorHaptic()
            onShowNotification(
                "Re-pair via QR or connect once over HTTPS to pin ${profile.name}'s certificate before searching Wi-Fi.",
                true
            )
            return
        }

        rebindJob?.cancel()
        lastAutoAttemptAtMs = clockMs()
        rebindJob = scope.launch {
            val found = attemptRebind(profile = profile, isManual = true)
            if (!found) {
                onTriggerErrorHaptic()
                onShowNotification(
                    "Couldn't find ${profile.name} on this Wi-Fi. Make sure both devices share the same network.",
                    true
                )
            }
        }
    }

    internal suspend fun attemptRebind(profile: PcProfile, isManual: Boolean): Boolean {
        if (uiState.value.isSimulatedMode) return false
        val expectedFp = if (profile.serverId.isNotBlank()) {
            TofuCertStore.getServerFingerprint(profile.serverId)
        } else {
            null
        }
        if (!profile.useHttps || expectedFp.isNullOrBlank()) {
            AppLogger.w(
                "HostRebind",
                "Skipping rebind for '${profile.name}': pinned HTTPS server identity is required."
            )
            return false
        }

        uiState.update { it.copy(isSearchingMovedPc = true) }

        try {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()

            // Phase 1: Paired-only encrypted UDP probe & unicast reply
            if (profile.discoveryKey.isNotBlank()) {
                val udpDiscovered = discoveryRepo.findMovedPairedPc(
                    profile = profile,
                    timeoutMs = if (isManual) 2400L else 1800L
                )
                if (udpDiscovered != null) {
                    val udpPort = udpDiscovered.port.takeIf { it in 1..65535 } ?: profile.agentPort
                    val shouldProbe = isManual ||
                        udpDiscovered.ip != profile.host ||
                        udpPort != profile.agentPort
                    if (shouldProbe) {
                        val udpMatch = probeCandidatesConcurrently(
                            profile = profile,
                            targets = listOf(udpDiscovered.ip to udpPort),
                            devId = devId,
                            devName = devName,
                            expectedFp = expectedFp
                        )
                        if (udpMatch != null) {
                            applyVerifiedMatch(profile, udpMatch)
                            return true
                        }
                    }
                }
            }

            // Phase 2: Pinned HTTPS subnet /status fallback if router blocks UDP broadcast
            val subnetHosts = discoveryRepo.getSubnetCandidateHosts(
                subnetPrefixLengthHint = profile.subnetPrefixLength,
                excludeHost = profile.host
            )
            if (subnetHosts.isNotEmpty()) {
                val subnetMatch = probeCandidatesConcurrently(
                    profile = profile,
                    targets = subnetHosts.map { it to profile.agentPort },
                    devId = devId,
                    devName = devName,
                    expectedFp = expectedFp
                )
                if (subnetMatch != null) {
                    applyVerifiedMatch(profile, subnetMatch)
                    return true
                }
            }
            return false
        } finally {
            uiState.update { it.copy(isSearchingMovedPc = false) }
        }
    }

    private suspend fun probeCandidatesConcurrently(
        profile: PcProfile,
        targets: List<Pair<String, Int>>,
        devId: String,
        devName: String,
        expectedFp: String?
    ): VerifiedMatch? {
        if (targets.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val sharedProbeClient = systemRepo.createSubnetProbeClient(expectedFp)
            val semaphore = Semaphore(SUBNET_PROBE_CONCURRENCY)
            val matchDeferred = CompletableDeferred<VerifiedMatch?>()

            coroutineScope {
                val workerJob = launch {
                    val childJobs = targets.map { (host, port) ->
                        launch {
                            try {
                                semaphore.withPermit {
                                    if (!isActive || matchDeferred.isCompleted) return@withPermit
                                    val status = systemRepo.probeStatus(
                                        host = host,
                                        port = port,
                                        useHttps = profile.useHttps,
                                        authToken = profile.authToken,
                                        deviceId = devId,
                                        deviceName = devName,
                                        expectedServerFingerprint = expectedFp,
                                        probeClient = sharedProbeClient
                                    )
                                    if (isVerifiedCandidateMatch(profile, status)) {
                                        matchDeferred.complete(
                                            VerifiedMatch(
                                                host = host,
                                                port = port,
                                                status = status
                                            )
                                        )
                                    }
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                            }
                        }
                    }
                    childJobs.forEach { it.join() }
                    matchDeferred.complete(null)
                }

                try {
                    matchDeferred.await()
                } finally {
                    workerJob.cancel()
                }
            }
        }
    }

    private suspend fun applyVerifiedMatch(
        oldProfile: PcProfile,
        match: VerifiedMatch
    ) {
        val resolvedServerId = match.status.serverId.ifBlank { oldProfile.serverId }
        TofuCertStore.migratePinForVerifiedServer(
            serverId = resolvedServerId,
            oldHost = oldProfile.host,
            newHost = match.host,
            presentedCertFingerprint = match.status.peerCertFingerprint
        )

        val updatedProfile = oldProfile.copy(
            host = match.host,
            agentPort = match.port,
            serverId = resolvedServerId,
            subnetPrefixLength = match.status.subnetPrefixLength ?: oldProfile.subnetPrefixLength,
            role = match.status.deviceRole.ifBlank { oldProfile.role },
            discoveryKey = match.status.discoveryKey.ifBlank { oldProfile.discoveryKey }
        )

        dao.updateProfile(PcProfileEntity.fromDomainEncrypted(updatedProfile))
        pendingNetworkShiftRebind = false

        uiState.update {
            it.copy(
                selectedProfile = updatedProfile,
                isSearchingMovedPc = false,
                isCompanionOnline = true,
                companionLatencyMs = match.status.latencyMs,
                companionServerVersion = match.status.serverVersion,
                companionApiVersion = match.status.apiVersion,
                companionUpdateAvailable = match.status.availableUpdate,
                deviceRole = updatedProfile.role,
                connectionError = null,
                modeMismatchWarning = null
            )
        }
        vlcPlaybackRepo.setActiveProfile(updatedProfile, false)
        onTriggerSuccessHaptic()
        onShowNotification("Reconnected to ${updatedProfile.name} (${updatedProfile.host})", false)
        AppLogger.i("HostRebind", "Updated ${updatedProfile.name} host ${oldProfile.host} -> ${updatedProfile.host}")
        onRebindSucceeded(updatedProfile)
    }

    internal fun isVerifiedCandidateMatch(
        profile: PcProfile,
        status: CompanionStatusResult
    ): Boolean {
        if (!status.isOnline || status.isAuthRejected) return false
        if (profile.serverId.isNotBlank()) {
            return status.serverId.isNotBlank() && status.serverId == profile.serverId
        }
        if (profile.authToken.isNotBlank()) {
            return true
        }
        return status.hostname.equals(profile.name, ignoreCase = true) ||
            status.hostname.equals(profile.host, ignoreCase = true)
    }

    fun onCleared() {
        rebindJob?.cancel()
        val cb = networkCallback ?: return
        val appContext = context ?: return
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        } finally {
            networkCallback = null
        }
    }
}
