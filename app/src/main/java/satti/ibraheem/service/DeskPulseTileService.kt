package satti.ibraheem.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import satti.ibraheem.R
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.model.PowerAction
import satti.ibraheem.network.PcCompanionClient

/**
 * Quick Settings Tile: 1-Tap Sleep for the default computer.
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
                tile.icon = Icon.createWithResource(this@DeskPulseTileService, R.drawable.ic_qs_sleep)
                if (profile != null) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.label = "Sleep PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = profile.name
                    }
                } else {
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = "Sleep PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = "No PC set"
                    }
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            if (profile == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(applicationContext, "No default PC profile configured in Lazy Assistant", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.updateTile()
            }

            val result = pcClient.executePowerAction(profile, PowerAction.SLEEP, 0)
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    Toast.makeText(applicationContext, "💤 Sleep command sent to ${profile.name}", Toast.LENGTH_SHORT).show()
                } else {
                    val err = result.exceptionOrNull()?.message ?: "Failed"
                    Toast.makeText(applicationContext, "⚠️ Sleep failed: $err", Toast.LENGTH_SHORT).show()
                }
                tile.state = Tile.STATE_ACTIVE
                tile.updateTile()
            }
        }
    }
}

/**
 * Quick Settings Tile: 1-Tap Mute / Unmute for the default computer.
 */
class DeskPulseMuteTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val pcClient = PcCompanionClient()

    companion object {
        @Volatile
        private var lastKnownMuted: Boolean? = null
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            if (profile == null) {
                withContext(Dispatchers.Main) {
                    tile.icon = Icon.createWithResource(this@DeskPulseMuteTileService, R.drawable.ic_qs_mute)
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = "Mute PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = "No PC set"
                    }
                    tile.updateTile()
                }
                return@launch
            }

            // Sync with live audio status if PC companion is responsive
            val liveAudio = pcClient.getSystemAudio(profile).getOrNull()
            if (liveAudio != null) {
                lastKnownMuted = liveAudio.isMuted
            }

            val isMuted = lastKnownMuted ?: (tile.state == Tile.STATE_ACTIVE)

            withContext(Dispatchers.Main) {
                tile.icon = Icon.createWithResource(this@DeskPulseMuteTileService, R.drawable.ic_qs_mute)
                tile.state = if (isMuted) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.label = if (isMuted) "Unmute PC" else "Mute PC"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = if (isMuted) "Muted • ${profile.name}" else profile.name
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            if (profile == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(applicationContext, "No default PC profile configured in Lazy Assistant", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            // If tile is currently active (muted), pressing again should unmute (targetMute = false).
            // If tile is currently inactive (unmuted), pressing should mute (targetMute = true).
            val currentMuted = (tile.state == Tile.STATE_ACTIVE) || (lastKnownMuted == true)
            val targetMute = !currentMuted

            val result = pcClient.toggleMute(profile, targetMute)
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    lastKnownMuted = targetMute
                    tile.state = if (targetMute) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    tile.label = if (targetMute) "Unmute PC" else "Mute PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = if (targetMute) "Muted • ${profile.name}" else profile.name
                    }
                    tile.updateTile()
                    Toast.makeText(
                        applicationContext,
                        if (targetMute) "🔇 PC Muted (${profile.name})" else "🔊 PC Unmuted (${profile.name})",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    val err = result.exceptionOrNull()?.message ?: "Failed"
                    Toast.makeText(applicationContext, "⚠️ Mute toggle failed: $err", Toast.LENGTH_SHORT).show()
                    tile.updateTile()
                }
            }
        }
    }
}

/**
 * Quick Settings Tile: 1-Tap Hibernate for the default computer.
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
                tile.icon = Icon.createWithResource(this@DeskPulseHibernateTileService, R.drawable.ic_qs_hibernate)
                if (profile != null) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.label = "Hibernate PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = profile.name
                    }
                } else {
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = "Hibernate PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = "No PC set"
                    }
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            if (profile == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(applicationContext, "No default PC profile configured in Lazy Assistant", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.updateTile()
            }

            val result = pcClient.executePowerAction(profile, PowerAction.HIBERNATE, 0)
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    Toast.makeText(applicationContext, "❄️ Hibernate command sent to ${profile.name}", Toast.LENGTH_SHORT).show()
                } else {
                    val err = result.exceptionOrNull()?.message ?: "Failed"
                    Toast.makeText(applicationContext, "⚠️ Hibernate failed: $err", Toast.LENGTH_SHORT).show()
                }
                tile.state = Tile.STATE_ACTIVE
                tile.updateTile()
            }
        }
    }
}

/**
 * Quick Settings Tile: 1-Tap Lock PC for the default computer.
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
                tile.icon = Icon.createWithResource(this@DeskPulseLockTileService, R.drawable.ic_qs_lock)
                if (profile != null) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.label = "Lock PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = profile.name
                    }
                } else {
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = "Lock PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = "No PC set"
                    }
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            if (profile == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(applicationContext, "No default PC profile configured in Lazy Assistant", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.updateTile()
            }

            val result = pcClient.executePowerAction(profile, PowerAction.LOCK, 0)
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    Toast.makeText(applicationContext, "🔒 PC Locked (${profile.name})", Toast.LENGTH_SHORT).show()
                } else {
                    val err = result.exceptionOrNull()?.message ?: "Failed"
                    Toast.makeText(applicationContext, "⚠️ Lock failed: $err", Toast.LENGTH_SHORT).show()
                }
                tile.state = Tile.STATE_ACTIVE
                tile.updateTile()
            }
        }
    }
}

/**
 * Quick Settings Tile: 1-Tap Shutdown for the default computer.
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
            withContext(Dispatchers.Main) {
                tile.icon = Icon.createWithResource(this@DeskPulseShutdownTileService, R.drawable.ic_qs_shutdown)
                if (profile != null) {
                    tile.state = Tile.STATE_ACTIVE
                    tile.label = "Shutdown PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = profile.name
                    }
                } else {
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = "Shutdown PC"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = "No PC set"
                    }
                }
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        scope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            if (profile == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(applicationContext, "No default PC profile configured in Lazy Assistant", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.updateTile()
            }

            val result = pcClient.executePowerAction(profile, PowerAction.SHUTDOWN, 0)
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    Toast.makeText(applicationContext, "⚡ Shutdown initiated on ${profile.name}", Toast.LENGTH_SHORT).show()
                } else {
                    val err = result.exceptionOrNull()?.message ?: "Failed"
                    Toast.makeText(applicationContext, "⚠️ Shutdown failed: $err", Toast.LENGTH_SHORT).show()
                }
                tile.state = Tile.STATE_ACTIVE
                tile.updateTile()
            }
        }
    }
}
