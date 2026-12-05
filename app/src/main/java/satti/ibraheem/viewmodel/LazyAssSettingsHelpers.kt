package satti.ibraheem.viewmodel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import satti.ibraheem.BuildConfig
import satti.ibraheem.data.UserSettings
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.network.AppUpdateRepository
import satti.ibraheem.util.AppLogger

internal fun applyObservedSettings(
    settings: UserSettings,
    demoSessionOverride: Boolean?,
    uiState: MutableStateFlow<LazyAssUiState>,
    vlcPlaybackRepo: VlcPlaybackRepository,
    connectionCoordinator: ConnectionCoordinator
) {
    AppLogger.setDebugMode(settings.isDebugMode)
    AppLogger.setMinLogLevel(settings.logLevel, pruneBuffered = true)
    val targetSimulated = demoSessionOverride ?: settings.demoModeUserExplicitlyEnabled
    val cachedAppUpdate = settings.cachedAppUpdate?.takeIf {
        AppUpdateRepository.isUpdateAvailable(
            candidateVersionCode = it.versionCode,
            candidateVersionName = it.versionName,
            currentVersionCode = BuildConfig.VERSION_CODE,
            currentVersionName = BuildConfig.VERSION_NAME
        )
    }
    uiState.update { current ->
        current.copy(
            hapticEnabled = settings.hapticEnabled,
            hapticIntensity = settings.hapticIntensity,
            hapticOnButtons = settings.hapticOnButtons,
            hapticOnSliders = settings.hapticOnSliders,
            hapticOnPowerActions = settings.hapticOnPowerActions,
            autoHeartbeatEnabled = settings.autoHeartbeatEnabled,
            heartbeatIntervalSeconds = settings.heartbeatIntervalSeconds,
            vlcSeekSeconds = settings.vlcSeekSeconds,
            isSimulatedMode = targetSimulated,
            demoModeUserExplicitlyEnabled = targetSimulated,
            themeMode = settings.themeMode,
            isAmoledDark = settings.isAmoledDark,
            isDynamicColor = settings.isDynamicColor,
            isPortraitLocked = settings.isPortraitLocked,
            quickTilesRequireUnlock = settings.quickTilesRequireUnlock,
            quickTilesShutdownDelaySeconds = settings.quickTilesShutdownDelaySeconds,
            quickTilesRestartDelaySeconds = settings.quickTilesRestartDelaySeconds,
            controlOrder = settings.controlOrder,
            isDebugMode = settings.isDebugMode,
            logLevel = settings.logLevel,
            volumeKeysControlRemote = settings.volumeKeysControlRemote,
            lastAppUpdateCheckMs = maxOf(current.lastAppUpdateCheckMs, settings.lastAppUpdateCheckMs),
            dismissedAppUpdateCode = settings.dismissedAppUpdateCode,
            dismissedCompanionUpdateVersion = settings.dismissedCompanionUpdateVersion,
            appUpdateAvailable = current.appUpdateAvailable ?: cachedAppUpdate
        )
    }
    vlcPlaybackRepo.setSeekSeconds(settings.vlcSeekSeconds)
    vlcPlaybackRepo.setActiveProfile(uiState.value.selectedProfile, targetSimulated)
    if (targetSimulated) {
        connectionCoordinator.populateDemoTelemetry()
    } else {
        connectionCoordinator.clearDemoTelemetryIfNoProfile()
    }
}

internal fun reorderControlOrder(
    current: List<DashboardControlElement>,
    fromIndex: Int,
    toIndex: Int
): List<DashboardControlElement>? {
    if (fromIndex == toIndex || fromIndex !in current.indices || toIndex !in current.indices) return null
    return current.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
}

internal fun moveControlOrderItem(
    current: List<DashboardControlElement>,
    element: DashboardControlElement,
    direction: Int
): List<DashboardControlElement>? {
    val index = current.indexOf(element)
    if (index == -1) return null
    val targetIndex = (index + direction).coerceIn(0, current.size - 1)
    if (targetIndex == index) return null
    return current.toMutableList().apply { add(targetIndex, removeAt(index)) }
}

internal suspend fun initializeDeviceIdentity(
    prefsRepo: satti.ibraheem.data.LazyAssPreferencesRepository,
    vlcPlaybackRepo: VlcPlaybackRepository,
    uiState: MutableStateFlow<LazyAssUiState>,
    connectionCoordinator: ConnectionCoordinator
) {
    val id = prefsRepo.getDeviceId()
    val name = prefsRepo.getDeviceName()
    val settings = prefsRepo.getSettings()
    AppLogger.setDebugMode(settings.isDebugMode)
    AppLogger.setMinLogLevel(settings.logLevel, pruneBuffered = true)
    satti.ibraheem.network.CompanionHttpHelper.setDefaultDeviceIdentity(id, name)
    vlcPlaybackRepo.setDeviceIdentity(id, name)
    uiState.update {
        it.copy(
            deviceId = id,
            deviceName = name,
            deviceRole = if (it.isSimulatedMode) it.deviceRole else settings.deviceRole
        )
    }
    if (uiState.value.isSimulatedMode) connectionCoordinator.populateDemoTelemetry()
    AppLogger.i("LazyAssApp", "Initialized device identity: $name ($id)")
}
