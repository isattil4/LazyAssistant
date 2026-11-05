package satti.ibraheem.data

import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.network.CompanionStatusResult
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.WakeOnLanUtil

class PcSystemRepository(
    private val client: PcCompanionClient = PcCompanionClient()
) {
    suspend fun checkStatus(profile: PcProfile): CompanionStatusResult {
        return client.checkStatus(profile)
    }

    suspend fun getSystemAudio(profile: PcProfile): Result<SystemAudioStatus> {
        return client.getSystemAudio(profile)
    }

    suspend fun setSystemVolume(profile: PcProfile, volumePercent: Int): Result<Int> {
        return client.setSystemVolume(profile, volumePercent)
    }

    suspend fun toggleMute(profile: PcProfile, isMuted: Boolean): Result<Boolean> {
        return client.toggleMute(profile, isMuted)
    }

    suspend fun getDisplayBrightness(profile: PcProfile): Result<Int> {
        return client.getDisplayBrightness(profile)
    }

    suspend fun getDisplayBrightnessStatus(profile: PcProfile): Result<satti.ibraheem.model.DisplayBrightnessState> {
        return client.getDisplayBrightnessStatus(profile)
    }

    suspend fun setDisplayBrightness(profile: PcProfile, brightnessPercent: Int, displayId: String? = null): Result<Int> {
        return client.setDisplayBrightness(profile, brightnessPercent, displayId)
    }

    suspend fun executePowerAction(
        profile: PcProfile,
        action: PowerAction,
        delaySeconds: Int = 0
    ): Result<String> {
        return client.executePowerAction(profile, action, delaySeconds)
    }

    suspend fun cancelScheduledShutdown(profile: PcProfile): Result<String> {
        return client.cancelScheduledShutdown(profile)
    }

    suspend fun executeSystemMediaAction(
        profile: PcProfile,
        action: SystemMediaAction
    ): Result<String> {
        return client.executeSystemMediaAction(profile, action)
    }

    suspend fun sendWakeOnLan(macAddress: String): Result<String> {
        return WakeOnLanUtil.sendWakeOnLan(macAddress)
    }
}
