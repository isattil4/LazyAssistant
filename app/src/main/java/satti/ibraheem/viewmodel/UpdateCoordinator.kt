package satti.ibraheem.viewmodel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.BuildConfig
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.network.AppUpdateCheckResult
import satti.ibraheem.network.AppUpdateRepository
import satti.ibraheem.util.AppLogger

internal class UpdateCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val isAppInForeground: StateFlow<Boolean>,
    private val prefsRepo: LazyAssPreferencesRepository,
    private val appUpdateRepo: AppUpdateRepository = AppUpdateRepository(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit
) {
    companion object {
        const val PERIODIC_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L // 12 hours
        const val NETWORK_FAILURE_RETRY_COOLDOWN_MS = 15L * 60L * 1000L // 15 minutes
    }

    private var periodicJob: Job? = null
    private var checkJob: Job? = null
    @Volatile
    private var lastFailureRetryAtMs: Long = 0L

    fun startPeriodicChecks() {
        periodicJob?.cancel()
        periodicJob = scope.launch {
            while (isActive) {
                if (isAppInForeground.value && !uiState.value.isSimulatedMode) {
                    checkIfDue()
                }
                delay(PERIODIC_CHECK_INTERVAL_MS)
            }
        }
    }

    fun pausePeriodicChecks() {
        periodicJob?.cancel()
        periodicJob = null
    }

    fun onForegroundResumed() {
        startPeriodicChecks()
    }

    private suspend fun checkIfDue() {
        if (uiState.value.isSimulatedMode || uiState.value.isCheckingAppUpdate) return
        val now = clockMs()
        val settings = prefsRepo.getSettings()
        if (settings.demoModeUserExplicitlyEnabled) return
        val elapsedSinceSuccess = now - settings.lastAppUpdateCheckMs
        val elapsedSinceFailure = now - lastFailureRetryAtMs
        if (elapsedSinceSuccess >= PERIODIC_CHECK_INTERVAL_MS &&
            elapsedSinceFailure >= NETWORK_FAILURE_RETRY_COOLDOWN_MS
        ) {
            runAppUpdateCheck(isManual = false)
        }
    }

    fun checkForAppUpdate(isManual: Boolean = true) {
        if (isManual) {
            onTriggerClickHaptic()
        }
        val state = uiState.value
        if (state.isSimulatedMode) {
            if (isManual) {
                uiState.update {
                    it.copy(lastAppUpdateCheckStatus = "App is up to date (Demo Mode)")
                }
                onShowNotification("App is up to date (Demo Mode)", false)
            }
            return
        }
        if (state.isCheckingAppUpdate) return

        checkJob?.cancel()
        checkJob = scope.launch {
            runAppUpdateCheck(isManual = isManual)
        }
    }

    private suspend fun runAppUpdateCheck(isManual: Boolean) {
        uiState.update {
            it.copy(
                isCheckingAppUpdate = true,
                lastAppUpdateCheckStatus = if (isManual) null else it.lastAppUpdateCheckStatus
            )
        }
        try {
            when (
                val result = appUpdateRepo.checkForAppUpdate(
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    currentVersionName = BuildConfig.VERSION_NAME
                )
            ) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    val upd = result.update
                    val checkedAtMs = clockMs()
                    prefsRepo.saveAppUpdateCheckResult(checkedAtMs, upd)
                    lastFailureRetryAtMs = 0L
                    val msg = "App update ready: v${upd.versionName}"
                    uiState.update {
                        it.copy(
                            isCheckingAppUpdate = false,
                            appUpdateAvailable = upd,
                            lastAppUpdateCheckMs = checkedAtMs,
                            lastAppUpdateCheckStatus = msg
                        )
                    }
                    if (isManual) {
                        onTriggerSuccessHaptic()
                        onShowNotification(msg, false)
                    }
                }

                is AppUpdateCheckResult.UpToDate -> {
                    val checkedAtMs = clockMs()
                    prefsRepo.saveAppUpdateCheckResult(checkedAtMs, null)
                    lastFailureRetryAtMs = 0L
                    val msg = "Android app is up to date"
                    uiState.update {
                        it.copy(
                            isCheckingAppUpdate = false,
                            appUpdateAvailable = null,
                            lastAppUpdateCheckMs = checkedAtMs,
                            lastAppUpdateCheckStatus = if (isManual) msg else it.lastAppUpdateCheckStatus
                        )
                    }
                    if (isManual) {
                        onTriggerSuccessHaptic()
                        onShowNotification(msg, false)
                    }
                }

                is AppUpdateCheckResult.Error -> {
                    lastFailureRetryAtMs = clockMs()
                    AppLogger.d("AppUpdate", "Update check skipped/failed: ${result.message}")
                    uiState.update {
                        it.copy(
                            isCheckingAppUpdate = false,
                            lastAppUpdateCheckStatus = if (isManual) result.message else it.lastAppUpdateCheckStatus
                        )
                    }
                    if (isManual) {
                        onTriggerErrorHaptic()
                        onShowNotification(result.message, true)
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            uiState.update { it.copy(isCheckingAppUpdate = false) }
        }
    }

    fun dismissUpdateBanner() {
        onTriggerClickHaptic()
        val state = uiState.value
        val appCode = state.appUpdateAvailable?.versionCode
        val compVer = state.activeCompanionUpdate?.version
        uiState.update { current ->
            current.copy(
                dismissedAppUpdateCode = appCode ?: current.dismissedAppUpdateCode,
                dismissedCompanionUpdateVersion = compVer ?: current.dismissedCompanionUpdateVersion
            )
        }
        scope.launch {
            prefsRepo.setDismissedUpdates(
                appVersionCode = appCode,
                companionVersion = compVer
            )
        }
    }

    fun onCleared() {
        periodicJob?.cancel()
        checkJob?.cancel()
    }
}
