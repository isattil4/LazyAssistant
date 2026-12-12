package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.util.AppLogger

internal class VlcCommandDispatcher(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val mediaRepo: VlcMediaRepository,
    private val statusFlow: MutableStateFlow<VlcStatus>,
    private val playlistFlow: MutableStateFlow<List<VlcPlaylistItem>>,
    private val isLoadingPlaylist: MutableStateFlow<Boolean>,
    private val commandErrors: MutableSharedFlow<String>,
    private val isSimulatedMode: () -> Boolean,
    private val isStreamActive: () -> Boolean,
    private val getActiveProfile: () -> PcProfile?,
    private val cacheActiveProfile: (PcProfile) -> Unit,
    private val getIdentity: () -> Pair<String, String>,
    private val setIdentity: (String, String) -> Unit,
    private val updateStatus: (VlcStatus) -> Unit,
    private val clearRateCooldown: () -> Unit = {},
    private val ensureTickerState: () -> Unit,
    private val clearMediaNotification: () -> Unit,
    private val onSimulationFetchPlaylist: () -> Unit,
    private val onSimulationPlayItem: (String) -> Unit,
    private val onSimulationRemoveItem: (String) -> Unit,
    private val onSimulationClearPlaylist: () -> Unit
) {
    suspend fun ensureDeviceIdentity(): Pair<String, String> {
        val (curId, curName) = getIdentity()
        if (curId.isNotBlank() && curName.isNotBlank()) {
            CompanionHttpHelper.setDefaultDeviceIdentity(curId, curName)
            return curId to curName
        }
        return try {
            val prefs = LazyAssPreferencesRepository.getInstance(appContext)
            val resolvedId = curId.ifBlank { prefs.getDeviceId() }
            val resolvedName = curName.ifBlank { prefs.getDeviceName() }
            setIdentity(resolvedId, resolvedName)
            CompanionHttpHelper.setDefaultDeviceIdentity(resolvedId, resolvedName)
            resolvedId to resolvedName
        } catch (_: Exception) {
            curId to curName
        }
    }

    suspend fun resolveDefaultProfile(): PcProfile? {
        getActiveProfile()?.let { return it }
        return try {
            val dao = AppDatabase.getInstance(appContext).pcProfileDao()
            val profile = (dao.getDefaultProfile() ?: dao.getFirstProfile())?.toDomain()
            if (getActiveProfile() == null && profile != null) cacheActiveProfile(profile)
            profile
        } catch (_: Exception) {
            null
        }
    }

    fun withDefaultProfile(
        emitMissingError: Boolean = true,
        onMissingProfile: (suspend (String) -> Unit)? = null,
        block: suspend (PcProfile, String, String) -> Unit
    ) {
        scope.launch {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                if (emitMissingError) commandErrors.tryEmit(NO_PROFILE_MSG)
                onMissingProfile?.invoke(NO_PROFILE_MSG)
                return@launch
            }
            val (devId, devName) = ensureDeviceIdentity()
            block(profile, devId, devName)
        }
    }

    suspend fun refreshStatusAfterCommand(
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
        if (refreshPlaylist) fetchPlaylist()
    }

    fun reportMissingProfile(command: String) {
        AppLogger.w("VlcPlayback", "Cannot send VLC command '$command': $NO_PROFILE_MSG")
        commandErrors.tryEmit(NO_PROFILE_MSG)
    }

    fun reportVlcCommandFailure(command: String, profile: PcProfile, err: Throwable) {
        val detail = err.message ?: "Could not reach PC"
        AppLogger.e("VlcPlayback", "VLC command '$command' failed on ${profile.name} (${profile.host}:${profile.agentPort}): $detail")
        commandErrors.tryEmit("VLC command failed: $detail")
    }

    fun dispatchVlcCommand(
        command: String,
        params: Map<String, String> = emptyMap(),
        forceApplyStatus: Boolean = false,
        onComplete: (() -> Unit)? = null,
        afterSend: (suspend (PcProfile) -> Unit)? = null
    ) {
        if (isSimulatedMode()) {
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
                        if (returnedStatus.errorMessage.isNullOrBlank() &&
                            (forceApplyStatus || !isStreamActive() || !statusFlow.value.isConnected)
                        ) {
                            updateStatus(returnedStatus.copy(latencyMs = statusFlow.value.latencyMs))
                        }
                        afterSend?.invoke(profile)
                    }
                    .onFailure { err -> reportVlcCommandFailure(command, profile, err) }
            } finally {
                onComplete?.invoke()
            }
        }
    }

    fun fetchPlaylist() {
        if (isSimulatedMode()) {
            onSimulationFetchPlaylist()
            return
        }
        withDefaultProfile(emitMissingError = false) { profile, devId, devName ->
            isLoadingPlaylist.value = true
            mediaRepo.getPlaylist(profile, devId, devName)
                .onSuccess { list ->
                    playlistFlow.value = list
                    isLoadingPlaylist.value = false
                }
                .onFailure { err ->
                    isLoadingPlaylist.value = false
                    AppLogger.w("VlcPlayback", "Failed to fetch VLC playlist: ${err.message}")
                }
        }
    }

    fun playPlaylistItem(itemId: String) {
        if (isSimulatedMode()) {
            onSimulationPlayItem(itemId)
            return
        }
        clearRateCooldown()
        dispatchVlcCommand("pl_play", mapOf("id" to itemId)) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 400L, refreshPlaylist = true)
        }
    }

    fun removePlaylistItem(itemId: String) {
        if (isSimulatedMode()) {
            onSimulationRemoveItem(itemId)
            return
        }
        playlistFlow.update { list -> list.filterNot { it.id == itemId } }
        dispatchVlcCommand("pl_delete", mapOf("id" to itemId)) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 300L, refreshPlaylist = true)
        }
    }

    fun clearPlaylist() {
        if (isSimulatedMode()) {
            onSimulationClearPlaylist()
            return
        }
        playlistFlow.value = emptyList()
        statusFlow.update { state ->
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
        clearMediaNotification()
        dispatchVlcCommand("pl_empty") { profile ->
            refreshStatusAfterCommand(profile, delayMs = 300L, refreshPlaylist = true)
        }
    }

    companion object {
        internal const val NO_PROFILE_MSG = "No PC profile selected. Add or select a PC in Devices."
    }
}
