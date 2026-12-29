package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.NetworkClientProvider
import java.util.concurrent.atomic.AtomicLong

class VlcPlaybackRepository internal constructor(
    private val appContext: Context,
    private val mediaRepo: VlcMediaRepository = VlcMediaRepository(),
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statusLock = Any()
    private val statusGeneration = AtomicLong(0L)

    private val _vlcStatus = MutableStateFlow(VlcStatus())
    val vlcStatus: StateFlow<VlcStatus> = _vlcStatus.asStateFlow()

    private val _playlist = MutableStateFlow<List<VlcPlaylistItem>>(emptyList())
    val playlist: StateFlow<List<VlcPlaylistItem>> = _playlist.asStateFlow()

    private val _isLoadingPlaylist = MutableStateFlow(false)
    val isLoadingPlaylist: StateFlow<Boolean> = _isLoadingPlaylist.asStateFlow()

    private val _mediaBrowseResult = MutableStateFlow(VlcMediaBrowseResult())
    val mediaBrowseResult: StateFlow<VlcMediaBrowseResult> = _mediaBrowseResult.asStateFlow()

    private val _isBrowsingMedia = MutableStateFlow(false)
    val isBrowsingMedia: StateFlow<Boolean> = _isBrowsingMedia.asStateFlow()

    private val _isLaunchingVlc = MutableStateFlow(false)
    val isLaunchingVlc: StateFlow<Boolean> = _isLaunchingVlc.asStateFlow()

    private val _commandErrors = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val commandErrors: SharedFlow<String> = _commandErrors.asSharedFlow()

    @Volatile
    var activeProfile: PcProfile? = null
        private set

    @Volatile
    var isSimulatedMode: Boolean = false
        private set

    @Volatile
    private var companionOnline: Boolean = true

    @Volatile
    var seekSeconds: Int = 10
        private set

    @Volatile
    var deviceId: String = ""
        private set

    @Volatile
    var deviceName: String = ""
        private set

    @Volatile
    var canCancelEndAction: Boolean = true
        private set

    private val sessionHost: VlcSessionHost = VlcPlaybackSessionHost(
        scope = scope,
        mediaRepo = mediaRepo,
        statusFlow = _vlcStatus,
        playlistFlow = _playlist,
        isLoadingPlaylist = _isLoadingPlaylist,
        mediaBrowseResult = _mediaBrowseResult,
        isBrowsingMedia = _isBrowsingMedia,
        isLaunchingVlc = _isLaunchingVlc,
        commandErrors = _commandErrors,
        clockMs = clockMs,
        activeProfileProvider = { activeProfile },
        cacheActiveProfileCallback = { activeProfile = it },
        isSimulatedModeProvider = { isSimulatedMode },
        isCompanionOnlineProvider = { companionOnline },
        isStreamActiveProvider = { streamManager.isStreamActive() },
        seekSecondsProvider = { seekSeconds },
        canCancelEndActionProvider = { canCancelEndAction },
        identityProvider = { deviceId to deviceName },
        identitySetter = { id, name ->
            deviceId = id
            deviceName = name
        },
        commandDispatcherProvider = { commandDispatcher },
        notificationSyncProvider = { notificationSync },
        transportActionsProvider = { transportActions },
        updateStatusCallback = ::updateStatus,
        updateStatusIfCurrentCallback = ::updateStatusIfCurrent,
        currentStatusGenerationProvider = { statusGeneration.get() },
        advanceStatusGenerationCallback = { synchronized(statusLock) { statusGeneration.incrementAndGet() } },
        mutateStatusCallback = ::updateStatusState,
        ensureTickerCallback = ::ensureTickerState
    )

    private val streamManager: VlcStreamManager = VlcStreamManager(sessionHost)
    private val notificationSync: VlcNotificationSync = VlcNotificationSync(appContext, sessionHost)
    private val simulationController: VlcSimulationController = VlcSimulationController(
        scope = scope,
        currentStatus = { _vlcStatus.value },
        currentPlaylist = { _playlist.value },
        currentBrowse = { _mediaBrowseResult.value },
        applyStatus = ::updateStatus,
        applyPlaylist = { _playlist.value = it },
        applyBrowseResult = { _mediaBrowseResult.value = it },
        syncEndActionNotification = notificationSync::syncEndActionNotification,
        clearNotification = notificationSync::clearMediaNotification,
        refreshTicker = ::ensureTickerState,
        refreshMediaNotification = ::syncNotification
    )

    private val commandDispatcher: VlcCommandDispatcher = VlcCommandDispatcher(
        appContext = appContext,
        host = sessionHost,
        onSimulationFetchPlaylist = { simulationController.fetchPlaylist() },
        onSimulationPlayItem = { simulationController.playPlaylistItem(it) },
        onSimulationRemoveItem = { simulationController.removePlaylistItem(it) },
        onSimulationClearPlaylist = { simulationController.clearPlaylist() }
    )

    init {
        NetworkClientProvider.init(appContext)
    }

    private val volumeSynchronizer: VlcVolumeSynchronizer = VlcVolumeSynchronizer(sessionHost)
    val reconnectionState: StateFlow<ReconnectionState> = streamManager.reconnectionState

    private val playbackTicker: VlcPlaybackTicker = VlcPlaybackTicker(
        scope = scope,
        currentStatus = { _vlcStatus.value },
        advanceSecond = {
            var finished = false
            updateStatusState { s ->
                if (!s.isConnected || s.state != PlaybackState.PLAYING || s.lengthSeconds <= 0) {
                    return@updateStatusState s
                }
                val nextTime = (s.timeSeconds + 1).coerceAtMost(s.lengthSeconds)
                finished = nextTime >= s.lengthSeconds
                s.copy(
                    timeSeconds = nextTime,
                    positionPercent = nextTime.toFloat() / s.lengthSeconds,
                    state = if (finished) PlaybackState.STOPPED else s.state
                )
            }
            finished
        },
        onPlaybackFinished = {
            notificationSync.clearMediaNotification()
            if (isSimulatedMode) simulationController.onSimulatedPlaybackFinished()
        }
    )

    private val nextEpisodeResolver: VlcNextEpisodeResolver = VlcNextEpisodeResolver(sessionHost)
    private val resumeCoordinator: VlcResumeCoordinator = VlcResumeCoordinator(sessionHost, simulationController)
    private val mediaSessionActions: VlcMediaSessionActions = VlcMediaSessionActions(
        appContext = appContext,
        host = sessionHost,
        simulationController = simulationController,
        nextEpisodeResolver = nextEpisodeResolver,
        resumeCoordinator = resumeCoordinator
    )
    private val trackToolsActions: VlcTrackToolsActions = VlcTrackToolsActions(sessionHost)
    private val transportActions: VlcTransportActions = VlcTransportActions(
        host = sessionHost,
        simulationController = simulationController,
        commandDispatcher = commandDispatcher,
        volumeSynchronizer = volumeSynchronizer,
        notificationSync = notificationSync,
        ensureTickerState = ::ensureTickerState
    )

    fun setDeviceIdentity(id: String, name: String) {
        if (id.isNotBlank()) deviceId = id
        if (name.isNotBlank()) deviceName = name
        CompanionHttpHelper.setDefaultDeviceIdentity(deviceId, deviceName)
    }

    fun setCompanionOnline(online: Boolean) {
        companionOnline = online
        if (!online) {
            streamManager.stopStream()
        }
    }

    fun setSupportsAtomicRepeatMode(supported: Boolean) {
        trackToolsActions.setSupportsAtomicRepeatMode(supported)
    }

    suspend fun resolveActiveOrDefaultProfile(): PcProfile? = commandDispatcher.resolveDefaultProfile()

    private fun updateStatusState(transform: (VlcStatus) -> VlcStatus) {
        synchronized(statusLock) {
            _vlcStatus.update(transform)
        }
    }

    private fun resetSessionSyncState() {
        volumeSynchronizer.reset()
        trackToolsActions.resetPendingStates()
        trackToolsActions.setSupportsAtomicRepeatMode(false)
        transportActions.resetCooldowns()
        nextEpisodeResolver.resetNextEpisodeFallback()
    }

    fun setActiveProfile(profile: PcProfile?, simulated: Boolean) {
        if (activeProfile == profile && isSimulatedMode == simulated) return
        val wasSimulated = isSimulatedMode
        val profileIdChanged = activeProfile?.id != profile?.id
        activeProfile = profile
        isSimulatedMode = simulated

        if (simulated) {
            resetSessionSyncState()
            if (!wasSimulated) simulationController.onEnterSimulation()
            return
        }
        canCancelEndAction = profile?.isGuest != true
        if (wasSimulated) {
            resetSessionSyncState()
            simulationController.onExitSimulation()
            updateStatus(VlcStatus())
            return
        }
        if (profileIdChanged) {
            resetSessionSyncState()
            _playlist.value = emptyList()
            _mediaBrowseResult.value = VlcMediaBrowseResult()
            _isBrowsingMedia.value = false
            _isLaunchingVlc.value = false
        }
        if (profile == null) {
            notificationSync.syncEndActionNotification(VlcEndActionState())
        } else if (_vlcStatus.value.endAction.armed) {
            notificationSync.syncEndActionNotification(_vlcStatus.value.endAction)
        }
        ensureTickerState()
    }

    fun setCanCancelEndAction(canCancel: Boolean) {
        if (canCancelEndAction == canCancel) return
        canCancelEndAction = canCancel
        if (_vlcStatus.value.endAction.armed) {
            notificationSync.syncEndActionNotification(_vlcStatus.value.endAction)
        }
    }

    fun cycleDemoShowcase(): DemoVlcSampleMode = simulationController.cycleShowcaseSample()
    fun resetDemoSimulation() { if (isSimulatedMode) simulationController.onEnterSimulation() }

    fun setSeekSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 300)
        if (seekSeconds != clamped) {
            seekSeconds = clamped
            syncNotification()
        }
    }

    fun updateStatus(status: VlcStatus) = applyStatus(status, expectedGeneration = null)

    internal fun updateStatusIfCurrent(expectedGeneration: Long, status: VlcStatus) =
        applyStatus(status, expectedGeneration = expectedGeneration)

    private fun applyStatus(status: VlcStatus, expectedGeneration: Long?) {
        val mergedStatus: VlcStatus
        synchronized(statusLock) {
            if (expectedGeneration != null && statusGeneration.get() != expectedGeneration) return
            val previousStatus = _vlcStatus.value
            val rawMerged = VlcStatusMerger.merge(
                current = previousStatus,
                incoming = status,
                keepPendingVideoTools = trackToolsActions.shouldKeepPendingVideoTools(status),
                keepPendingPlaybackModes = trackToolsActions.shouldKeepPendingPlaybackModes(status),
                keepPendingVolume = volumeSynchronizer.shouldKeepPendingVolume(status),
                keepPendingSubtitleScale = trackToolsActions.shouldKeepPendingSubtitleScale(status),
                keepPendingPlayState = transportActions.shouldKeepPendingPlayState(status),
                keepPendingSeek = transportActions.shouldKeepPendingSeek(status),
                keepPendingFullscreen = transportActions.shouldKeepPendingFullscreen(status),
                keepPendingRate = transportActions.shouldKeepPendingRate(status)
            )
            resumeCoordinator.syncDismissedResumeForTransition(previousStatus, rawMerged)
            var candidate = if (rawMerged.resumeState != null && resumeCoordinator.shouldSuppressResume(rawMerged)) {
                rawMerged.copy(resumeState = null)
            } else {
                rawMerged
            }
            if (candidate.nextEpisode == null && candidate.hasActiveMedia) {
                VlcEpisodeUtils.resolveNextEpisodeFromBrowse(candidate, _mediaBrowseResult.value)?.let { matched ->
                    candidate = candidate.copy(nextEpisode = matched)
                }
            }
            _vlcStatus.value = candidate
            mergedStatus = candidate
        }
        if (!mergedStatus.hasActiveMedia) {
            nextEpisodeResolver.resetNextEpisodeFallback()
            resumeCoordinator.resetDismissedResume()
        } else if (mergedStatus.nextEpisode == null) {
            nextEpisodeResolver.ensureNextEpisodeFromAllowedFoldersIfNeeded(mergedStatus)
        }
        ensureTickerState()
        notificationSync.syncEndActionNotification(mergedStatus.endAction)
        notificationSync.syncIfNeeded(mergedStatus)
    }

    fun updateEndActionFromSystemEvent(endAction: VlcEndActionState) {
        updateStatusState { it.copy(endAction = endAction) }
        notificationSync.syncEndActionNotification(endAction)
    }

    fun markDisconnected() {
        updateStatusState { it.copy(isConnected = false, latencyMs = null) }
        ensureTickerState()
        notificationSync.syncIfNeeded(_vlcStatus.value)
    }

    private fun ensureTickerState() = playbackTicker.syncWithStatus(_vlcStatus.value)
    fun syncNotification() = notificationSync.syncNotification()

    fun dispatchNotificationAction(action: String, seekSeconds: Int, onComplete: () -> Unit) =
        transportActions.dispatchNotificationAction(action, seekSeconds, onComplete)

    fun togglePlayPause() = transportActions.togglePlayPause()
    fun stop() = transportActions.stop()
    fun next() = transportActions.next()
    fun previous() = transportActions.previous()
    fun seekDelta(deltaSeconds: Int) = transportActions.seekDelta(deltaSeconds)
    fun seekPosition(fraction: Float) = transportActions.seekPosition(fraction)
    fun seekToSeconds(seconds: Long) = transportActions.seekToSeconds(seconds)
    internal fun isVolumeDispatchPending(): Boolean = volumeSynchronizer.isDispatchPending()
    fun setVolume(percent: Int) = transportActions.setVolume(percent)
    fun stepVolume(deltaPercent: Int) = transportActions.stepVolume(deltaPercent)
    fun toggleShuffle() = trackToolsActions.toggleShuffle()
    fun cycleRepeatMode() = trackToolsActions.cycleRepeatMode()
    fun toggleFullscreen() = transportActions.toggleFullscreen()
    fun setPlaybackRate(rate: Float) = transportActions.setPlaybackRate(rate)

    fun fetchPlaylist() = commandDispatcher.fetchPlaylist()
    fun playPlaylistItem(itemId: String) = commandDispatcher.playPlaylistItem(itemId)
    fun removePlaylistItem(itemId: String) = commandDispatcher.removePlaylistItem(itemId)
    fun clearPlaylist() = commandDispatcher.clearPlaylist()

    fun setAudioTrack(trackId: Int) = trackToolsActions.setAudioTrack(trackId)
    fun setSubtitleTrack(trackId: Int) = trackToolsActions.setSubtitleTrack(trackId)
    fun setSubtitleScale(scalePercent: Int) = trackToolsActions.setSubtitleScale(scalePercent)
    fun stepSubtitleScale(deltaPercent: Int) = trackToolsActions.stepSubtitleScale(deltaPercent)
    fun resetSubtitleScale() = trackToolsActions.resetSubtitleScale()
    fun setAspectRatio(ratio: String) = trackToolsActions.setAspectRatio(ratio)
    fun cycleAspectRatio() = trackToolsActions.cycleAspectRatio()
    fun cycleCrop() = trackToolsActions.cycleCrop()
    fun resetCrop() = trackToolsActions.resetCrop()

    fun launchVlc(onResult: ((Boolean, String) -> Unit)? = null) = mediaSessionActions.launchVlc(onResult)
    fun browseMedia(folder: String? = null) = mediaSessionActions.browseMedia(folder)
    fun removeRecentMedia(target: String, mediaType: String) = mediaSessionActions.removeRecentMedia(target, mediaType)
    fun clearRecentMedia() = mediaSessionActions.clearRecentMedia()

    fun openMedia(
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        onResult: ((Boolean, String) -> Unit)? = null
    ) = mediaSessionActions.openMedia(path, url, enqueue, onResult)

    fun queueFolderMedia(
        folderPath: String,
        mediaKind: String = "all",
        onResult: ((Boolean, String) -> Unit)? = null
    ) = mediaSessionActions.queueFolder(folderPath, mediaKind, onResult)

    fun clearResumeMarker(
        target: String = "",
        filename: String = "",
        title: String = "",
        onResult: ((Boolean, String) -> Unit)? = null
    ) = mediaSessionActions.clearResumeMarker(target, filename, title, onResult)

    fun loadSubtitle(path: String, onResult: ((Boolean, String) -> Unit)? = null) =
        mediaSessionActions.loadSubtitle(path, onResult)

    fun resumeSavedPlayback(onResult: ((Boolean, String) -> Unit)? = null) =
        resumeCoordinator.resumeSavedPlayback(onResult)

    fun dismissResumePrompt() = resumeCoordinator.dismissResumePrompt()

    fun armEndAction(
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        onResult: ((Boolean, String) -> Unit)? = null
    ) = mediaSessionActions.armEndAction(action, mode, graceSeconds, onResult)

    fun cancelEndAction(onResult: ((Boolean, String) -> Unit)? = null) = mediaSessionActions.cancelEndAction(onResult)
    suspend fun cancelEndActionAndAwait(): Result<String> = mediaSessionActions.cancelEndActionAndAwait()
    fun cancelEndActionFromNotification(onComplete: () -> Unit) = mediaSessionActions.cancelEndActionFromNotification(onComplete)

    fun resetReconnection() = streamManager.resetReconnection()

    fun startStream(profile: PcProfile, onStatus: (VlcStatus) -> Unit, onError: (String) -> Unit) =
        streamManager.startStream(profile, isSimulatedMode, onStatus, onError)

    fun isEventStreamActive(): Boolean = streamManager.isStreamActive() && _vlcStatus.value.isConnected
    fun stopStream() = streamManager.stopStream()

    fun close() {
        streamManager.stopStream()
        trackToolsActions.close()
        volumeSynchronizer.reset()
        nextEpisodeResolver.resetNextEpisodeFallback()
        scope.cancel()
    }

    companion object {
        @Volatile
        private var INSTANCE: VlcPlaybackRepository? = null

        fun getInstance(context: Context): VlcPlaybackRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: VlcPlaybackRepository(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }
}
