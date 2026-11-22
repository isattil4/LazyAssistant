package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaFolder
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.service.VlcMediaNotificationManager
import satti.ibraheem.service.VlcMediaReceiver
import satti.ibraheem.util.AppLogger
import satti.ibraheem.util.AppToast
import kotlin.math.abs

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

    private val _reconnectionState = MutableStateFlow(ReconnectionState())
    val reconnectionState: StateFlow<ReconnectionState> = _reconnectionState.asStateFlow()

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

    private var streamJob: Job? = null
    private var tickerJob: Job? = null

    private var lastNotifiedStatus: VlcStatus? = null
    private var lastNotifiedSeekSeconds: Int = -1
    private var lastNotifiedEndAction: VlcEndActionState? = null
    private val videoToolsMutex = Mutex()
    private val videoToolsSeq = AtomicLong(0L)
    private val pendingVideoToolsOps = AtomicInteger(0)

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
            updateStatus(
                VlcStatus(
                    isConnected = true,
                    latencyMs = 10L,
                    state = PlaybackState.PLAYING,
                    title = "Interstellar - Stay (Hans Zimmer)",
                    artist = "Hans Zimmer",
                    album = "Interstellar Soundtrack",
                    filename = "Interstellar.2014.1080p.mkv",
                    timeSeconds = 142,
                    lengthSeconds = 412,
                    positionPercent = 142f / 412f,
                    volumePercent = 90,
                    playbackRate = 1.0f,
                    audioTracks = listOf(
                        VlcTrackInfo(id = 1, name = "English - Surround 5.1", isSelected = true, language = "English", codec = "ac3"),
                        VlcTrackInfo(id = 2, name = "French - Stereo", isSelected = false, language = "French", codec = "aac")
                    ),
                    subtitleTracks = listOf(
                        VlcTrackInfo(id = 3, name = "English (SDH)", isSelected = true, language = "English", codec = "subt"),
                        VlcTrackInfo(id = 4, name = "Arabic", isSelected = false, language = "Arabic", codec = "subt")
                    ),
                    currentAudioTrackId = 1,
                    currentSubtitleTrackId = 3,
                    subtitleScalePercent = 100,
                    hasReportedAudioTrack = true,
                    hasReportedSubtitleTrack = true,
                    hasReportedSubtitleScale = true
                )
            )
        } else {
            if (wasSimulated || profileIdChanged) {
                _playlist.value = emptyList()
                _mediaBrowseResult.value = VlcMediaBrowseResult()
                _isBrowsingMedia.value = false
                _isLaunchingVlc.value = false
            }
            if (wasSimulated) {
                updateStatus(VlcStatus())
            } else {
                if (profile == null) {
                    syncEndActionNotification(VlcEndActionState())
                }
                ensureTickerState()
            }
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
        val current = _vlcStatus.value
        val hasMediaIdentity = current.title.isNotBlank() || current.filename.isNotBlank() || current.lengthSeconds > 0L
        val sameMedia = status.isConnected && (current.isConnected || hasMediaIdentity) &&
            current.title == status.title &&
            current.filename == status.filename &&
            current.lengthSeconds == status.lengthSeconds

        val mergedAudioId = when {
            status.hasReportedAudioTrack -> status.currentAudioTrackId
            sameMedia && current.hasReportedAudioTrack -> current.currentAudioTrackId
            sameMedia && current.currentAudioTrackId != -1 &&
                status.audioTracks.any { it.id == current.currentAudioTrackId } -> current.currentAudioTrackId
            status.audioTracks.size == 1 -> status.audioTracks.first().id
            else -> status.currentAudioTrackId
        }
        val mergedAudioReported = status.hasReportedAudioTrack ||
            (sameMedia && current.hasReportedAudioTrack)

        val mergedSubtitleId = when {
            status.hasReportedSubtitleTrack -> status.currentSubtitleTrackId
            sameMedia && current.hasReportedSubtitleTrack &&
                (current.currentSubtitleTrackId == -1 ||
                    status.subtitleTracks.any { it.id == current.currentSubtitleTrackId }) -> current.currentSubtitleTrackId
            else -> status.currentSubtitleTrackId
        }
        val mergedSubtitleReported = status.hasReportedSubtitleTrack ||
            (sameMedia && current.hasReportedSubtitleTrack)

        val mergedScale = if (status.hasReportedSubtitleScale) {
            status.subtitleScalePercent
        } else {
            current.subtitleScalePercent
        }

        val keepPendingVideoTools = pendingVideoToolsOps.get() > 0 && sameMedia
        val mergedStatus = status.copy(
            currentAudioTrackId = mergedAudioId,
            currentSubtitleTrackId = mergedSubtitleId,
            subtitleScalePercent = mergedScale.coerceIn(10, 500),
            aspectRatio = if (keepPendingVideoTools) current.aspectRatio else status.aspectRatio,
            cropRatio = if (keepPendingVideoTools) current.cropRatio else status.cropRatio,
            hasReportedAudioTrack = mergedAudioReported,
            hasReportedSubtitleTrack = mergedSubtitleReported,
            hasReportedSubtitleScale = status.hasReportedSubtitleScale || current.hasReportedSubtitleScale,
            audioTracks = status.audioTracks.map { it.copy(isSelected = it.id == mergedAudioId) },
            subtitleTracks = status.subtitleTracks.map { it.copy(isSelected = it.id == mergedSubtitleId) }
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

        val shouldSyncNotification = previous == null ||
            previous.isConnected != mergedStatus.isConnected ||
            previous.state != mergedStatus.state ||
            previous.title != mergedStatus.title ||
            previous.artist != mergedStatus.artist ||
            previous.album != mergedStatus.album ||
            previous.lengthSeconds != mergedStatus.lengthSeconds ||
            previous.playbackRate != mergedStatus.playbackRate ||
            lastNotifiedSeekSeconds != seekSeconds ||
            abs(mergedStatus.timeSeconds - previous.timeSeconds) > 2L

        if (shouldSyncNotification) {
            syncNotification()
        }
    }

    private fun syncEndActionNotification(endAction: VlcEndActionState) {
        if (lastNotifiedEndAction == endAction) return
        lastNotifiedEndAction = endAction
        val pcName = activeProfile?.name ?: if (isSimulatedMode) "Simulated PC" else null
        PowerScheduleNotificationManager.syncVlcEndActionNotification(appContext, endAction, pcName)
    }

    fun updateEndActionFromSystemEvent(endAction: VlcEndActionState) {
        _vlcStatus.update { it.copy(endAction = endAction) }
        syncEndActionNotification(endAction)
    }

    /**
     * Runs the 1-second local UI progress ticker ONLY while media is actively playing.
     * Notification timeline scrubbing is handled natively by Android MediaSession via state + playbackRate.
     */
    private fun ensureTickerState() {
        val current = _vlcStatus.value
        val shouldTick = current.isConnected &&
            current.state == PlaybackState.PLAYING &&
            current.lengthSeconds > 0

        if (shouldTick) {
            if (tickerJob?.isActive == true) return
            tickerJob = scope.launch {
                while (isActive) {
                    delay(1000L)
                    val s = _vlcStatus.value
                    if (!s.isConnected || s.state != PlaybackState.PLAYING || s.lengthSeconds <= 0) {
                        break
                    }
                    val nextTime = (s.timeSeconds + 1).coerceAtMost(s.lengthSeconds)
                    val finished = nextTime >= s.lengthSeconds
                    _vlcStatus.update {
                        it.copy(
                            timeSeconds = nextTime,
                            positionPercent = nextTime.toFloat() / it.lengthSeconds,
                            state = if (finished) PlaybackState.STOPPED else it.state
                        )
                    }
                    if (finished) {
                        lastNotifiedStatus = null
                        VlcMediaNotificationManager.cancelNotification(appContext)
                        break
                    }
                }
            }
        } else {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    fun syncNotification() {
        scope.launch(Dispatchers.Main) {
            val status = _vlcStatus.value
            val profile = activeProfile ?: resolveDefaultProfile()
            if (status.isConnected && profile != null) {
                lastNotifiedStatus = status
                lastNotifiedSeekSeconds = seekSeconds
                VlcMediaNotificationManager.updateNotification(
                    appContext,
                    status,
                    profile,
                    seekSeconds
                )
            } else {
                lastNotifiedStatus = null
                VlcMediaNotificationManager.cancelNotification(appContext)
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
                    val msg = "No PC profile selected. Add or select a PC in Devices."
                    AppLogger.w("VlcPlayback", "Cannot send VLC command '$command': $msg")
                    _commandErrors.tryEmit(msg)
                    return@launch
                }

                val (devId, devName) = ensureDeviceIdentity()
                mediaRepo.sendCommand(profile, command, params, devId, devName)
                    .onSuccess { returnedStatus ->
                        if (returnedStatus.errorMessage.isNullOrBlank()) {
                            if (forceApplyStatus || streamJob?.isActive != true || !_vlcStatus.value.isConnected) {
                                updateStatus(
                                    returnedStatus.copy(
                                        latencyMs = _vlcStatus.value.latencyMs
                                    )
                                )
                            }
                        }
                        afterSend?.invoke(profile)
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Could not reach PC"
                        AppLogger.e(
                            "VlcPlayback",
                            "VLC command '$command' failed on ${profile.name} (${profile.host}:${profile.agentPort}): $detail"
                        )
                        _commandErrors.tryEmit("VLC command failed: $detail")
                    }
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
            updateStatus(
                _vlcStatus.value.copy(
                    title = "Blade Runner 2049 - Tears in the Rain",
                    artist = "Vangelis / Zimmer",
                    timeSeconds = 0,
                    lengthSeconds = 320,
                    positionPercent = 0f,
                    state = PlaybackState.PLAYING
                )
            )
            onComplete?.invoke()
            return
        }
        dispatchVlcCommand("pl_next", onComplete = onComplete)
    }

    fun previous() = previousInternal(null)

    private fun previousInternal(onComplete: (() -> Unit)?) {
        if (isSimulatedMode) {
            updateStatus(
                _vlcStatus.value.copy(
                    title = "Daft Punk - Tron: Solar Sailer",
                    artist = "Daft Punk",
                    timeSeconds = 0,
                    lengthSeconds = 162,
                    positionPercent = 0f,
                    state = PlaybackState.PLAYING
                )
            )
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

    fun seekPosition(fraction: Float) {
        val total = _vlcStatus.value.lengthSeconds
        val target = (fraction * total).toLong().coerceIn(0L, total)

        _vlcStatus.update {
            it.copy(timeSeconds = target, positionPercent = fraction)
        }
        syncNotification()
        dispatchVlcCommand("seek", mapOf("val" to target.toString()))
    }

    fun seekToSeconds(seconds: Long) {
        val total = _vlcStatus.value.lengthSeconds
        val target = seconds.coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
        val fraction = if (total > 0) target.toFloat() / total.toFloat() else 0f

        _vlcStatus.update {
            it.copy(timeSeconds = target, positionPercent = fraction)
        }
        syncNotification()
        dispatchVlcCommand("seek", mapOf("val" to target.toString()))
    }

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        val rawVlcVolume = ((clamped / 100.0) * 256).toInt()

        _vlcStatus.update {
            it.copy(volumePercent = clamped, volume = rawVlcVolume)
        }
        dispatchVlcCommand("volume", mapOf("val" to rawVlcVolume.toString()))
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
            _playlist.value = listOf(
                VlcPlaylistItem("1", "Hans Zimmer - Stay (Interstellar)", 412, isCurrent = true),
                VlcPlaylistItem("2", "Blade Runner 2049 - Tears in the Rain", 320, isCurrent = false),
                VlcPlaylistItem("3", "Inception - Time", 275, isCurrent = false)
            )
            return
        }

        scope.launch {
            val profile = resolveDefaultProfile() ?: return@launch
            val (devId, devName) = ensureDeviceIdentity()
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
            _playlist.update { list -> list.map { it.copy(isCurrent = it.id == itemId) } }
            _vlcStatus.update { state ->
                state.copy(
                    title = _playlist.value.find { it.id == itemId }?.name ?: state.title,
                    state = PlaybackState.PLAYING,
                    timeSeconds = 0
                )
            }
            ensureTickerState()
            syncNotification()
            return
        }

        dispatchVlcCommand("pl_play", mapOf("id" to itemId)) { profile ->
            delay(400)
            val (devId, devName) = ensureDeviceIdentity()
            val updated = mediaRepo.getStatus(profile, devId, devName)
            updateStatus(updated)
            fetchPlaylist()
        }
    }

    fun removePlaylistItem(itemId: String) {
        val removed = _playlist.value.find { it.id == itemId }
        val updatedList = _playlist.value.filterNot { it.id == itemId }
        _playlist.value = updatedList

        if (isSimulatedMode) {
            if (removed?.isCurrent == true && updatedList.isEmpty()) {
                _vlcStatus.update { state ->
                    state.copy(
                        state = PlaybackState.STOPPED,
                        title = "No Media Playing",
                        timeSeconds = 0,
                        lengthSeconds = 0,
                        positionPercent = 0f
                    )
                }
                ensureTickerState()
                lastNotifiedStatus = null
                VlcMediaNotificationManager.cancelNotification(appContext)
            }
            return
        }

        dispatchVlcCommand("pl_delete", mapOf("id" to itemId)) { profile ->
            delay(300)
            val (devId, devName) = ensureDeviceIdentity()
            val updated = mediaRepo.getStatus(profile, devId, devName)
            updateStatus(updated)
            fetchPlaylist()
        }
    }

    fun clearPlaylist() {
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

        if (isSimulatedMode) return

        dispatchVlcCommand("pl_empty") { profile ->
            delay(300)
            val (devId, devName) = ensureDeviceIdentity()
            val updated = mediaRepo.getStatus(profile, devId, devName)
            updateStatus(updated)
            fetchPlaylist()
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
            delay(150)
            val (devId, devName) = ensureDeviceIdentity()
            val refreshed = mediaRepo.getStatus(profile, devId, devName)
            if (refreshed.errorMessage.isNullOrBlank()) {
                updateStatus(refreshed)
            }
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
            delay(150)
            val (devId, devName) = ensureDeviceIdentity()
            val refreshed = mediaRepo.getStatus(profile, devId, devName)
            if (refreshed.errorMessage.isNullOrBlank()) {
                updateStatus(refreshed)
            }
        }
    }

    fun setSubtitleScale(scalePercent: Int) {
        val clamped = scalePercent.coerceIn(10, 500)
        _vlcStatus.update {
            it.copy(
                subtitleScalePercent = clamped,
                hasReportedSubtitleScale = true
            )
        }
        if (isSimulatedMode) return

        dispatchVlcCommand(
            command = "subtitle_scale",
            params = mapOf("val" to clamped.toString()),
            forceApplyStatus = true
        )
    }

    fun stepSubtitleScale(deltaPercent: Int) {
        val current = _vlcStatus.value.subtitleScalePercent
        val next = (current + deltaPercent).coerceIn(10, 500)
        _vlcStatus.update {
            it.copy(
                subtitleScalePercent = next,
                hasReportedSubtitleScale = true
            )
        }
        if (isSimulatedMode) return

        val hotkey = if (deltaPercent >= 0) "subtitle-text-scale-up" else "subtitle-text-scale-down"
        dispatchVlcCommand(
            command = "key",
            params = mapOf("val" to hotkey),
            forceApplyStatus = true
        )
    }

    fun resetSubtitleScale() {
        _vlcStatus.update {
            it.copy(
                subtitleScalePercent = 100,
                hasReportedSubtitleScale = true
            )
        }
        if (isSimulatedMode) return

        dispatchVlcCommand(
            command = "key",
            params = mapOf("val" to "subtitle-text-scale-normal"),
            forceApplyStatus = true
        )
    }

    private fun dispatchVideoToolCommand(
        command: String,
        params: Map<String, String>
    ) {
        if (isSimulatedMode) return
        val mySeq = videoToolsSeq.incrementAndGet()
        pendingVideoToolsOps.incrementAndGet()
        scope.launch {
            try {
                videoToolsMutex.withLock {
                    val profile = resolveDefaultProfile()
                    if (profile == null) {
                        val msg = "No PC profile selected. Add or select a PC in Devices."
                        AppLogger.w("VlcPlayback", "Cannot send VLC command '$command': $msg")
                        _commandErrors.tryEmit(msg)
                        return@withLock
                    }
                    val (devId, devName) = ensureDeviceIdentity()
                    mediaRepo.sendCommand(profile, command, params, devId, devName)
                        .onSuccess { returnedStatus ->
                            if (returnedStatus.errorMessage.isNullOrBlank() && videoToolsSeq.get() == mySeq) {
                                updateStatus(
                                    returnedStatus.copy(latencyMs = _vlcStatus.value.latencyMs)
                                )
                            }
                        }
                        .onFailure { err ->
                            val detail = err.message ?: "Could not reach PC"
                            AppLogger.e(
                                "VlcPlayback",
                                "VLC command '$command' failed on ${profile.name} (${profile.host}:${profile.agentPort}): $detail"
                            )
                            _commandErrors.tryEmit("VLC command failed: $detail")
                        }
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
        val normalized = if (trimmed.lowercase() in setOf("", "default", "reset", "none", "0:0")) {
            "default"
        } else {
            trimmed
        }
        _vlcStatus.update { it.copy(aspectRatio = normalized) }
        dispatchVideoToolCommand(
            command = "aspectratio",
            params = mapOf("val" to normalized)
        )
    }

    fun cycleAspectRatio() {
        val presets = listOf("default", "16:9", "4:3", "16:10", "221:100", "1:1")
        val currIdx = presets.indexOfFirst { it.equals(_vlcStatus.value.aspectRatio, ignoreCase = true) }
        val next = presets[(currIdx + 1) % presets.size]
        setAspectRatio(next)
    }

    fun cycleCrop() {
        val labels = listOf("Default", "16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "1:1", "5:4")
        val currIdx = labels.indexOfFirst { it.equals(_vlcStatus.value.cropRatio, ignoreCase = true) }
        val next = labels[(currIdx + 1) % labels.size]
        _vlcStatus.update { it.copy(cropRatio = next) }
        dispatchVideoToolCommand(
            command = "key",
            params = mapOf("val" to "crop")
        )
    }

    fun resetCrop() {
        _vlcStatus.update { it.copy(cropRatio = "Default") }
        dispatchVideoToolCommand(
            command = "crop_reset",
            params = emptyMap()
        )
    }

    fun launchVlc(onResult: ((Boolean, String) -> Unit)? = null) {
        if (isSimulatedMode) {
            _vlcStatus.update { it.copy(isConnected = true, vlcInstalled = true) }
            onResult?.invoke(true, "VLC ready [Simulated]")
            return
        }
        scope.launch {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                val msg = "No PC profile selected. Add or select a PC in Devices."
                _commandErrors.tryEmit(msg)
                onResult?.invoke(false, msg)
                return@launch
            }
            _isLaunchingVlc.value = true
            try {
                val (devId, devName) = ensureDeviceIdentity()
                mediaRepo.launchVlc(profile, devId, devName)
                    .onSuccess { res ->
                        if (res.launched) {
                            val updated = mediaRepo.getStatus(profile, devId, devName)
                            updateStatus(updated)
                            onResult?.invoke(
                                true,
                                if (updated.isConnected || res.running) {
                                    "VLC launched on ${profile.name}"
                                } else {
                                    "VLC launched — tap Refresh in a moment if it's still starting"
                                }
                            )
                        } else {
                            val errMsg = res.error ?: "VLC is not installed on ${profile.name}"
                            _vlcStatus.update { it.copy(vlcInstalled = res.vlcInstalled) }
                            onResult?.invoke(false, errMsg)
                        }
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to launch VLC"
                        _commandErrors.tryEmit(detail)
                        onResult?.invoke(false, detail)
                    }
            } finally {
                _isLaunchingVlc.value = false
            }
        }
    }

    fun browseMedia(folder: String? = null) {
        if (isSimulatedMode) {
            val demoFolders = listOf(
                VlcMediaFolder("Movies", "/Simulated/Movies"),
                VlcMediaFolder("Music", "/Simulated/Music")
            )
            val demoEntries = when (folder) {
                "/Simulated/Movies" -> listOf(
                    VlcMediaEntry("Interstellar (2014).mkv", "/Simulated/Movies/Interstellar (2014).mkv", false, 4_200_000_000L, "mkv"),
                    VlcMediaEntry("Blade Runner 2049.mp4", "/Simulated/Movies/Blade Runner 2049.mp4", false, 2_800_000_000L, "mp4")
                )
                "/Simulated/Music" -> listOf(
                    VlcMediaEntry("Hans Zimmer - Time.flac", "/Simulated/Music/Hans Zimmer - Time.flac", false, 42_000_000L, "flac")
                )
                else -> emptyList()
            }
            _mediaBrowseResult.value = VlcMediaBrowseResult(
                currentFolder = folder,
                rootFolder = folder,
                parentFolder = null,
                folders = demoFolders,
                entries = demoEntries,
                recent = listOf(
                    VlcRecentMediaItem("/Simulated/Movies/Interstellar (2014).mkv", "Interstellar (2014).mkv", "file"),
                    VlcRecentMediaItem("https://streams.videolan.org/streams/mp4/Mr_MrsSmith-h264_aac.mp4", "Sample Video Stream", "stream")
                ),
                vlcInstalled = true
            )
            return
        }

        scope.launch {
            val profile = resolveDefaultProfile() ?: return@launch
            val (devId, devName) = ensureDeviceIdentity()
            _isBrowsingMedia.value = true
            try {
                mediaRepo.browseMedia(profile, folder, devId, devName)
                    .onSuccess { result ->
                        _mediaBrowseResult.value = result.copy(recent = result.recent.take(4))
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to browse PC media folders"
                        _commandErrors.tryEmit(detail)
                    }
            } finally {
                _isBrowsingMedia.value = false
            }
        }
    }

    fun removeRecentMedia(target: String, mediaType: String) {
        _mediaBrowseResult.update { current ->
            current.copy(
                recent = current.recent.filterNot {
                    it.target == target && it.mediaType.equals(mediaType, ignoreCase = true)
                }.take(4)
            )
        }
        if (isSimulatedMode) return

        scope.launch {
            val profile = resolveDefaultProfile() ?: return@launch
            val (devId, devName) = ensureDeviceIdentity()
            mediaRepo.removeRecentMedia(
                profile = profile,
                target = target,
                mediaType = mediaType,
                clearAll = false,
                deviceId = devId,
                deviceName = devName
            ).onSuccess { updatedRecent ->
                _mediaBrowseResult.update { it.copy(recent = updatedRecent.take(4)) }
            }.onFailure { err ->
                val detail = err.message ?: "Failed to remove recent item"
                _commandErrors.tryEmit(detail)
            }
        }
    }

    fun clearRecentMedia() {
        _mediaBrowseResult.update { it.copy(recent = emptyList()) }
        if (isSimulatedMode) return

        scope.launch {
            val profile = resolveDefaultProfile() ?: return@launch
            val (devId, devName) = ensureDeviceIdentity()
            mediaRepo.removeRecentMedia(
                profile = profile,
                clearAll = true,
                deviceId = devId,
                deviceName = devName
            ).onSuccess { updatedRecent ->
                _mediaBrowseResult.update { it.copy(recent = updatedRecent.take(4)) }
            }.onFailure { err ->
                val detail = err.message ?: "Failed to clear recent items"
                _commandErrors.tryEmit(detail)
            }
        }
    }

    fun openMedia(
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        if (isSimulatedMode) {
            val label = path?.substringAfterLast('/')?.substringAfterLast('\\')
                ?: url
                ?: "Media"
            if (!enqueue) {
                updateStatus(
                    _vlcStatus.value.copy(
                        isConnected = true,
                        state = PlaybackState.PLAYING,
                        title = label,
                        filename = path ?: url.orEmpty(),
                        timeSeconds = 0,
                        lengthSeconds = 360
                    )
                )
            }
            onResult?.invoke(true, if (enqueue) "Queued $label [Simulated]" else "Playing $label [Simulated]")
            return
        }

        scope.launch {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                val msg = "No PC profile selected. Add or select a PC in Devices."
                _commandErrors.tryEmit(msg)
                onResult?.invoke(false, msg)
                return@launch
            }
            val (devId, devName) = ensureDeviceIdentity()
            mediaRepo.openMedia(profile, path, url, enqueue, devId, devName)
                .onSuccess { returnedStatus ->
                    if (returnedStatus.errorMessage.isNullOrBlank()) {
                        updateStatus(returnedStatus.copy(latencyMs = _vlcStatus.value.latencyMs))
                    }
                    if (enqueue) {
                        fetchPlaylist()
                    }
                    // Refresh recent list silently
                    mediaRepo.browseMedia(profile, _mediaBrowseResult.value.currentFolder, devId, devName)
                        .onSuccess { _mediaBrowseResult.value = it }
                    val label = returnedStatus.title.takeIf { it.isNotBlank() && it != "No media loaded" }
                        ?: path?.substringAfterLast('/')?.substringAfterLast('\\')
                        ?: url
                        ?: "Media"
                    onResult?.invoke(true, if (enqueue) "Added to playlist: $label" else "Playing on PC: $label")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to open media in VLC"
                    _commandErrors.tryEmit(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun armEndAction(
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        if (isSimulatedMode) {
            val warning = when {
                mode == VlcEndActionMode.AFTER_TRACK && _vlcStatus.value.repeatEnabled ->
                    "Repeat One is enabled in VLC — the current track will loop instead of finishing."
                mode == VlcEndActionMode.AFTER_PLAYLIST &&
                    (_vlcStatus.value.repeatEnabled || _vlcStatus.value.loopEnabled) ->
                    "Repeat or Loop is enabled in VLC — playback will repeat instead of stopping."
                else -> null
            }
                    val newEndState = VlcEndActionState(
                        armed = true,
                        action = action,
                        mode = mode,
                        graceSeconds = graceSeconds.coerceIn(0, 120),
                        warning = warning
                    )
            _vlcStatus.update { it.copy(endAction = newEndState) }
            syncEndActionNotification(newEndState)
            onResult?.invoke(true, "${action.title} armed (${mode.label}) [Simulated]")
            return
        }

        scope.launch {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                val msg = "No PC profile selected. Add or select a PC in Devices."
                _commandErrors.tryEmit(msg)
                onResult?.invoke(false, msg)
                return@launch
            }
            val (devId, devName) = ensureDeviceIdentity()
            mediaRepo.setVlcEndAction(profile, action, mode, graceSeconds, devId, devName)
                .onSuccess { newEndState ->
                    _vlcStatus.update { it.copy(endAction = newEndState) }
                    syncEndActionNotification(newEndState)
                    onResult?.invoke(true, "${action.title} armed (${mode.label})")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to arm VLC finish action"
                    _commandErrors.tryEmit(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun cancelEndAction(onResult: ((Boolean, String) -> Unit)? = null) {
        if (isSimulatedMode) {
            val cleared = VlcEndActionState()
            _vlcStatus.update { it.copy(endAction = cleared) }
            syncEndActionNotification(cleared)
            onResult?.invoke(true, "VLC finish action cancelled [Simulated]")
            return
        }

        scope.launch {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                val cleared = VlcEndActionState()
                _vlcStatus.update { it.copy(endAction = cleared) }
                syncEndActionNotification(cleared)
                onResult?.invoke(false, "No PC profile selected.")
                return@launch
            }
            val (devId, devName) = ensureDeviceIdentity()
            mediaRepo.cancelVlcEndAction(profile, devId, devName)
                .onSuccess { cancelled ->
                    _vlcStatus.update { it.copy(endAction = cancelled) }
                    syncEndActionNotification(cancelled)
                    onResult?.invoke(true, "VLC finish action cancelled")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to cancel VLC finish action"
                    _commandErrors.tryEmit(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun cancelEndActionFromNotification(onComplete: () -> Unit) {
        if (isSimulatedMode) {
            val cleared = VlcEndActionState()
            _vlcStatus.update { it.copy(endAction = cleared) }
            syncEndActionNotification(cleared)
            AppToast.show(appContext, "VLC finish action cancelled [Simulated]")
            onComplete()
            return
        }

        scope.launch {
            try {
                val profile = resolveDefaultProfile()
                if (profile == null) {
                    val cleared = VlcEndActionState()
                    _vlcStatus.update { it.copy(endAction = cleared) }
                    syncEndActionNotification(cleared)
                    AppToast.show(appContext, "No PC profile selected.", isError = true)
                    return@launch
                }
                val (devId, devName) = ensureDeviceIdentity()
                mediaRepo.cancelVlcEndAction(profile, devId, devName)
                    .onSuccess { cancelled ->
                        _vlcStatus.update { it.copy(endAction = cancelled) }
                        syncEndActionNotification(cancelled)
                        AppToast.show(appContext, "VLC finish action cancelled")
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to cancel VLC finish action"
                        _commandErrors.tryEmit(detail)
                        AppToast.show(appContext, detail, isError = true)
                    }
            } finally {
                onComplete()
            }
        }
    }

    fun resetReconnection() {
        _reconnectionState.value = ReconnectionState()
    }

    fun startStream(
        profile: PcProfile,
        onStatus: (VlcStatus) -> Unit,
        onError: (String) -> Unit
    ) {
        streamJob?.cancel()
        if (isSimulatedMode) {
            _reconnectionState.value = ReconnectionState()
            return
        }

        streamJob = scope.launch {
            val (devId, devName) = ensureDeviceIdentity()
            var attempt = 0
            val maxAttempts = 3
            val backoffDelays = listOf(2, 5, 10)

            while (isActive) {
                var streamFailed = false
                var failureReason = "VLC stream disconnected"

                try {
                    mediaRepo.streamVlcEvents(profile, devId, devName).collect { newStatus ->
                        if (newStatus.isSseTransportError) {
                            streamFailed = true
                            failureReason = newStatus.errorMessage ?: "VLC stream disconnected"
                            updateStatus(_vlcStatus.value.copy(isConnected = false))
                            return@collect
                        } else {
                            attempt = 0
                            _reconnectionState.value = ReconnectionState()
                            updateStatus(newStatus)
                            onStatus(newStatus)
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    streamFailed = true
                    failureReason = e.localizedMessage ?: "VLC event stream disconnected"
                    updateStatus(_vlcStatus.value.copy(isConnected = false))
                }

                if (!isActive) break

                if (streamFailed) {
                    val isAuthError = failureReason.contains("revoked", ignoreCase = true) ||
                        failureReason.contains("Authentication required", ignoreCase = true) ||
                        failureReason.contains("Unauthorized", ignoreCase = true) ||
                        failureReason.contains("Forbidden", ignoreCase = true)
                    if (isAuthError) {
                        _reconnectionState.value = ReconnectionState(
                            isReconnecting = false,
                            attempt = 0,
                            maxAttempts = maxAttempts,
                            nextRetrySeconds = 0,
                            hasExhaustedRetries = true,
                            lastError = failureReason
                        )
                        _commandErrors.tryEmit(failureReason)
                        onError(failureReason)
                        break
                    }
                    if (attempt < maxAttempts) {
                        val currentAttemptNumber = attempt + 1
                        val delaySeconds = backoffDelays.getOrElse(attempt) { 10 }
                        attempt = currentAttemptNumber

                        _reconnectionState.value = ReconnectionState(
                            isReconnecting = true,
                            attempt = attempt,
                            maxAttempts = maxAttempts,
                            nextRetrySeconds = delaySeconds,
                            hasExhaustedRetries = false,
                            lastError = failureReason
                        )

                        for (sec in delaySeconds downTo 1) {
                            if (!isActive) break
                            _reconnectionState.update { it.copy(nextRetrySeconds = sec) }
                            delay(1000L)
                        }

                        if (!isActive) break
                        _reconnectionState.update { it.copy(nextRetrySeconds = 0) }
                    } else {
                        _reconnectionState.value = ReconnectionState(
                            isReconnecting = false,
                            attempt = maxAttempts,
                            maxAttempts = maxAttempts,
                            nextRetrySeconds = 0,
                            hasExhaustedRetries = true,
                            lastError = failureReason
                        )
                        onError("Connection lost after $maxAttempts retry attempts. Tap Refresh to reconnect.")
                        break
                    }
                }
            }
        }
    }

    fun isEventStreamActive(): Boolean = streamJob?.isActive == true && _vlcStatus.value.isConnected

    fun stopStream() {
        streamJob?.cancel()
        streamJob = null
        _reconnectionState.value = ReconnectionState()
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
