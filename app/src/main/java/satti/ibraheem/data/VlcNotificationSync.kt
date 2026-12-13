package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcArtworkRepository
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.service.PowerSyncForegroundService
import satti.ibraheem.service.VlcMediaNotificationManager

internal class VlcNotificationSync(
    private val appContext: Context,
    private val host: VlcSessionHost
) {
    private var lastNotifiedStatus: VlcStatus? = null
    private var lastNotifiedSeekSeconds: Int = -1
    private var lastNotifiedEndAction: VlcEndActionState? = null
    private var lastNotifiedEndActionCanCancel: Boolean? = null

    fun syncIfNeeded(mergedStatus: VlcStatus) {
        val previous = lastNotifiedStatus
        if (!mergedStatus.isConnected) {
            if (previous?.isConnected == true) {
                clearMediaNotification()
            }
            return
        }
        if (VlcStatusMerger.shouldSyncNotification(
                previous = previous,
                next = mergedStatus,
                lastNotifiedSeekSeconds = lastNotifiedSeekSeconds,
                seekSeconds = host.seekSeconds
            )
        ) {
            syncNotification()
        }
    }

    fun clearMediaNotification() {
        lastNotifiedStatus = null
        VlcMediaNotificationManager.cancelNotification(appContext)
    }

    fun syncEndActionNotification(endAction: VlcEndActionState) {
        val canCancel = host.canCancelEndAction
        if (lastNotifiedEndAction == endAction && lastNotifiedEndActionCanCancel == canCancel) return
        lastNotifiedEndAction = endAction
        lastNotifiedEndActionCanCancel = canCancel
        val pcName = host.activeProfile?.name ?: if (host.isSimulatedMode) DemoSimulationDefaults.demoProfile.name else null
        PowerScheduleNotificationManager.syncVlcEndActionNotification(
            context = appContext,
            endAction = endAction,
            pcName = pcName,
            canCancel = canCancel
        )
        if (endAction.armed && !host.isSimulatedMode && host.activeProfile != null) {
            PowerSyncForegroundService.syncServiceState(appContext)
        }
    }

    fun syncNotification() {
        host.scope.launch {
            val status = host.currentStatus
            val simulated = host.isSimulatedMode
            val profile = host.activeProfile
                ?: if (simulated) DemoSimulationDefaults.demoProfile else host.resolveDefaultProfile()
            val (devId, devName) = host.ensureDeviceIdentity()
            val artwork = if (status.isConnected && profile != null) {
                VlcArtworkRepository.getInstance(appContext).loadArtwork(
                    profile = profile,
                    vlcStatus = status,
                    isSimulatedMode = simulated,
                    deviceId = devId,
                    deviceName = devName
                )
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                val latestStatus = host.currentStatus
                val seekSec = host.seekSeconds
                if (latestStatus.isConnected && profile != null) {
                    lastNotifiedStatus = latestStatus
                    lastNotifiedSeekSeconds = seekSec
                    VlcMediaNotificationManager.updateNotification(
                        context = appContext,
                        vlcStatus = latestStatus,
                        profile = profile,
                        seekSeconds = seekSec,
                        artwork = if (latestStatus.artworkMediaKey == status.artworkMediaKey) artwork else null
                    )
                } else {
                    clearMediaNotification()
                }
            }
        }
    }
}
