package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRepeatMode
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.network.VlcArtworkRepository
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.service.VlcMediaNotificationManager
import satti.ibraheem.service.VlcMediaReceiver
import satti.ibraheem.util.AppLogger

class VlcPlaybackRepository internal constructor(
    private val appContext: Context,
    private val mediaRepo: VlcMediaRepository = VlcMediaRepository()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

    private var lastNotifiedStatus: VlcStatus? = null
    private var lastNotifiedSeekSeconds: Int = -1
    private var lastNotifiedEndAction: VlcEndActionState? = null
    private val videoToolsMutex = Mutex()
    private val videoToolsSeq = AtomicLong(0L)
    private val pendingVideoToolsOps = AtomicInteger(0)
    private val playbackModeMutex = Mutex()
    private val pendingPlaybackModeOps = AtomicInteger(0)
    private val volumeMutex = Mutex()
    private val dispatchedVolumeSeq = AtomicLong(0L)
    private val completedVolumeSeq = AtomicLong(0L)
    private var vlcVolumeJob: Job? = null

    private val streamManager = VlcStreamManager(
        scope = scope,
        mediaRepo = mediaRepo,
        ensureDeviceIdentity = ::ensureDeviceIdentity,
        currentStatus = { _vlcStatus.value },
        updateStatus = ::updateStatus,
        onEmitCommandError = { _commandErrors.tryEmit(it) }
    )
    val reconnectionState: StateFlow<ReconnectionState> = streamManager.reconnectionState

    private val simulationController = VlcSimulationController(
        scope = scope,
        currentStatus = { _vlcStatus.value },
        currentPlaylist = { _playlist.value },
        currentBrowse = { _mediaBrowseResult.value },
        applyStatus = ::updateStatus,
        applyPlaylist = { _playlist.value = it },
        applyBrowseResult = { _mediaBrowseResult.value = it },
        syncEndActionNotification = ::syncEndActionNotification,
        clearNotification = {
            lastNotifiedStatus = null
            VlcMediaNotificationManager.cancelNotification(appContext)
        },
        refreshTicker = ::ensureTickerState,
        refreshMediaNotification = ::syncNotification
    )

    private val playbackTicker = VlcPlaybackTicker(
        scope = scope,
        currentStatus = { _vlcStatus.value },
        advanceSecond = {
            var finished = false
            _vlcStatus.update { s ->
                if (!s.isConnected || s.state != PlaybackState.PLAYING || s.lengthSeconds <= 0) {
                    return@update s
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
            lastNotifiedStatus = null
            VlcMediaNotificationManager.cancelNotification(appContext)
            if (isSimulatedMode) {
                simulationController.onSimulatedPlaybackFinished()
            }
        }
    )

    private val mediaSessionActions = VlcMediaSessionActions(
        appContext = appContext,
        scope = scope,
        mediaRepo = mediaRepo,
        simulationController = simulationController,
        isSimulatedMode = { isSimulatedMode },
        resolveDefaultProfile = ::resolveDefaultProfile,
        ensureDeviceIdentity = ::ensureDeviceIdentity,
        currentStatus = { _vlcStatus.value },
        updateStatus = ::updateStatus,
        mutateStatus = { transform -> _vlcStatus.update(transform) },
        syncEndActionNotification = ::syncEndActionNotification,
        fetchPlaylist = ::fetchPlaylist,
        emitCommandError = { _commandErrors.tryEmit(it) },
        withDefaultProfile = ::withDefaultProfile,
        mediaBrowseResult = _mediaBrowseResult,
        isBrowsingMedia = _isBrowsingMedia,
        isLaunchingVlc = _isLaunchingVlc
    )

    init {
        NetworkClientProvider.init(appContext)
    }

    fun setDeviceIdentity(id: String, name: String) {
        if (id.isNotBlank()) deviceId = id
        if (name.isNotBlank()) deviceName = name
        CompanionHttpHelper.setDefaultDeviceIdentity(deviceId, deviceName)
    }

    private suspend fun ensureDeviceIdentity(): Pair<String, String> {
        if (deviceId.isNotBlank() && deviceName.isNotBlank()) {
            CompanionHttpHelper.setDefaultDeviceIdentity(deviceId, deviceName)
            return deviceId to deviceName
        }
        return try {
            val prefs = LazyAssPreferencesRepository.getInstance(appContext)
            val resolvedId = deviceId.ifBlank { prefs.getDeviceId().also { deviceId = it } }
            val resolvedName = deviceName.ifBlank { prefs.getDeviceName().also { deviceName = it } }
            CompanionHttpHelper.setDefaultDeviceIdentity(resolvedId, resolvedName)
            resolvedId to resolvedName
        } catch (_: Exception) {
            deviceId to deviceName
        }
    }

    fun setActiveProfile(profile: PcProfile?, simulated: Boolean) {
        val changed = activeProfile != profile || isSimulatedMode != simulated
        if (!changed) return

        val wasSimulated = isSimulatedMode
        val profileIdChanged = activeProfile?.id != profile?.id
        activeProfile = profile
        isSimulatedMode = simulated

        if (simulated) {
            if (!wasSimulated) {
                simulationController.onEnterSimulation()
            }
        } else {
            if (wasSimulated) {
                simulationController.onExitSimulation()
                updateStatus(VlcStatus())
            } else if (profileIdChanged) {
                _playlist.value = emptyList()
                _mediaBrowseResult.value = VlcMediaBrowseResult()
                _isBrowsingMedia.value = false
                _isLaunchingVlc.value = false
            }
            if (!wasSimulated) {
                if (profile == null) {
                    syncEndActionNotification(VlcEndActionState())
                }
                ensureTickerState()
            }
        }
    }

    fun cycleDemoShowcase(): DemoVlcSampleMode = simulationController.cycleShowcaseSample()

    fun resetDemoSimulation() {
        if (isSimulatedMode) {
            simulationController.onEnterSimulation()
        }
    }

    fun setSeekSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 300)
        if (seekSeconds != clamped) {
            seekSeconds = clamped
            syncNotification()
        }
    }

    fun updateStatus(status: VlcStatus) {
        val previous = lastNotifiedStatus
        val mergedStatus = VlcStatusMerger.merge(
            current = _vlcStatus.value,
            incoming = status,
            keepPendingVideoTools = pendingVideoToolsOps.get() > 0,
            keepPendingPlaybackModes = pendingPlaybackModeOps.get() > 0,
            keepPendingVolume = dispatchedVolumeSeq.get() != completedVolumeSeq.get()
        )

        _vlcStatus.value = mergedStatus
        ensureTickerState()
        syncEndActionNotification(mergedStatus.endAction)

        if (!mergedStatus.isConnected) {
            if (previous?.isConnected == true) {
                lastNotifiedStatus = null
                VlcMediaNotificationManager.cancelNotification(appContext)
            }
            return
        }

        if (VlcStatusMerger.shouldSyncNotification(previous, mergedStatus, lastNotifiedSeekSeconds, seekSeconds)) {
            syncNotification()
        }
    }

    private fun syncEndActionNotification(endAction: VlcEndActionState) {
        if (lastNotifiedEndAction == endAction) return
        lastNotifiedEndAction = endAction
        val pcName = activeProfile?.name ?: if (isSimulatedMode) DemoSimulationDefaults.demoProfile.name else null
        PowerScheduleNotificationManager.syncVlcEndActionNotification(appContext, endAction, pcName)
    }

    fun updateEndActionFromSystemEvent(endAction: VlcEndActionState) {
        _vlcStatus.update { it.copy(endAction = endAction) }
        syncEndActionNotification(endAction)
    }

    private fun ensureTickerState() {
        playbackTicker.syncWithStatus(_vlcStatus.value)
    }

    fun syncNotification() {
        scope.launch {
            val status = _vlcStatus.value
            val profile = activeProfile
                ?: if (isSimulatedMode) DemoSimulationDefaults.demoProfile else resolveDefaultProfile()
            val (devId, devName) = ensureDeviceIdentity()
            val artwork = if (status.isConnected && profile != null) {
                VlcArtworkRepository.getInstance(appContext).loadArtwork(
                    profile = profile,
                    vlcStatus = status,
                    isSimulatedMode = isSimulatedMode,
                    deviceId = devId,
                    deviceName = devName
                )
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                val latestStatus = _vlcStatus.value
                if (latestStatus.isConnected && profile != null) {
                    lastNotifiedStatus = latestStatus
                    lastNotifiedSeekSeconds = seekSeconds
                    VlcMediaNotificationManager.updateNotification(
                        context = appContext,
                        vlcStatus = latestStatus,
                        profile = profile,
                        seekSeconds = seekSeconds,
                        artwork = if (latestStatus.artworkMediaKey == status.artworkMediaKey) artwork else null
                    )
                } else {
                    lastNotifiedStatus = null
                    VlcMediaNotificationManager.cancelNotification(appContext)
                }
            }
        }
    }

    private suspend fun resolveDefaultProfile(): PcProfile? {
        val existing = activeProfile
        if (existing != null) return existing
        return try {
            val dao = AppDatabase.getInstance(appContext).pcProfileDao()
            val profile = (dao.getDefaultProfile() ?: dao.getFirstProfile())?.toDomain()
            if (activeProfile == null && profile != null) {
                activeProfile = profile
            }
            profile
        } catch (_: Exception) {
            null
        }
    }

    private fun withDefaultProfile(
        emitMissingError: Boolean = true,
        onMissingProfile: (suspend (String) -> Unit)? = null,
        block: suspend (PcProfile, String, String) -> Unit
    ) {
        scope.launch {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                val msg = NO_PROFILE_MSG
                if (emitMissingError) {
                    _commandErrors.tryEmit(msg)
                }
                onMissingProfile?.invoke(msg)
                return@launch
            }
            val (devId, devName) = ensureDeviceIdentity()
            block(profile, devId, devName)
        }
    }

    private suspend fun refreshStatusAfterCommand(
        profile: PcProfile,
        delayMs: Long,
        refreshPlaylist: Boolean = false,
        onlyIfNoError: Boolean = false
    ) {
        delay(delayMs)
        val (devId, devName) = ensureDeviceIdentity()
        val updated = mediaRepo.getStatus(profile, devId, devName)
        if (!onlyIfNoError || updated.errorMessage.isNullOrBlank()) {
            updateStatus(updated)
        }
        if (refreshPlaylist) {
            fetchPlaylist()
        }
    }

    private fun reportMissingProfile(command: String) {
        AppLogger.w("VlcPlayback", "Cannot send VLC command '$command': $NO_PROFILE_MSG")
        _commandErrors.tryEmit(NO_PROFILE_MSG)
    }

    private fun reportVlcCommandFailure(command: String, profile: PcProfile, err: Throwable) {
        val detail = err.message ?: "Could not reach PC"
        AppLogger.e(
            "VlcPlayback",
            "VLC command '$command' failed on ${profile.name} (${profile.host}:${profile.agentPort}): $detail"
        )
        _commandErrors.tryEmit("VLC command failed: $detail")
    }

    private fun dispatchVlcCommand(
        command: String,
        params: Map<String, String> = emptyMap(),
        forceApplyStatus: Boolean = false,
        onComplete: (() -> Unit)? = null,
        afterSend: (suspend (PcProfile) -> Unit)? = null
    ) {
        if (isSimulatedMode) {
            onComplete?.invoke()
            return
        }
        scope.launch {
            try {
                val profile = resolveDefaultProfile()
                if (profile == null) {
                    reportMissingProfile(command)
                    return@launch
                }

                val (devId, devName) = ensureDeviceIdentity()
                mediaRepo.sendCommand(profile, command, params, devId, devName)
                    .onSuccess { returnedStatus ->
                        if (returnedStatus.errorMessage.isNullOrBlank()) {
                            if (forceApplyStatus || !streamManager.isStreamActive() || !_vlcStatus.value.isConnected) {
                                updateStatus(returnedStatus.copy(latencyMs = _vlcStatus.value.latencyMs))
                            }
                        }
                        afterSend?.invoke(profile)
                    }
                    .onFailure { err -> reportVlcCommandFailure(command, profile, err) }
            } finally {
                onComplete?.invoke()
            }
        }
    }

    fun dispatchNotificationAction(
        action: String,
        seekSeconds: Int,
        onComplete: () -> Unit
    ) {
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
        val current = _vlcStatus.value.state
        val next = if (current == PlaybackState.PLAYING) PlaybackState.PAUSED else PlaybackState.PLAYING
        _vlcStatus.update { it.copy(state = next) }
        ensureTickerState()
        syncNotification()
        dispatchVlcCommand("pl_pause", onComplete = onComplete)
    }

    fun stop() {
        _vlcStatus.update {
            it.copy(state = PlaybackState.STOPPED, timeSeconds = 0, positionPercent = 0f)
        }
        ensureTickerState()
        lastNotifiedStatus = null
        VlcMediaNotificationManager.cancelNotification(appContext)
        dispatchVlcCommand("pl_stop")
    }

    fun next() = nextInternal(null)

    private fun nextInternal(onComplete: (() -> Unit)?) {
        if (isSimulatedMode) {
            simulationController.nextTrack()
            onComplete?.invoke()
            return
        }
        dispatchVlcCommand("pl_next", onComplete = onComplete)
    }

    fun previous() = previousInternal(null)

    private fun previousInternal(onComplete: (() -> Unit)?) {
        if (isSimulatedMode) {
            simulationController.previousTrack()
            onComplete?.invoke()
            return
        }
        dispatchVlcCommand("pl_previous", onComplete = onComplete)
    }

    fun seekDelta(deltaSeconds: Int) = seekDeltaInternal(deltaSeconds, null)

    private fun seekDeltaInternal(deltaSeconds: Int, onComplete: (() -> Unit)?) {
        val current = _vlcStatus.value.timeSeconds
        val total = _vlcStatus.value.lengthSeconds
        val target = (current + deltaSeconds).coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)

        _vlcStatus.update {
            it.copy(
                timeSeconds = target,
                positionPercent = if (total > 0) target.toFloat() / total else 0f
            )
        }
        syncNotification()

        val param = if (deltaSeconds >= 0) "+${deltaSeconds}s" else "${deltaSeconds}s"
        dispatchVlcCommand("seek", mapOf("val" to param), onComplete = onComplete)
    }

    private fun applyLocalSeek(targetSeconds: Long, fraction: Float) {
        _vlcStatus.update { it.copy(timeSeconds = targetSeconds, positionPercent = fraction) }
        syncNotification()
        dispatchVlcCommand("seek", mapOf("val" to targetSeconds.toString()))
    }

    fun seekPosition(fraction: Float) {
        val total = _vlcStatus.value.lengthSeconds
        val target = (fraction * total).toLong().coerceIn(0L, total)
        applyLocalSeek(target, fraction)
    }

    fun seekToSeconds(seconds: Long) {
        val total = _vlcStatus.value.lengthSeconds
        val target = seconds.coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
        val fraction = if (total > 0) target.toFloat() / total.toFloat() else 0f
        applyLocalSeek(target, fraction)
    }

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        val rawVlcVolume = VlcStatus.percentToRawVolume(clamped)
        _vlcStatus.update { it.copy(volumePercent = clamped, volume = rawVlcVolume) }
        if (isSimulatedMode) return

        val mySeq = dispatchedVolumeSeq.incrementAndGet()
        vlcVolumeJob?.cancel()
        vlcVolumeJob = scope.launch {
            delay(55L)
            var latestReturned: VlcStatus? = null
            volumeMutex.withLock {
                if (dispatchedVolumeSeq.get() != mySeq) return@withLock
                val profile = resolveDefaultProfile()
                if (profile == null) {
                    completedVolumeSeq.set(mySeq)
                    reportMissingProfile("volume")
                    return@withLock
                }
                val (devId, devName) = ensureDeviceIdentity()
                mediaRepo.sendCommand(
                    profile = profile,
                    command = "volume",
                    params = mapOf("val" to rawVlcVolume.toString()),
                    deviceId = devId,
                    deviceName = devName
                ).onSuccess { returnedStatus ->
                    latestReturned = returnedStatus
                }.onFailure { err ->
                    reportVlcCommandFailure("volume", profile, err)
                }
                if (dispatchedVolumeSeq.get() == mySeq) {
                    completedVolumeSeq.set(mySeq)
                }
            }
            if (dispatchedVolumeSeq.get() == mySeq) {
                latestReturned?.let { returned ->
                    if (returned.errorMessage.isNullOrBlank() &&
                        (!streamManager.isStreamActive() || !_vlcStatus.value.isConnected)
                    ) {
                        updateStatus(returned.copy(latencyMs = _vlcStatus.value.latencyMs))
                    }
                }
            }
        }
    }

    fun stepVolume(deltaPercent: Int) {
        setVolume((_vlcStatus.value.volumePercent + deltaPercent).coerceIn(0, 200))
    }

    fun toggleShuffle() {
        mutatePlaybackMode(
            commandsProvider = { listOf("pl_random") },
            transform = { current -> current.copy(shuffleEnabled = !current.shuffleEnabled) }
        )
    }

    fun cycleRepeatMode() {
        mutatePlaybackMode(
            commandsProvider = { current ->
                when (current.repeatMode) {
                    VlcRepeatMode.OFF -> listOf("pl_loop")
                    VlcRepeatMode.LOOP_QUEUE -> listOf("pl_loop", "pl_repeat")
                    VlcRepeatMode.LOOP_ONE -> if (current.loopEnabled) {
                        listOf("pl_repeat", "pl_loop")
                    } else {
                        listOf("pl_repeat")
                    }
                }
            },
            transform = { current ->
                when (current.repeatMode.next()) {
                    VlcRepeatMode.OFF -> current.copy(loopEnabled = false, repeatEnabled = false)
                    VlcRepeatMode.LOOP_QUEUE -> current.copy(loopEnabled = true, repeatEnabled = false)
                    VlcRepeatMode.LOOP_ONE -> current.copy(loopEnabled = false, repeatEnabled = true)
                }
            }
        )
    }

    private fun mutatePlaybackMode(
        commandsProvider: (VlcStatus) -> List<String>,
        transform: (VlcStatus) -> VlcStatus
    ) {
        var commandsToSend: List<String> = emptyList()
        var latestEndAction: VlcEndActionState? = null
        _vlcStatus.update { current ->
            commandsToSend = commandsProvider(current)
            val updated = transform(current)
            val endAction = updated.endAction
            if (endAction.armed && endAction.mode != null) {
                val updatedEndAction = endAction.copy(
                    warning = DemoSimulationDefaults.endActionWarning(updated, endAction.mode)
                )
                latestEndAction = updatedEndAction
                updated.copy(endAction = updatedEndAction)
            } else {
                latestEndAction = null
                updated
            }
        }
        latestEndAction?.let(::syncEndActionNotification)
        dispatchPlaybackModeCommands(commandsToSend)
    }

    private fun dispatchPlaybackModeCommands(commands: List<String>) {
        if (isSimulatedMode || commands.isEmpty()) return
        pendingPlaybackModeOps.incrementAndGet()
        scope.launch {
            var latestFinalStatus: VlcStatus? = null
            try {
                playbackModeMutex.withLock {
                    val profile = resolveDefaultProfile()
                    if (profile == null) {
                        reportMissingProfile(commands.first())
                        return@withLock
                    }
                    val (devId, devName) = ensureDeviceIdentity()
                    for ((index, cmd) in commands.withIndex()) {
                        val result = mediaRepo.sendCommand(profile, cmd, emptyMap(), devId, devName)
                        val err = result.exceptionOrNull()
                        if (err != null) {
                            reportVlcCommandFailure(cmd, profile, err)
                            return@withLock
                        }
                        if (index == commands.lastIndex) {
                            latestFinalStatus = result.getOrNull()
                        }
                    }
                }
            } finally {
                val remaining = pendingPlaybackModeOps.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0) {
                    latestFinalStatus?.let { returned ->
                        if (returned.errorMessage.isNullOrBlank() &&
                            (!streamManager.isStreamActive() || !_vlcStatus.value.isConnected)
                        ) {
                            updateStatus(returned.copy(latencyMs = _vlcStatus.value.latencyMs))
                        }
                    }
                }
            }
        }
    }

    fun toggleFullscreen() {
        val next = !_vlcStatus.value.isFullscreen
        _vlcStatus.update { it.copy(isFullscreen = next) }
        dispatchVlcCommand("fullscreen")
    }

    fun setPlaybackRate(rate: Float) {
        _vlcStatus.update { it.copy(playbackRate = rate) }
        syncNotification()
        dispatchVlcCommand("rate", mapOf("val" to rate.toString()))
    }

    fun fetchPlaylist() {
        if (isSimulatedMode) {
            simulationController.fetchPlaylist()
            return
        }

        withDefaultProfile(emitMissingError = false) { profile, devId, devName ->
            _isLoadingPlaylist.value = true
            mediaRepo.getPlaylist(profile, devId, devName)
                .onSuccess { list ->
                    _playlist.value = list
                    _isLoadingPlaylist.value = false
                }
                .onFailure { err ->
                    _isLoadingPlaylist.value = false
                    AppLogger.w("VlcPlayback", "Failed to fetch VLC playlist: ${err.message}")
                }
        }
    }

    fun playPlaylistItem(itemId: String) {
        if (isSimulatedMode) {
            simulationController.playPlaylistItem(itemId)
            return
        }
        dispatchVlcCommand("pl_play", mapOf("id" to itemId)) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 400L, refreshPlaylist = true)
        }
    }

    fun removePlaylistItem(itemId: String) {
        if (isSimulatedMode) {
            simulationController.removePlaylistItem(itemId)
            return
        }
        _playlist.update { list -> list.filterNot { it.id == itemId } }
        dispatchVlcCommand("pl_delete", mapOf("id" to itemId)) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 300L, refreshPlaylist = true)
        }
    }

    fun clearPlaylist() {
        if (isSimulatedMode) {
            simulationController.clearPlaylist()
            return
        }
        _playlist.value = emptyList()
        _vlcStatus.update { state ->
            state.copy(
                state = PlaybackState.STOPPED,
                title = "No Media Playing",
                artist = "",
                album = "",
                filename = "",
                timeSeconds = 0,
                lengthSeconds = 0,
                positionPercent = 0f
            )
        }
        ensureTickerState()
        lastNotifiedStatus = null
        VlcMediaNotificationManager.cancelNotification(appContext)

        dispatchVlcCommand("pl_empty") { profile ->
            refreshStatusAfterCommand(profile, delayMs = 300L, refreshPlaylist = true)
        }
    }

    fun setAudioTrack(trackId: Int) {
        _vlcStatus.update { current ->
            current.copy(
                currentAudioTrackId = trackId,
                hasReportedAudioTrack = true,
                audioTracks = current.audioTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
        if (isSimulatedMode) return

        dispatchVlcCommand(
            command = "audio_track",
            params = mapOf("val" to trackId.toString()),
            forceApplyStatus = true
        ) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 150L, onlyIfNoError = true)
        }
    }

    fun setSubtitleTrack(trackId: Int) {
        _vlcStatus.update { current ->
            current.copy(
                currentSubtitleTrackId = trackId,
                hasReportedSubtitleTrack = true,
                subtitleTracks = current.subtitleTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
        if (isSimulatedMode) return

        dispatchVlcCommand(
            command = "subtitle_track",
            params = mapOf("val" to trackId.toString()),
            forceApplyStatus = true
        ) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 150L, onlyIfNoError = true)
        }
    }

    fun setSubtitleScale(scalePercent: Int) {
        val clamped = scalePercent.coerceIn(10, 500)
        _vlcStatus.update {
            it.copy(subtitleScalePercent = clamped, hasReportedSubtitleScale = true)
        }
        if (isSimulatedMode) return
        dispatchVlcCommand(
            command = "subtitle_scale",
            params = mapOf("val" to clamped.toString()),
            forceApplyStatus = true
        )
    }

    fun stepSubtitleScale(deltaPercent: Int) {
        val next = (_vlcStatus.value.subtitleScalePercent + deltaPercent).coerceIn(10, 500)
        _vlcStatus.update {
            it.copy(subtitleScalePercent = next, hasReportedSubtitleScale = true)
        }
        if (isSimulatedMode) return
        val hotkey = if (deltaPercent >= 0) "subtitle-text-scale-up" else "subtitle-text-scale-down"
        dispatchVlcCommand(command = "key", params = mapOf("val" to hotkey), forceApplyStatus = true)
    }

    fun resetSubtitleScale() {
        _vlcStatus.update { it.copy(subtitleScalePercent = 100, hasReportedSubtitleScale = true) }
        if (isSimulatedMode) return
        dispatchVlcCommand(
            command = "key",
            params = mapOf("val" to "subtitle-text-scale-normal"),
            forceApplyStatus = true
        )
    }

    private fun dispatchVideoToolCommand(command: String, params: Map<String, String>) {
        if (isSimulatedMode) return
        val mySeq = videoToolsSeq.incrementAndGet()
        pendingVideoToolsOps.incrementAndGet()
        scope.launch {
            try {
                videoToolsMutex.withLock {
                    val profile = resolveDefaultProfile()
                    if (profile == null) {
                        reportMissingProfile(command)
                        return@withLock
                    }
                    val (devId, devName) = ensureDeviceIdentity()
                    mediaRepo.sendCommand(profile, command, params, devId, devName)
                        .onSuccess { returnedStatus ->
                            if (returnedStatus.errorMessage.isNullOrBlank() && videoToolsSeq.get() == mySeq) {
                                updateStatus(returnedStatus.copy(latencyMs = _vlcStatus.value.latencyMs))
                            }
                        }
                        .onFailure { err -> reportVlcCommandFailure(command, profile, err) }
                }
            } finally {
                if (pendingVideoToolsOps.decrementAndGet() < 0) {
                    pendingVideoToolsOps.set(0)
                }
            }
        }
    }

    fun setAspectRatio(ratio: String) {
        val trimmed = ratio.trim()
        val normalized = if (trimmed.lowercase() in setOf("", "default", "reset", "none", "0:0")) "default" else trimmed
        _vlcStatus.update { it.copy(aspectRatio = normalized) }
        dispatchVideoToolCommand(command = "aspectratio", params = mapOf("val" to normalized))
    }

    fun cycleAspectRatio() {
        val presets = listOf("default", "16:9", "4:3", "16:10", "221:100", "1:1")
        val currIdx = presets.indexOfFirst { it.equals(_vlcStatus.value.aspectRatio, ignoreCase = true) }
        setAspectRatio(presets[(currIdx + 1) % presets.size])
    }

    fun cycleCrop() {
        val labels = listOf("Default", "16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "1:1", "5:4")
        val currIdx = labels.indexOfFirst { it.equals(_vlcStatus.value.cropRatio, ignoreCase = true) }
        val next = labels[(currIdx + 1) % labels.size]
        _vlcStatus.update { it.copy(cropRatio = next) }
        dispatchVideoToolCommand(command = "key", params = mapOf("val" to "crop"))
    }

    fun resetCrop() {
        _vlcStatus.update { it.copy(cropRatio = "Default") }
        dispatchVideoToolCommand(command = "crop_reset", params = emptyMap())
    }

    fun launchVlc(onResult: ((Boolean, String) -> Unit)? = null) = mediaSessionActions.launchVlc(onResult)

    fun browseMedia(folder: String? = null) = mediaSessionActions.browseMedia(folder)

    fun removeRecentMedia(target: String, mediaType: String) =
        mediaSessionActions.removeRecentMedia(target, mediaType)

    fun clearRecentMedia() = mediaSessionActions.clearRecentMedia()

    fun openMedia(
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        onResult: ((Boolean, String) -> Unit)? = null
    ) = mediaSessionActions.openMedia(path, url, enqueue, onResult)

    fun armEndAction(
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        onResult: ((Boolean, String) -> Unit)? = null
    ) = mediaSessionActions.armEndAction(action, mode, graceSeconds, onResult)

    fun cancelEndAction(onResult: ((Boolean, String) -> Unit)? = null) =
        mediaSessionActions.cancelEndAction(onResult)

    fun cancelEndActionFromNotification(onComplete: () -> Unit) =
        mediaSessionActions.cancelEndActionFromNotification(onComplete)

    fun resetReconnection() = streamManager.resetReconnection()

    fun startStream(
        profile: PcProfile,
        onStatus: (VlcStatus) -> Unit,
        onError: (String) -> Unit
    ) = streamManager.startStream(profile, isSimulatedMode, onStatus, onError)

    fun isEventStreamActive(): Boolean = streamManager.isStreamActive() && _vlcStatus.value.isConnected

    fun stopStream() = streamManager.stopStream()

    companion object {
        private const val NO_PROFILE_MSG = "No PC profile selected. Add or select a PC in Devices."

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
