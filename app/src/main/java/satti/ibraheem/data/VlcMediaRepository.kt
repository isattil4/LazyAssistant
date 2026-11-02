package satti.ibraheem.data

import kotlinx.coroutines.flow.Flow
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcClient

class VlcMediaRepository(private val vlcClient: VlcClient = VlcClient()) {

    suspend fun getStatus(profile: PcProfile): VlcStatus {
        return vlcClient.getStatus(profile)
    }

    suspend fun sendCommand(
        profile: PcProfile,
        command: String,
        params: Map<String, String> = emptyMap()
    ): Result<VlcStatus> {
        return vlcClient.sendCommand(profile, command, params)
    }

    suspend fun getPlaylist(profile: PcProfile): Result<List<VlcPlaylistItem>> {
        return vlcClient.getPlaylist(profile)
    }

    fun streamVlcEvents(profile: PcProfile): Flow<VlcStatus> {
        return vlcClient.streamVlcEvents(profile)
    }
}
