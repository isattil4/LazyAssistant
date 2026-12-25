package satti.ibraheem.data

import okhttp3.OkHttpClient
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.network.CompanionStatusResult
import satti.ibraheem.network.CompanionUpdateCheckResult
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.WakeOnLanUtil

class PcSystemRepository(
    private val client: PcCompanionClient = PcCompanionClient()
) {
    fun createSubnetProbeClient(expectedServerFingerprint: String?): OkHttpClient =
        client.createSubnetProbeClient(expectedServerFingerprint)

    suspend fun checkStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): CompanionStatusResult {
        return client.checkStatus(profile, deviceId, deviceName)
    }

    suspend fun probeStatus(
        host: String,
        port: Int,
        useHttps: Boolean,
        authToken: String = "",
        deviceId: String = "",
        deviceName: String = "",
        expectedServerFingerprint: String? = null,
        probeClient: OkHttpClient? = null
    ): CompanionStatusResult {
        return client.probeStatus(
            host = host,
            port = port,
            useHttps = useHttps,
            authToken = authToken,
            deviceId = deviceId,
            deviceName = deviceName,
            expectedServerFingerprint = expectedServerFingerprint,
            probeClient = probeClient
        )
    }

    suspend fun checkCompanionUpdates(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<CompanionUpdateCheckResult> {
        return client.checkCompanionUpdates(profile, deviceId, deviceName)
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

    suspend fun cancelScheduledShutdown(profile: PcProfile, action: PowerAction? = null): Result<String> {
        return client.cancelScheduledShutdown(profile, action)
    }

    suspend fun executeSystemMediaAction(
        profile: PcProfile,
        action: SystemMediaAction
    ): Result<String> {
        return client.executeSystemMediaAction(profile, action)
    }

    suspend fun sendWakeOnLan(
        macAddress: String,
        hostIp: String = "",
        subnetPrefixLength: Int = 24
    ): Result<String> {
        return WakeOnLanUtil.sendWakeOnLan(
            macAddress = macAddress,
            hostIp = hostIp,
            subnetPrefixLength = subnetPrefixLength
        )
    }

    suspend fun pairDevice(
        profile: PcProfile,
        pin: String,
        deviceId: String,
        deviceName: String,
        role: String = "",
        sig: String = "",
        ts: Long = 0L,
        certFp: String = ""
    ): Result<satti.ibraheem.model.PairResult> {
        return client.pairDevice(profile, pin, deviceId, deviceName, role, sig, ts, certFp)
    }

    suspend fun getClients(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<satti.ibraheem.model.ConnectedClient>> {
        return client.getClients(profile, deviceId, deviceName)
    }

    suspend fun revokeClient(
        profile: PcProfile,
        targetDeviceId: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Boolean> {
        return client.revokeClient(profile, targetDeviceId, deviceId, deviceName)
    }

    suspend fun fetchInviteQr(
        profile: PcProfile,
        role: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<String> {
        return client.fetchInviteQr(profile, role, deviceId, deviceName)
    }

    fun streamSystemEvents(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): kotlinx.coroutines.flow.Flow<satti.ibraheem.model.SystemBroadcastEvent> {
        return client.streamSystemEvents(profile, deviceId, deviceName)
    }
}
