package satti.ibraheem.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus

internal interface VlcSessionHost {
    val scope: CoroutineScope
    val mediaRepo: VlcMediaRepository
    val statusFlow: MutableStateFlow<VlcStatus>
    val playlistFlow: MutableStateFlow<List<VlcPlaylistItem>>
    val isLoadingPlaylist: MutableStateFlow<Boolean>
    val mediaBrowseResult: MutableStateFlow<VlcMediaBrowseResult>
    val isBrowsingMedia: MutableStateFlow<Boolean>
    val isLaunchingVlc: MutableStateFlow<Boolean>
    val commandErrors: MutableSharedFlow<String>
    val clockMs: () -> Long

    val currentStatus: VlcStatus get() = statusFlow.value
    val activeProfile: PcProfile?
    val isSimulatedMode: Boolean
    val isCompanionOnline: Boolean
    val isStreamActive: Boolean
    val seekSeconds: Int
    val canCancelEndAction: Boolean

    fun cacheActiveProfile(profile: PcProfile)
    fun getIdentity(): Pair<String, String>
    fun setIdentity(id: String, name: String)
    suspend fun resolveDefaultProfile(): PcProfile?
    suspend fun ensureDeviceIdentity(): Pair<String, String>

    fun updateStatus(status: VlcStatus)
    fun mutateStatus(transform: (VlcStatus) -> VlcStatus)

    fun syncEndActionNotification(endAction: VlcEndActionState)
    fun syncNotification()
    fun clearMediaNotification()
    fun ensureTickerState()
    fun fetchPlaylist()

    fun emitCommandError(message: String)
    fun reportMissingProfile(command: String)
    fun reportVlcCommandFailure(command: String, profile: PcProfile, err: Throwable)
    fun dispatchVlcCommand(
        command: String,
        params: Map<String, String> = emptyMap(),
        forceApplyStatus: Boolean = false,
        onComplete: (() -> Unit)? = null,
        expectedGeneration: Long = currentStatusGeneration(),
        afterSend: (suspend (PcProfile) -> Unit)? = null
    )
    suspend fun refreshStatusAfterCommand(
        profile: PcProfile,
        delayMs: Long,
        refreshPlaylist: Boolean = false,
        onlyIfNoError: Boolean = false,
        expectedGeneration: Long = currentStatusGeneration()
    )
    fun withDefaultProfile(
        emitMissingError: Boolean = true,
        onMissingProfile: (suspend (String) -> Unit)? = null,
        block: suspend (PcProfile, String, String) -> Unit
    )

    fun currentStatusGeneration(): Long = 0L
    fun advanceStatusGeneration(): Long = 0L
    fun updateStatusIfCurrent(expectedGeneration: Long, status: VlcStatus) {
        if (expectedGeneration == currentStatusGeneration()) updateStatus(status)
    }
    fun markSeekCooldown()
    fun clearRateCooldown()
}
