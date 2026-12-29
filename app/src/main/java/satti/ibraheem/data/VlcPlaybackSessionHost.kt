package satti.ibraheem.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus

internal class VlcPlaybackSessionHost(
    override val scope: CoroutineScope,
    override val mediaRepo: VlcMediaRepository,
    override val statusFlow: MutableStateFlow<VlcStatus>,
    override val playlistFlow: MutableStateFlow<List<VlcPlaylistItem>>,
    override val isLoadingPlaylist: MutableStateFlow<Boolean>,
    override val mediaBrowseResult: MutableStateFlow<VlcMediaBrowseResult>,
    override val isBrowsingMedia: MutableStateFlow<Boolean>,
    override val isLaunchingVlc: MutableStateFlow<Boolean>,
    override val commandErrors: MutableSharedFlow<String>,
    override val clockMs: () -> Long,
    private val activeProfileProvider: () -> PcProfile?,
    private val cacheActiveProfileCallback: (PcProfile) -> Unit,
    private val isSimulatedModeProvider: () -> Boolean,
    private val isCompanionOnlineProvider: () -> Boolean,
    private val isStreamActiveProvider: () -> Boolean,
    private val seekSecondsProvider: () -> Int,
    private val canCancelEndActionProvider: () -> Boolean,
    private val identityProvider: () -> Pair<String, String>,
    private val identitySetter: (String, String) -> Unit,
    private val commandDispatcherProvider: () -> VlcCommandDispatcher,
    private val notificationSyncProvider: () -> VlcNotificationSync,
    private val transportActionsProvider: () -> VlcTransportActions,
    private val updateStatusCallback: (VlcStatus) -> Unit,
    private val updateStatusIfCurrentCallback: (Long, VlcStatus) -> Unit,
    private val currentStatusGenerationProvider: () -> Long,
    private val advanceStatusGenerationCallback: () -> Long,
    private val mutateStatusCallback: ((VlcStatus) -> VlcStatus) -> Unit,
    private val ensureTickerCallback: () -> Unit
) : VlcSessionHost {
    override val activeProfile: PcProfile? get() = activeProfileProvider()
    override val isSimulatedMode: Boolean get() = isSimulatedModeProvider()
    override val isCompanionOnline: Boolean get() = isCompanionOnlineProvider()
    override val isStreamActive: Boolean get() = isStreamActiveProvider()
    override val seekSeconds: Int get() = seekSecondsProvider()
    override val canCancelEndAction: Boolean get() = canCancelEndActionProvider()

    override fun cacheActiveProfile(profile: PcProfile) = cacheActiveProfileCallback(profile)
    override fun getIdentity(): Pair<String, String> = identityProvider()
    override fun setIdentity(id: String, name: String) = identitySetter(id, name)

    override suspend fun resolveDefaultProfile(): PcProfile? =
        commandDispatcherProvider().resolveDefaultProfile()

    override suspend fun ensureDeviceIdentity(): Pair<String, String> =
        commandDispatcherProvider().ensureDeviceIdentity()

    override fun updateStatus(status: VlcStatus) = updateStatusCallback(status)
    override fun mutateStatus(transform: (VlcStatus) -> VlcStatus) = mutateStatusCallback(transform)

    override fun syncEndActionNotification(endAction: VlcEndActionState) =
        notificationSyncProvider().syncEndActionNotification(endAction)

    override fun syncNotification() = notificationSyncProvider().syncNotification()
    override fun clearMediaNotification() = notificationSyncProvider().clearMediaNotification()
    override fun ensureTickerState() = ensureTickerCallback()
    override fun fetchPlaylist() = commandDispatcherProvider().fetchPlaylist()

    override fun emitCommandError(message: String) {
        commandErrors.tryEmit(message)
    }

    override fun reportMissingProfile(command: String) =
        commandDispatcherProvider().reportMissingProfile(command)

    override fun reportVlcCommandFailure(command: String, profile: PcProfile, err: Throwable) =
        commandDispatcherProvider().reportVlcCommandFailure(command, profile, err)

    override fun dispatchVlcCommand(
        command: String,
        params: Map<String, String>,
        forceApplyStatus: Boolean,
        onComplete: (() -> Unit)?,
        expectedGeneration: Long,
        afterSend: (suspend (PcProfile) -> Unit)?
    ) = commandDispatcherProvider().dispatchVlcCommand(
        command,
        params,
        forceApplyStatus,
        onComplete,
        expectedGeneration,
        afterSend
    )

    override suspend fun refreshStatusAfterCommand(
        profile: PcProfile,
        delayMs: Long,
        refreshPlaylist: Boolean,
        onlyIfNoError: Boolean,
        expectedGeneration: Long
    ) = commandDispatcherProvider().refreshStatusAfterCommand(
        profile,
        delayMs,
        refreshPlaylist,
        onlyIfNoError,
        expectedGeneration
    )

    override fun withDefaultProfile(
        emitMissingError: Boolean,
        onMissingProfile: (suspend (String) -> Unit)?,
        block: suspend (PcProfile, String, String) -> Unit
    ) = commandDispatcherProvider().withDefaultProfile(emitMissingError, onMissingProfile, block)

    override fun currentStatusGeneration(): Long = currentStatusGenerationProvider()
    override fun advanceStatusGeneration(): Long = advanceStatusGenerationCallback()
    override fun updateStatusIfCurrent(expectedGeneration: Long, status: VlcStatus) =
        updateStatusIfCurrentCallback(expectedGeneration, status)

    override fun markSeekCooldown() = transportActionsProvider().markSeekCooldown()
    override fun clearRateCooldown() = transportActionsProvider().clearRateCooldown()
}
