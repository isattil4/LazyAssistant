package satti.ibraheem.service

import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import satti.ibraheem.R
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.DeskPulsePreferencesRepository
import satti.ibraheem.model.PowerAction
import satti.ibraheem.network.PcCompanionClient

/**
 * Checks if device unlock is required by user settings when accessing Quick Tiles.
 * If locked and unlock is required, prompts user to unlock and runs block on success.
 */
internal fun TileService.runWithLockProtection(block: () -> Unit) {
    val prefsRepo = DeskPulsePreferencesRepository.getInstance(applicationContext)
    val requireUnlock = runBlocking { prefsRepo.getSettings().quickTilesRequireUnlock }
    if (requireUnlock && isLocked) {
        Toast.makeText(applicationContext, "🔒 Unlock device to control PC", Toast.LENGTH_SHORT)
            .show()
        unlockAndRun {
            block()
        }
    } else {
        block()
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Sleep single-action trigger for the default computer.
 */
class DeskPulseTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val pcClient = PcCompanionClient()

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            withContext(Dispatchers.Main) {
                tile.icon =
                    Icon.createWithResource(this@DeskPulseTileService, R.drawable.ic_qs_sleep)
                tile.label = "Sleep PC"
                tile.state = if (profile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = profile?.name ?: "No PC configured"
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        runWithLockProtection {
            scope.launch {
                val db = AppDatabase.getInstance(applicationContext)
                val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
                if (profile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            applicationContext,
                            "No default PC profile configured in Lazy Assistant",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.updateTile()
                }

                val result = pcClient.executePowerAction(profile, PowerAction.SLEEP, 0)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        Toast.makeText(
                            applicationContext,
                            "💤 Sleep command sent to ${profile.name}",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Failed"
                        Toast.makeText(
                            applicationContext,
                            "⚠️ Sleep failed: $err",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    tile.state = Tile.STATE_INACTIVE
                    tile.updateTile()
                }
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Mute / Unmute single-action trigger for the default computer.
 */
class DeskPulseMuteTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val pcClient = PcCompanionClient()

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            withContext(Dispatchers.Main) {
                tile.icon =
                    Icon.createWithResource(this@DeskPulseMuteTileService, R.drawable.ic_qs_mute)
                tile.label = "Mute / Unmute"
                tile.state = if (profile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = profile?.name ?: "No PC configured"
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        runWithLockProtection {
            scope.launch {
                val db = AppDatabase.getInstance(applicationContext)
                val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
                if (profile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            applicationContext,
                            "No default PC profile configured in Lazy Assistant",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.updateTile()
                }

                val currentAudio = pcClient.getSystemAudio(profile).getOrNull()
                val targetMute = !(currentAudio?.isMuted ?: false)
                val result = pcClient.toggleMute(profile, targetMute)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        Toast.makeText(
                            applicationContext,
                            if (targetMute) "🔇 PC Muted (${profile.name})" else "🔊 PC Unmuted (${profile.name})",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Failed"
                        Toast.makeText(
                            applicationContext,
                            "⚠️ Mute toggle failed: $err",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    tile.state = Tile.STATE_INACTIVE
                    tile.updateTile()
                }
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Hibernate single-action trigger for the default computer.
 */
class DeskPulseHibernateTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val pcClient = PcCompanionClient()

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            withContext(Dispatchers.Main) {
                tile.icon = Icon.createWithResource(
                    this@DeskPulseHibernateTileService,
                    R.drawable.ic_qs_hibernate
                )
                tile.label = "Hibernate PC"
                tile.state = if (profile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = profile?.name ?: "No PC configured"
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        runWithLockProtection {
            scope.launch {
                val db = AppDatabase.getInstance(applicationContext)
                val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
                if (profile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            applicationContext,
                            "No default PC profile configured in Lazy Assistant",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.updateTile()
                }

                val result = pcClient.executePowerAction(profile, PowerAction.HIBERNATE, 0)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        Toast.makeText(
                            applicationContext,
                            "❄️ Hibernate command sent to ${profile.name}",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Failed"
                        Toast.makeText(
                            applicationContext,
                            "⚠️ Hibernate failed: $err",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    tile.state = Tile.STATE_INACTIVE
                    tile.updateTile()
                }
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Lock PC single-action trigger for the default computer.
 */
class DeskPulseLockTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val pcClient = PcCompanionClient()

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            withContext(Dispatchers.Main) {
                tile.icon =
                    Icon.createWithResource(this@DeskPulseLockTileService, R.drawable.ic_qs_lock)
                tile.label = "Lock PC"
                tile.state = if (profile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = profile?.name ?: "No PC configured"
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        runWithLockProtection {
            scope.launch {
                val db = AppDatabase.getInstance(applicationContext)
                val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
                if (profile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            applicationContext,
                            "No default PC profile configured in Lazy Assistant",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.updateTile()
                }

                val result = pcClient.executePowerAction(profile, PowerAction.LOCK, 0)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        Toast.makeText(
                            applicationContext,
                            "🔒 PC Locked (${profile.name})",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Failed"
                        Toast.makeText(
                            applicationContext,
                            "⚠️ Lock failed: $err",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    tile.state = Tile.STATE_INACTIVE
                    tile.updateTile()
                }
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Shutdown single-action trigger for the default computer with configurable delay.
 */
class DeskPulseShutdownTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val pcClient = PcCompanionClient()

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            val delay = DeskPulsePreferencesRepository.getInstance(applicationContext)
                .getSettings().quickTilesShutdownDelaySeconds
            withContext(Dispatchers.Main) {
                tile.icon = Icon.createWithResource(
                    this@DeskPulseShutdownTileService,
                    R.drawable.ic_qs_shutdown
                )
                tile.label = "Shutdown PC"
                tile.state = if (profile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = if (profile != null) {
                        if (delay > 0) "${profile.name} (${delay}s)" else profile.name
                    } else {
                        "No PC configured"
                    }
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        runWithLockProtection {
            scope.launch {
                val db = AppDatabase.getInstance(applicationContext)
                val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
                if (profile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            applicationContext,
                            "No default PC profile configured in Lazy Assistant",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.updateTile()
                }

                val delay = DeskPulsePreferencesRepository.getInstance(applicationContext)
                    .getSettings().quickTilesShutdownDelaySeconds
                val result = pcClient.executePowerAction(profile, PowerAction.SHUTDOWN, delay)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        val msg =
                            if (delay > 0) "⚡ Shutdown in ${delay}s on ${profile.name}" else "⚡ Shutdown initiated on ${profile.name}"
                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Failed"
                        Toast.makeText(
                            applicationContext,
                            "⚠️ Shutdown failed: $err",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    tile.state = Tile.STATE_INACTIVE
                    tile.updateTile()
                }
            }
        }
    }
}

/**
 * Quick Settings Tile: Stateless 1-Tap Restart single-action trigger for the default computer with configurable delay.
 */
class DeskPulseRestartTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val pcClient = PcCompanionClient()

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            val delay = DeskPulsePreferencesRepository.getInstance(applicationContext)
                .getSettings().quickTilesRestartDelaySeconds
            withContext(Dispatchers.Main) {
                tile.icon = Icon.createWithResource(
                    this@DeskPulseRestartTileService,
                    R.drawable.ic_qs_restart
                )
                tile.label = "Restart PC"
                tile.state = if (profile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = if (profile != null) {
                        if (delay > 0) "${profile.name} (${delay}s)" else profile.name
                    } else {
                        "No PC configured"
                    }
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        runWithLockProtection {
            scope.launch {
                val db = AppDatabase.getInstance(applicationContext)
                val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
                if (profile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            applicationContext,
                            "No default PC profile configured in Lazy Assistant",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.updateTile()
                }

                val delay = DeskPulsePreferencesRepository.getInstance(applicationContext)
                    .getSettings().quickTilesRestartDelaySeconds
                val result = pcClient.executePowerAction(profile, PowerAction.RESTART, delay)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        val msg =
                            if (delay > 0) "🔄 Restart in ${delay}s on ${profile.name}" else "🔄 Restart initiated on ${profile.name}"
                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Failed"
                        Toast.makeText(
                            applicationContext,
                            "⚠️ Restart failed: $err",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    tile.state = Tile.STATE_INACTIVE
                    tile.updateTile()
                }
            }
        }
    }
}
