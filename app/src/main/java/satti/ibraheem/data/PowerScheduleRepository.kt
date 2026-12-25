package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.service.PowerSyncForegroundService
import satti.ibraheem.util.AppToast

data class ScheduledPowerState(
    val action: PowerAction = PowerAction.SHUTDOWN,
    val secondsRemaining: Int? = null,
    val profile: PcProfile? = null,
    val isSimulated: Boolean = false,
    val canCancel: Boolean = true,
    val targetTriggerAtMs: Long? = null
)

/**
 * Shared singleton tracking scheduled PC power timers across the Dashboard UI,
 * Quick Settings tiles, SSE broadcasts, and Android notification Cancel action buttons.
 */
class PowerScheduleRepository internal constructor(
    private val appContext: Context,
    private val systemRepo: PcSystemRepository = PcSystemRepository()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _scheduledState = MutableStateFlow(ScheduledPowerState())
    val scheduledState: StateFlow<ScheduledPowerState> = _scheduledState.asStateFlow()

    private val _isForegroundUiActive = MutableStateFlow(false)
    val isForegroundUiActive: StateFlow<Boolean> = _isForegroundUiActive.asStateFlow()

    private var timerJob: Job? = null

    init {
        NetworkClientProvider.init(appContext)
    }

    fun setForegroundUiActive(active: Boolean) {
        _isForegroundUiActive.value = active
    }

    fun startScheduledTimer(
        action: PowerAction,
        initialSeconds: Int,
        profile: PcProfile?,
        isSimulated: Boolean,
        canCancel: Boolean = profile?.isGuest != true,
        preWarningThresholdSeconds: Int = PRE_EXPIRATION_WARNING_SECONDS,
        tickIntervalMs: Long = 1000L,
        onPreExpirationWarning: (() -> Unit)? = null,
        onExpired: (() -> Unit)? = null
    ) {
        if (initialSeconds <= 0) {
            clearLocalTimer()
            return
        }
        timerJob?.cancel()
        val pcDisplayName = profile?.name ?: if (isSimulated) DemoSimulationDefaults.demoProfile.name else null
        val triggerAtMs = System.currentTimeMillis() + (initialSeconds * 1000L)
        _scheduledState.value = ScheduledPowerState(
            action = action,
            secondsRemaining = initialSeconds,
            profile = profile,
            isSimulated = isSimulated,
            canCancel = canCancel,
            targetTriggerAtMs = triggerAtMs
        )
        PowerScheduleNotificationManager.showScheduledPowerNotification(
            context = appContext,
            action = action,
            secondsRemaining = initialSeconds,
            pcName = pcDisplayName,
            canCancel = canCancel
        )
        if (!isSimulated && profile != null && tickIntervalMs >= 1000L && this === INSTANCE) {
            PowerSyncForegroundService.syncServiceState(appContext)
        }

        val shouldWarnAtThreshold = preWarningThresholdSeconds > 0 && initialSeconds > preWarningThresholdSeconds
        var preWarningSent = false

        timerJob = scope.launch {
            var remaining = initialSeconds
            while (remaining > 0 && isActive) {
                delay(tickIntervalMs)
                remaining -= 1
                if (remaining > 0) {
                    _scheduledState.update { it.copy(secondsRemaining = remaining) }
                    if (shouldWarnAtThreshold && !preWarningSent && remaining <= preWarningThresholdSeconds) {
                        preWarningSent = true
                        PowerScheduleNotificationManager.showPreExpirationWarningNotification(
                            context = appContext,
                            action = action,
                            secondsRemaining = remaining,
                            pcName = pcDisplayName,
                            canCancel = _scheduledState.value.canCancel
                        )
                        onPreExpirationWarning?.invoke()
                    }
                } else {
                    break
                }
            }
            if (isActive && remaining <= 0) {
                _scheduledState.value = ScheduledPowerState()
                PowerScheduleNotificationManager.cancelScheduledPowerNotification(appContext)
                onExpired?.invoke()
            }
        }
    }

    fun reconcileRemoteTimer(
        action: PowerAction?,
        secondsRemaining: Int?,
        profile: PcProfile?,
        canCancel: Boolean = profile?.isGuest != true
    ) {
        val current = _scheduledState.value
        if (current.isSimulated) return
        if (action != null && secondsRemaining != null && secondsRemaining > 0) {
            val sameAction = current.action == action && current.secondsRemaining != null
            val sameProfile = current.profile?.id == profile?.id && current.profile?.host == profile?.host
            val drift = kotlin.math.abs((current.secondsRemaining ?: 0) - secondsRemaining)
            if (sameAction && sameProfile && drift <= 3) {
                setCanCancel(canCancel)
                return
            }
            startScheduledTimer(
                action = action,
                initialSeconds = secondsRemaining,
                profile = profile,
                isSimulated = false,
                canCancel = canCancel
            )
        } else if (current.secondsRemaining != null) {
            clearLocalTimer()
        }
    }

    fun clearRemoteTimerIfActive() {
        val current = _scheduledState.value
        if (!current.isSimulated && current.secondsRemaining != null) {
            clearLocalTimer()
        }
    }

    fun setCanCancel(canCancel: Boolean) {
        val current = _scheduledState.value
        if (current.canCancel == canCancel) return
        _scheduledState.update { it.copy(canCancel = canCancel) }
        val remaining = current.secondsRemaining ?: return
        if (remaining > 0) {
            val pcDisplayName = current.profile?.name
                ?: if (current.isSimulated) DemoSimulationDefaults.demoProfile.name else null
            PowerScheduleNotificationManager.showScheduledPowerNotification(
                context = appContext,
                action = current.action,
                secondsRemaining = remaining,
                pcName = pcDisplayName,
                canCancel = canCancel
            )
        }
    }

    fun clearLocalTimer() {
        timerJob?.cancel()
        timerJob = null
        _scheduledState.value = ScheduledPowerState()
        PowerScheduleNotificationManager.cancelScheduledPowerNotification(appContext)
    }

    suspend fun cancelFromUi(
        profile: PcProfile?,
        isSimulated: Boolean,
        canCancel: Boolean = _scheduledState.value.canCancel
    ): Result<String> {
        if (!canCancel || (!isSimulated && profile?.isGuest == true)) {
            return Result.failure(IllegalStateException("Admin permission required to cancel scheduled power actions"))
        }
        val currentAction = _scheduledState.value.action
        clearLocalTimer()
        if (isSimulated) {
            return Result.success("Scheduled ${currentAction.title.lowercase()} cancelled [Simulated]")
        }
        val target = profile ?: resolveFallbackProfile()
            ?: return Result.failure(IllegalStateException("No PC profile selected."))
        return systemRepo.cancelScheduledShutdown(target, currentAction)
    }

    fun cancelFromNotification(onComplete: () -> Unit) {
        val snapshot = _scheduledState.value
        val wasSimulated = snapshot.isSimulated
        val actionTitle = snapshot.action.title

        if (!snapshot.canCancel) {
            AppToast.show(appContext, "Admin permission required to cancel scheduled power actions", isError = true)
            onComplete()
            return
        }

        if (wasSimulated) {
            clearLocalTimer()
            AppToast.show(appContext, "Scheduled ${actionTitle.lowercase()} cancelled [Simulated]")
            onComplete()
            return
        }

        scope.launch {
            try {
                val target = snapshot.profile ?: resolveFallbackProfile()
                if (target == null) {
                    clearLocalTimer()
                    AppToast.show(appContext, "No PC profile configured", isError = true)
                    return@launch
                }
                if (target.isGuest) {
                    AppToast.show(appContext, "Admin permission required to cancel scheduled power actions", isError = true)
                    return@launch
                }
                clearLocalTimer()
                ensureDeviceIdentity()
                systemRepo.cancelScheduledShutdown(target, snapshot.action)
                    .onSuccess { msg ->
                        AppToast.show(appContext, msg)
                    }
                    .onFailure { err ->
                        AppToast.show(
                            appContext,
                            "Cancel failed: ${err.message ?: "Could not reach PC"}",
                            isError = true
                        )
                    }
            } finally {
                onComplete()
            }
        }
    }

    internal suspend fun resolveFallbackProfile(): PcProfile? {
        return try {
            val dao = AppDatabase.getInstance(appContext).pcProfileDao()
            (dao.getDefaultProfile() ?: dao.getFirstProfile())?.toDomain()
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            satti.ibraheem.util.AppLogger.d("PowerScheduleRepo", "Failed resolving fallback profile: ${e.message}")
            null
        }
    }

    private suspend fun ensureDeviceIdentity() {
        if (CompanionHttpHelper.defaultDeviceId.isNotBlank()) return
        try {
            val prefs = LazyAssPreferencesRepository.getInstance(appContext)
            CompanionHttpHelper.setDefaultDeviceIdentity(prefs.getDeviceId(), prefs.getDeviceName())
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            satti.ibraheem.util.AppLogger.d("PowerScheduleRepo", "Failed initializing device identity: ${e.message}")
        }
    }

    companion object {
        const val PRE_EXPIRATION_WARNING_SECONDS = 60

        @Volatile
        private var INSTANCE: PowerScheduleRepository? = null

        fun getInstance(context: Context): PowerScheduleRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PowerScheduleRepository(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }
}
