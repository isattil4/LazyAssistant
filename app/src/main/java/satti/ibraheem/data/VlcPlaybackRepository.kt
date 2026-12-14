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
import satti.ibraheem.service.VlcMediaReceiver

class VlcPlaybackRepository internal constructor(
    private val appContext: Context,
    private val mediaRepo: VlcMediaRepository = VlcMediaRepository(),
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statusLock = Any()

    @Volatile
    private var ignoreIncomingPlayStateUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingSeekUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingFullscreenUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingRateUntilMs: Long = 0L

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

    private val sessionHost: VlcSessionHost = object : VlcSessionHost {
        override val scope: CoroutineScope get() = this@VlcPlaybackRepository.scope
        override val mediaRepo: VlcMediaRepository get() = this@VlcPlaybackRepository.mediaRepo
        override val statusFlow: MutableStateFlow<VlcStatus> get() = _vlcStatus
        override val playlistFlow: MutableStateFlow<List<VlcPlaylistItem>> get() = _playlist
        override val isLoadingPlaylist: MutableStateFlow<Boolean> get() = _isLoadingPlaylist
        override val mediaBrowseResult: MutableStateFlow<VlcMediaBrowseResult> get() = _mediaBrowseResult
        override val isBrowsingMedia: MutableStateFlow<Boolean> get() = _isBrowsingMedia
        override val isLaunchingVlc: MutableStateFlow<Boolean> get() = _isLaunchingVlc
        override val commandErrors: MutableSharedFlow<String> get() = _commandErrors
        override val clockMs: () -> Long get() = this@VlcPlaybackRepository.clockMs
        override val activeProfile: PcProfile? get() = this@VlcPlaybackRepository.activeProfile
        override val isSimulatedMode: Boolean get() = this@VlcPlaybackRepository.isSimulatedMode
        override val isStreamActive: Boolean get() = streamManager.isStreamActive()
        override val seekSeconds: Int get() = this@VlcPlaybackRepository.seekSeconds
        override val canCancelEndAction: Boolean get() = this@VlcPlaybackRepository.canCancelEndAction

        override fun cacheActiveProfile(profile: PcProfile) {
            this@VlcPlaybackRepository.activeProfile = profile
        }

        override fun getIdentity(): Pair<String, String> = deviceId to deviceName

        override fun setIdentity(id: String, name: String) {
            deviceId = id
            deviceName = name
        }

        override suspend fun resolveDefaultProfile(): PcProfile? = commandDispatcher.resolveDefaultProfile()
        override suspend fun ensureDeviceIdentity(): Pair<String, String> = commandDispatcher.ensureDeviceIdentity()
        override fun updateStatus(status: VlcStatus) = this@VlcPlaybackRepository.updateStatus(status)
        override fun mutateStatus(transform: (VlcStatus) -> VlcStatus) = updateStatusState(transform)
        override fun syncEndActionNotification(endAction: VlcEndActionState) =
            notificationSync.syncEndActionNotification(endAction)
        override fun syncNotification() = this@VlcPlaybackRepository.syncNotification()
        override fun clearMediaNotification() = notificationSync.clearMediaNotification()
        override fun ensureTickerState() = this@VlcPlaybackRepository.ensureTickerState()
        override fun fetchPlaylist() = this@VlcPlaybackRepository.fetchPlaylist()
        override fun emitCommandError(message: String) {
            _commandErrors.tryEmit(message)
        }
        override fun reportMissingProfile(command: String) = commandDispatcher.reportMissingProfile(command)
        override fun reportVlcCommandFailure(command: String, profile: PcProfile, err: Throwable) =
            commandDispatcher.reportVlcCommandFailure(command, profile, err)
        override fun dispatchVlcCommand(
            command: String,
            params: Map<String, String>,
            forceApplyStatus: Boolean,
            onComplete: (() -> Unit)?,
            afterSend: (suspend (PcProfile) -> Unit)?
        ) = commandDispatcher.dispatchVlcCommand(command, params, forceApplyStatus, onComplete, afterSend)

        override suspend fun refreshStatusAfterCommand(
            profile: PcProfile,
            delayMs: Long,
            refreshPlaylist: Boolean,
            onlyIfNoError: Boolean
        ) = commandDispatcher.refreshStatusAfterCommand(profile, delayMs, refreshPlaylist, onlyIfNoError)

        override fun withDefaultProfile(
            emitMissingError: Boolean,
            onMissingProfile: (suspend (String) -> Unit)?,
            block: suspend (PcProfile, String, String) -> Unit
        ) = commandDispatcher.withDefaultProfile(emitMissingError, onMissingProfile, block)

        override fun markSeekCooldown() {
            ignoreIncomingSeekUntilMs = this@VlcPlaybackRepository.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }

        override fun clearRateCooldown() {
            ignoreIncomingRateUntilMs = 0L
        }
    }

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

    fun setDeviceIdentity(id: String, name: String) {
        if (id.isNotBlank()) deviceId = id
        if (name.isNotBlank()) deviceName = name
        CompanionHttpHelper.setDefaultDeviceIdentity(deviceId, deviceName)
    }

    fun setSupportsAtomicRepeatMode(supported: Boolean) {
        trackToolsActions.setSupportsAtomicRepeatMode(supported)
    }

    suspend fun resolveActiveOrDefaultProfile(): PcProfile? = commandDispatcher.resolveDefaultProfile()

    private inline fun updateStatusState(transform: (VlcStatus) -> VlcStatus) {
        synchronized(statusLock) {
            _vlcStatus.update(transform)
        }
    }

    private fun resetTransportCooldowns() {
        ignoreIncomingPlayStateUntilMs = 0L
        ignoreIncomingSeekUntilMs = 0L
        ignoreIncomingFullscreenUntilMs = 0L
        ignoreIncomingRateUntilMs = 0L
    }

    private inline fun isWithinTransportCooldown(
        untilMs: Long,
        incoming: VlcStatus,
        clear: () -> Unit
    ): Boolean {
        if (!incoming.isConnected) return false
        if (clockMs() < untilMs) return true
        clear()
        return false
    }

    private fun resetSessionSyncState() {
        volumeSynchronizer.reset()
        trackToolsActions.resetPendingStates()
        trackToolsActions.setSupportsAtomicRepeatMode(false)
        resetTransportCooldowns()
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

    fun updateStatus(status: VlcStatus) {
        val mergedStatus: VlcStatus
        synchronized(statusLock) {
            val previousStatus = _vlcStatus.value
            val rawMerged = VlcStatusMerger.merge(
                current = previousStatus,
                incoming = status,
                keepPendingVideoTools = trackToolsActions.shouldKeepPendingVideoTools(status),
                keepPendingPlaybackModes = trackToolsActions.shouldKeepPendingPlaybackModes(status),
                keepPendingVolume = volumeSynchronizer.shouldKeepPendingVolume(status),
                keepPendingSubtitleScale = trackToolsActions.shouldKeepPendingSubtitleScale(status),
                keepPendingPlayState = isWithinTransportCooldown(ignoreIncomingPlayStateUntilMs, status) {
                    ignoreIncomingPlayStateUntilMs = 0L
                },
                keepPendingSeek = isWithinTransportCooldown(ignoreIncomingSeekUntilMs, status) {
                    ignoreIncomingSeekUntilMs = 0L
                },
                keepPendingFullscreen = isWithinTransportCooldown(ignoreIncomingFullscreenUntilMs, status) {
                    ignoreIncomingFullscreenUntilMs = 0L
                },
                keepPendingRate = isWithinTransportCooldown(ignoreIncomingRateUntilMs, status) {
                    ignoreIncomingRateUntilMs = 0L
                }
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

    private fun ensureTickerState() = playbackTicker.syncWithStatus(_vlcStatus.value)
    fun syncNotification() = notificationSync.syncNotification()

    fun dispatchNotificationAction(action: String, seekSeconds: Int, onComplete: () -> Unit) {
        when (action) {
            VlcMediaReceiver.ACTION_PLAY_PAUSE -> togglePlayPauseInternal(onComplete)
            VlcMediaReceiver.ACTION_PREV -> previousInternal(onComplete)
            VlcMediaReceiver.ACTION_NEXT -> nextInternal(onComplete)
            VlcMediaReceiver.ACTION_SEEK_BACK -> seekDeltaInternal(-seekSeconds, onComplete)
            VlcMediaReceiver.ACTION_SEEK_FWD -> seekDeltaInternal(seekSeconds, onComplete)
            else -> onComplete()
        }
    }

    fun togglePlayPause() = togglePlayPauseInternal(null)

    private fun togglePlayPauseInternal(onComplete: (() -> Unit)?) {
        if (!isSimulatedMode) {
            ignoreIncomingPlayStateUntilMs = clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        updateStatusState {
            val next = if (it.state == PlaybackState.PLAYING) PlaybackState.PAUSED else PlaybackState.PLAYING
            it.copy(state = next)
        }
        ensureTickerState()
        syncNotification()
        commandDispatcher.dispatchVlcCommand("pl_pause", onComplete = onComplete)
    }

    fun stop() {
        if (!isSimulatedMode) {
            val until = clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
            ignoreIncomingPlayStateUntilMs = until
            ignoreIncomingSeekUntilMs = until
        }
        updateStatusState { it.copy(state = PlaybackState.STOPPED, timeSeconds = 0, positionPercent = 0f) }
        ensureTickerState()
        notificationSync.clearMediaNotification()
        commandDispatcher.dispatchVlcCommand("pl_stop")
    }

    fun next() = nextInternal(null)

    private fun nextInternal(onComplete: (() -> Unit)?) {
        if (isSimulatedMode) {
            simulationController.nextTrack()
            onComplete?.invoke()
            return
        }
        commandDispatcher.dispatchVlcCommand("pl_next", onComplete = onComplete)
    }

    fun previous() = previousInternal(null)

    private fun previousInternal(onComplete: (() -> Unit)?) {
        if (isSimulatedMode) {
            simulationController.previousTrack()
            onComplete?.invoke()
            return
        }
        commandDispatcher.dispatchVlcCommand("pl_previous", onComplete = onComplete)
    }

    fun seekDelta(deltaSeconds: Int) = seekDeltaInternal(deltaSeconds, null)

    private fun seekDeltaInternal(deltaSeconds: Int, onComplete: (() -> Unit)?) {
        if (!isSimulatedMode) {
            ignoreIncomingSeekUntilMs = clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        updateStatusState {
            val total = it.lengthSeconds
            val target = (it.timeSeconds + deltaSeconds).coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
            it.copy(timeSeconds = target, positionPercent = if (total > 0) target.toFloat() / total else 0f)
        }
        syncNotification()
        val param = if (deltaSeconds >= 0) "+${deltaSeconds}s" else "${deltaSeconds}s"
        commandDispatcher.dispatchVlcCommand("seek", mapOf("val" to param), onComplete = onComplete)
    }

    private fun applyLocalSeek(targetSeconds: Long, fraction: Float) {
        if (!isSimulatedMode) {
            ignoreIncomingSeekUntilMs = clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        updateStatusState { it.copy(timeSeconds = targetSeconds, positionPercent = fraction) }
        syncNotification()
        commandDispatcher.dispatchVlcCommand("seek", mapOf("val" to targetSeconds.toString()))
    }

    fun seekPosition(fraction: Float) {
        val total = _vlcStatus.value.lengthSeconds
        applyLocalSeek((fraction * total).toLong().coerceIn(0L, total), fraction)
    }

    fun seekToSeconds(seconds: Long) {
        val total = _vlcStatus.value.lengthSeconds
        val target = seconds.coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
        applyLocalSeek(target, if (total > 0) target.toFloat() / total.toFloat() else 0f)
    }

    internal fun isVolumeDispatchPending(): Boolean = volumeSynchronizer.isDispatchPending()

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        val rawVlcVolume = VlcStatus.percentToRawVolume(clamped)
        updateStatusState { it.copy(volumePercent = clamped, volume = rawVlcVolume) }
        volumeSynchronizer.setVolume(clamped, rawVlcVolume, isSimulatedMode)
    }

    fun stepVolume(deltaPercent: Int) = setVolume((_vlcStatus.value.volumePercent + deltaPercent).coerceIn(0, 200))
    fun toggleShuffle() = trackToolsActions.toggleShuffle()
    fun cycleRepeatMode() = trackToolsActions.cycleRepeatMode()

    fun toggleFullscreen() {
        if (!isSimulatedMode) {
            ignoreIncomingFullscreenUntilMs = clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        updateStatusState { it.copy(isFullscreen = !it.isFullscreen) }
        commandDispatcher.dispatchVlcCommand("fullscreen")
    }

    fun setPlaybackRate(rate: Float) {
        if (!isSimulatedMode) {
            ignoreIncomingRateUntilMs = clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        updateStatusState { it.copy(playbackRate = rate) }
        syncNotification()
        commandDispatcher.dispatchVlcCommand("rate", mapOf("val" to rate.toString()))
    }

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
        private const val TRANSPORT_SETTLE_COOLDOWN_MS = 850L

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
