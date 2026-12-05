package satti.ibraheem.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import satti.ibraheem.R
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.UserSettings
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.util.AppToast

/**
 * Shared base class for all Quick Settings tiles:
 * - Lifecycle-bound [CoroutineScope] cancelled in [onDestroy].
 * - Initializes [NetworkClientProvider] so TOFU TLS pinning works even when the app UI is closed.
 * - Caches tile preferences asynchronously to avoid blocking the main thread via `runBlocking`.
 */
abstract class BasePcTileService : TileService() {

    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    protected val pcClient = PcCompanionClient()

    @Volatile
    private var cachedRequireUnlock: Boolean = true

    @Volatile
    protected var cachedShutdownDelaySeconds: Int = 0
        private set

    @Volatile
    protected var cachedRestartDelaySeconds: Int = 0
        private set

    protected abstract val tileIconRes: Int
    protected abstract val tileLabel: String
    protected open val requiresAdmin: Boolean = true

    override fun onCreate() {
        super.onCreate()
        NetworkClientProvider.init(applicationContext)
        val prefsRepo = LazyAssPreferencesRepository.getInstance(applicationContext)
        scope.launch {
            CompanionHttpHelper.setDefaultDeviceIdentity(
                prefsRepo.getDeviceId(),
                prefsRepo.getDeviceName()
            )
            prefsRepo.settingsFlow.collectLatest { settings ->
                cachedRequireUnlock = settings.quickTilesRequireUnlock
                cachedShutdownDelaySeconds = settings.quickTilesShutdownDelaySeconds
                cachedRestartDelaySeconds = settings.quickTilesRestartDelaySeconds
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val settings = LazyAssPreferencesRepository.getInstance(applicationContext).getSettings()
            cachedRequireUnlock = settings.quickTilesRequireUnlock
            cachedShutdownDelaySeconds = settings.quickTilesShutdownDelaySeconds
            cachedRestartDelaySeconds = settings.quickTilesRestartDelaySeconds
            refreshTileUi()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    protected open fun formatSubtitle(profile: PcProfile?): String {
        return profile?.name ?: "No PC configured"
    }

    internal fun isGuestBlocked(profile: PcProfile?): Boolean =
        profile != null && requiresAdmin && profile.isGuest

    internal fun resolveTileState(profile: PcProfile?): Int = when {
        profile == null || isGuestBlocked(profile) -> Tile.STATE_UNAVAILABLE
        else -> Tile.STATE_INACTIVE
    }

    internal fun resolveTileSubtitle(profile: PcProfile?): String = when {
        profile != null && isGuestBlocked(profile) -> "${profile.name} • Admin only"
        else -> formatSubtitle(profile)
    }

    protected suspend fun refreshTileUi() {
        val tile = qsTile ?: return
        val profile = AppDatabase.getInstance(applicationContext).pcProfileDao().getDefaultProfile()?.toDomain()
        withContext(Dispatchers.Main) {
            tile.icon = Icon.createWithResource(this@BasePcTileService, tileIconRes)
            tile.label = tileLabel
            tile.state = resolveTileState(profile)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = resolveTileSubtitle(profile)
            }
            tile.updateTile()
        }
    }

    protected fun runWithLockProtection(block: () -> Unit) {
        if (cachedRequireUnlock && isLocked) {
            AppToast.show(applicationContext, "Unlock device to control PC")
            unlockAndRun { block() }
        } else {
            block()
        }
    }

    protected fun dispatchTileAction(
        actionBlock: suspend (PcProfile) -> Result<String>
    ) {
        val tile = qsTile ?: return
        runWithLockProtection {
            scope.launch {
                val profile = AppDatabase.getInstance(applicationContext)
                    .pcProfileDao()
                    .getDefaultProfile()
                    ?.toDomain()

                if (profile == null) {
                    withContext(Dispatchers.Main) {
                        AppToast.show(
                            applicationContext,
                            "No default PC profile configured in Lazy Assistant"
                        )
                    }
                    return@launch
                }

                if (requiresAdmin && profile.isGuest) {
                    withContext(Dispatchers.Main) {
                        AppToast.show(
                            applicationContext,
                            "Admin role required for $tileLabel",
                            isError = true
                        )
                        tile.state = Tile.STATE_UNAVAILABLE
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            tile.subtitle = "${profile.name} • Admin only"
                        }
                        tile.updateTile()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.updateTile()
                }

                val prefsRepo = LazyAssPreferencesRepository.getInstance(applicationContext)
                if (CompanionHttpHelper.defaultDeviceId.isBlank()) {
                    CompanionHttpHelper.setDefaultDeviceIdentity(
                        prefsRepo.getDeviceId(),
                        prefsRepo.getDeviceName()
                    )
                }

                val result = actionBlock(profile)
                withContext(Dispatchers.Main) {
                    val toastMsg = result.fold(
                        onSuccess = { it },
                        onFailure = { err -> "$tileLabel failed: ${err.message ?: "Failed"}" }
                    )
                    AppToast.show(applicationContext, toastMsg, isError = result.isFailure)
                    tile.state = Tile.STATE_INACTIVE
                    tile.updateTile()
                }
            }
        }
    }

    protected suspend fun executeDelayedPowerTile(
        profile: PcProfile,
        action: PowerAction,
        actionVerb: String,
        delaySelector: (UserSettings) -> Int
    ): Result<String> {
        val delay = delaySelector(
            LazyAssPreferencesRepository.getInstance(applicationContext).getSettings()
        )
        return pcClient.executePowerAction(profile, action, delay).map {
            if (delay > 0) {
                PowerScheduleRepository.getInstance(applicationContext).startScheduledTimer(
                    action = action,
                    initialSeconds = delay,
                    profile = profile,
                    isSimulated = false
                )
                "$actionVerb in ${delay}s on ${profile.name}"
            } else {
                "$actionVerb initiated on ${profile.name}"
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Sleep trigger for the default computer.
 */
class LazyAssTileService : BasePcTileService() {
    override val tileIconRes = R.drawable.ic_qs_sleep
    override val tileLabel = "Sleep PC"

    override fun onClick() {
        super.onClick()
        dispatchTileAction { profile ->
            pcClient.executePowerAction(profile, PowerAction.SLEEP, 0)
                .map { "Sleep command sent to ${profile.name}" }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Mute / Unmute trigger for the default computer.
 */
class LazyAssMuteTileService : BasePcTileService() {
    override val tileIconRes = R.drawable.ic_qs_mute
    override val tileLabel = "Mute / Unmute"
    override val requiresAdmin = false

    override fun onClick() {
        super.onClick()
        dispatchTileAction { profile ->
            val currentAudio = pcClient.getSystemAudio(profile).getOrNull()
            val targetMute = !(currentAudio?.isMuted ?: false)
            pcClient.toggleMute(profile, targetMute).map {
                if (targetMute) "PC Muted (${profile.name})" else "PC Unmuted (${profile.name})"
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Hibernate trigger for the default computer.
 */
class LazyAssHibernateTileService : BasePcTileService() {
    override val tileIconRes = R.drawable.ic_qs_hibernate
    override val tileLabel = "Hibernate PC"

    override fun onClick() {
        super.onClick()
        dispatchTileAction { profile ->
            pcClient.executePowerAction(profile, PowerAction.HIBERNATE, 0)
                .map { "Hibernate command sent to ${profile.name}" }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Lock PC trigger for the default computer.
 */
class LazyAssLockTileService : BasePcTileService() {
    override val tileIconRes = R.drawable.ic_qs_lock
    override val tileLabel = "Lock PC"

    override fun onClick() {
        super.onClick()
        dispatchTileAction { profile ->
            pcClient.executePowerAction(profile, PowerAction.LOCK, 0)
                .map { "PC Locked (${profile.name})" }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Shutdown trigger for the default computer with configurable delay.
 */
class LazyAssShutdownTileService : BasePcTileService() {
    override val tileIconRes = R.drawable.ic_qs_shutdown
    override val tileLabel = "Shutdown PC"

    override fun formatSubtitle(profile: PcProfile?): String {
        if (profile == null) return "No PC configured"
        val delay = cachedShutdownDelaySeconds
        return if (delay > 0) "${profile.name} (${delay}s)" else profile.name
    }

    override fun onClick() {
        super.onClick()
        dispatchTileAction { profile ->
            executeDelayedPowerTile(profile, PowerAction.SHUTDOWN, "Shutdown") {
                it.quickTilesShutdownDelaySeconds
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Restart trigger for the default computer with configurable delay.
 */
class LazyAssRestartTileService : BasePcTileService() {
    override val tileIconRes = R.drawable.ic_qs_restart
    override val tileLabel = "Restart PC"

    override fun formatSubtitle(profile: PcProfile?): String {
        if (profile == null) return "No PC configured"
        val delay = cachedRestartDelaySeconds
        return if (delay > 0) "${profile.name} (${delay}s)" else profile.name
    }

    override fun onClick() {
        super.onClick()
        dispatchTileAction { profile ->
            executeDelayedPowerTile(profile, PowerAction.RESTART, "Restart") {
                it.quickTilesRestartDelaySeconds
            }
        }
    }
}
