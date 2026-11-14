package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.service.VlcMediaNotificationManager
import kotlin.math.abs

class VlcPlaybackRepository private constructor(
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

    private val _reconnectionState = MutableStateFlow(ReconnectionState())
    val reconnectionState: StateFlow<ReconnectionState> = _reconnectionState.asStateFlow()

    @Volatile
    var activeProfile: PcProfile? = null
        private set

    @Volatile
    var isSimulatedMode: Boolean = false
        private set

    @Volatile
    var seekSeconds: Int = 10
        private set

    private var streamJob: Job? = null
    private var tickerJob: Job? = null

    private var lastNotifiedStatus: VlcStatus? = null
    private var lastNotifiedSeekSeconds: Int = -1

    fun setActiveProfile(profile: PcProfile?, simulated: Boolean) {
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
                    timeSeconds = 142,
                    lengthSeconds = 412,
                    positionPercent = 142f / 412f,
                    volumePercent = 90,
                    playbackRate = 1.0f
                )
            )
        } else {
            ensureTickerState()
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
        _vlcStatus.value = status
        ensureTickerState()

        if (!status.isConnected) {
            if (previous?.isConnected == true) {
                lastNotifiedStatus = null
                VlcMediaNotificationManager.cancelNotification(appContext)
            }
            return
        }

        val shouldSyncNotification = previous == null ||
            previous.isConnected != status.isConnected ||
            previous.state != status.state ||
            previous.title != status.title ||
            previous.artist != status.artist ||
            previous.album != status.album ||
            previous.lengthSeconds != status.lengthSeconds ||
            previous.playbackRate != status.playbackRate ||
            lastNotifiedSeekSeconds != seekSeconds ||
            abs(status.timeSeconds - previous.timeSeconds) > 2L

        if (shouldSyncNotification) {
            syncNotification()
        }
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
            val db = AppDatabase.getInstance(appContext)
            val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
            activeProfile = profile
            profile
        } catch (_: Exception) {
            null
        }
    }

    private fun dispatchVlcCommand(
        command: String,
        params: Map<String, String> = emptyMap(),
        afterSend: (suspend (PcProfile) -> Unit)? = null
    ) {
        if (isSimulatedMode) return
        scope.launch {
            val profile = resolveDefaultProfile() ?: return@launch
            mediaRepo.sendCommand(profile, command, params)
            afterSend?.invoke(profile)
        }
    }

    fun togglePlayPause() {
        val current = _vlcStatus.value.state
        val next = if (current == PlaybackState.PLAYING) PlaybackState.PAUSED else PlaybackState.PLAYING
        _vlcStatus.update { it.copy(state = next) }
        ensureTickerState()
        syncNotification()
        dispatchVlcCommand("pl_pause")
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

    fun next() {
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
            return
        }
        dispatchVlcCommand("pl_next")
    }

    fun previous() {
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
            return
        }
        dispatchVlcCommand("pl_previous")
    }

    fun seekDelta(deltaSeconds: Int) {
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
        dispatchVlcCommand("seek", mapOf("val" to param))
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
            _isLoadingPlaylist.value = true
            mediaRepo.getPlaylist(profile)
                .onSuccess { list ->
                    _playlist.value = list
                    _isLoadingPlaylist.value = false
                }
                .onFailure {
                    _isLoadingPlaylist.value = false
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
            val updated = mediaRepo.getStatus(profile)
            updateStatus(updated)
            fetchPlaylist()
        }
    }

    fun setAudioTrack(trackId: Int) {
        dispatchVlcCommand("audio_track", mapOf("val" to trackId.toString()))
    }

    fun setSubtitleTrack(trackId: Int) {
        dispatchVlcCommand("subtitle_track", mapOf("val" to trackId.toString()))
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
            var attempt = 0
            val maxAttempts = 3
            val backoffDelays = listOf(2, 5, 10)

            while (isActive) {
                var streamFailed = false
                var failureReason = "VLC stream disconnected"

                try {
                    mediaRepo.streamVlcEvents(profile).collect { newStatus ->
                        if (!newStatus.isConnected && !newStatus.errorMessage.isNullOrBlank()) {
                            streamFailed = true
                            failureReason = newStatus.errorMessage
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
