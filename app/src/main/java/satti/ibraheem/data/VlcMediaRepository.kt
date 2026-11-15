package satti.ibraheem.data

import kotlinx.coroutines.flow.Flow
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcClient

class VlcMediaRepository(private val vlcClient: VlcClient = VlcClient()) {

    suspend fun getStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): VlcStatus {
        return vlcClient.getStatus(profile, deviceId, deviceName)
    }

    suspend fun sendCommand(
        profile: PcProfile,
        command: String,
        params: Map<String, String> = emptyMap(),
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        return vlcClient.sendCommand(profile, command, params, deviceId, deviceName)
    }

    suspend fun getPlaylist(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<VlcPlaylistItem>> {
        return vlcClient.getPlaylist(profile, deviceId, deviceName)
    }

    fun streamVlcEvents(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Flow<VlcStatus> {
        return vlcClient.streamVlcEvents(profile, deviceId, deviceName)
    }
}
