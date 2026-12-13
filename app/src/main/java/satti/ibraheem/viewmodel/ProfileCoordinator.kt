package satti.ibraheem.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.util.ProfileBackupUtil

internal class ProfileCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val isAppInForeground: StateFlow<Boolean>,
    private val prefsRepo: LazyAssPreferencesRepository,
    private val dao: PcProfileDao,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val powerScheduleRepo: PowerScheduleRepository,
    private val connectionCoordinator: ConnectionCoordinator,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit
) {

    fun observeProfiles() {
        scope.launch {
            dao.getAllProfiles().distinctUntilChanged().collectLatest { entities ->
                if (!prefsRepo.hasInitializedProfiles()) {
                    prefsRepo.markProfilesInitialized()
                }
                if (entities.isEmpty()) {
                    uiState.update { current ->
                        if (current.demoModeUserExplicitlyEnabled) {
                            current.copy(
                                profiles = emptyList(),
                                selectedProfile = null
                            )
                        } else {
                            current.copy(
                                profiles = emptyList(),
                                selectedProfile = null,
                                isCompanionOnline = false,
                                companionLatencyMs = null,
                                companionServerVersion = null,
                                companionApiVersion = null,
                                companionUpdateAvailable = null,
                                isCheckingCompanionUpdate = false,
                                lastCompanionUpdateCheckStatus = null,
                                isSseConnected = false,
                                connectionError = null,
                                scheduledShutdownSecondsRemaining = null
                            )
                        }
                    }
                    connectionCoordinator.stopSystemEventStream()
                    connectionCoordinator.stopVlcEventStream()
                    vlcPlaybackRepo.setActiveProfile(null, uiState.value.demoModeUserExplicitlyEnabled)
                    if (!uiState.value.demoModeUserExplicitlyEnabled) {
                        powerScheduleRepo.clearLocalTimer()
                        connectionCoordinator.clearDemoTelemetryIfNoProfile()
                    } else {
                        connectionCoordinator.populateDemoTelemetry()
                    }
                } else {
                    val domainProfiles = entities.map { it.toDomain() }
                    val currentSelected = uiState.value.selectedProfile
                    val selected = domainProfiles.find { it.id == currentSelected?.id }
                        ?: domainProfiles.find { it.isDefault }
                        ?: domainProfiles.firstOrNull()

                    val isSimulated = uiState.value.demoModeUserExplicitlyEnabled
                    val profileChanged = currentSelected == null ||
                        currentSelected.id != selected?.id ||
                        currentSelected.host != selected?.host ||
                        currentSelected.agentPort != selected?.agentPort ||
                        currentSelected.useHttps != selected?.useHttps ||
                        currentSelected.authToken != selected?.authToken

                    val repoOutOfSync = vlcPlaybackRepo.activeProfile != selected ||
                        vlcPlaybackRepo.isSimulatedMode != isSimulated
                    val roleSyncTarget = if (!isSimulated && selected != null &&
                        (profileChanged || selected.role != currentSelected?.role)
                    ) {
                        selected.role
                    } else {
                        null
                    }

                    uiState.update {
                        it.copy(
                            profiles = domainProfiles,
                            selectedProfile = selected,
                            isSimulatedMode = isSimulated,
                            deviceRole = roleSyncTarget ?: it.deviceRole
                        )
                    }
                    if (roleSyncTarget != null) {
                        prefsRepo.setDeviceRole(roleSyncTarget)
                    }

                    if (profileChanged || repoOutOfSync) {
                        vlcPlaybackRepo.setActiveProfile(selected, isSimulated)
                    }

                    if (profileChanged) {
                        connectionCoordinator.resetTrackingForProfileSwitch()
                        if (isAppInForeground.value) {
                            connectionCoordinator.refreshConnectionStatus(isManual = false)
                        }
                    }
                }
            }
        }
    }

    fun exportProfilesJson(): String =
        ProfileBackupUtil.exportToJson(uiState.value.profiles, includeSecrets = false)

    fun importProfiles(imported: List<PcProfile>, replaceExisting: Boolean) {
        scope.launch(Dispatchers.IO) {
            try {
                if (replaceExisting) {
                    dao.deleteAllProfiles()
                }
                var hasDefault = false
                val entities = imported.mapIndexed { idx, p ->
                    val makeDefault = if (!hasDefault && (p.isDefault || (idx == 0 && replaceExisting))) {
                        hasDefault = true
                        true
                    } else {
                        false
                    }
                    PcProfileEntity.fromDomainEncrypted(p.copy(id = 0, isDefault = makeDefault))
                }
                dao.insertAll(entities)
                onTriggerSuccessHaptic()
                onShowNotification("Successfully imported ${imported.size} PC profile(s)!", false)
            } catch (e: Exception) {
                onTriggerErrorHaptic()
                onShowNotification(
                    "Failed to import profiles: ${e.localizedMessage ?: "Database error"}",
                    true
                )
            }
        }
    }

    fun saveProfile(profile: PcProfile) {
        onTriggerClickHaptic()
        scope.launch {
            val entity = PcProfileEntity.fromDomainEncrypted(profile)
            if (profile.id == 0L) {
                val newId = dao.insertProfile(entity)
                if (profile.isDefault) {
                    dao.clearDefaultFlags()
                    dao.setDefaultProfile(newId)
                }
                onShowNotification("Added PC profile: ${profile.name}", false)
            } else {
                dao.updateProfile(entity)
                if (profile.isDefault) {
                    dao.clearDefaultFlags()
                    dao.setDefaultProfile(profile.id)
                }
                onShowNotification("Updated PC profile: ${profile.name}", false)
            }
            if (!uiState.value.demoModeUserExplicitlyEnabled) {
                uiState.update { it.copy(isSimulatedMode = false) }
                connectionCoordinator.refreshConnectionStatus(isManual = false)
            }
        }
    }

    fun deleteProfile(profile: PcProfile) {
        onTriggerClickHaptic()
        scope.launch {
            dao.deleteProfile(PcProfileEntity.fromDomain(profile))
            onShowNotification("Deleted ${profile.name}", false)
        }
    }

    fun setDefaultProfile(profile: PcProfile) {
        onTriggerClickHaptic()
        scope.launch {
            dao.clearDefaultFlags()
            dao.setDefaultProfile(profile.id)
            onShowNotification("${profile.name} set as primary PC", false)
        }
    }
}
