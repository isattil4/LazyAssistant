package satti.ibraheem.data

import kotlinx.coroutines.flow.Flow
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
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

    suspend fun setVlcEndAction(
        profile: PcProfile,
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcEndActionState> {
        return vlcClient.setVlcEndAction(profile, action, mode, graceSeconds, deviceId, deviceName)
    }

    suspend fun cancelVlcEndAction(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcEndActionState> {
        return vlcClient.cancelVlcEndAction(profile, deviceId, deviceName)
    }

    suspend fun launchVlc(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ) = vlcClient.launchVlc(profile, deviceId, deviceName)

    suspend fun browseMedia(
        profile: PcProfile,
        folder: String? = null,
        deviceId: String = "",
        deviceName: String = ""
    ) = vlcClient.browseMedia(profile, folder, deviceId, deviceName)

    suspend fun removeRecentMedia(
        profile: PcProfile,
        target: String? = null,
        mediaType: String? = null,
        clearAll: Boolean = false,
        deviceId: String = "",
        deviceName: String = ""
    ) = vlcClient.removeRecentMedia(profile, target, mediaType, clearAll, deviceId, deviceName)

    suspend fun openMedia(
        profile: PcProfile,
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        return vlcClient.openMedia(profile, path, url, enqueue, deviceId, deviceName)
    }

    suspend fun loadSubtitle(
        profile: PcProfile,
        path: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        return vlcClient.loadSubtitle(profile, path, deviceId, deviceName)
    }

    suspend fun resumeVlcPlayback(
        profile: PcProfile,
        timeSeconds: Long,
        audioTrackId: Int? = null,
        subtitleTrackId: Int? = null,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        return vlcClient.resumeVlcPlayback(profile, timeSeconds, audioTrackId, subtitleTrackId, deviceId, deviceName)
    }

    suspend fun dismissVlcResume(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Unit> {
        return vlcClient.dismissVlcResume(profile, deviceId, deviceName)
    }

    suspend fun queueFolderMedia(
        profile: PcProfile,
        path: String,
        mediaKind: String = "all",
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Int> {
        return vlcClient.queueFolderMedia(profile, path, mediaKind, deviceId, deviceName)
    }

    suspend fun clearResumeMarker(
        profile: PcProfile,
        target: String? = null,
        filename: String? = null,
        title: String? = null,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Int> {
        return vlcClient.clearResumeMarker(profile, target, filename, title, deviceId, deviceName)
    }

    fun streamVlcEvents(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Flow<VlcStatus> {
        return vlcClient.streamVlcEvents(profile, deviceId, deviceName)
    }
}
