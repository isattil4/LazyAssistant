package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.util.AppLogger

internal class VlcCommandDispatcher(
    private val appContext: Context,
    private val host: VlcSessionHost,
    private val onSimulationFetchPlaylist: () -> Unit,
    private val onSimulationPlayItem: (String) -> Unit,
    private val onSimulationRemoveItem: (String) -> Unit,
    private val onSimulationClearPlaylist: () -> Unit
) {
    suspend fun ensureDeviceIdentity(): Pair<String, String> {
        val (curId, curName) = host.getIdentity()
        if (curId.isNotBlank() && curName.isNotBlank()) {
            CompanionHttpHelper.setDefaultDeviceIdentity(curId, curName)
            return curId to curName
        }
        return try {
            val prefs = LazyAssPreferencesRepository.getInstance(appContext)
            val resolvedId = curId.ifBlank { prefs.getDeviceId() }
            val resolvedName = curName.ifBlank { prefs.getDeviceName() }
            host.setIdentity(resolvedId, resolvedName)
            CompanionHttpHelper.setDefaultDeviceIdentity(resolvedId, resolvedName)
            resolvedId to resolvedName
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppLogger.d("VlcCommandDispatcher", "Failed loading device identity: ${e.message}")
            curId to curName
        }
    }

    suspend fun resolveDefaultProfile(): PcProfile? {
        host.activeProfile?.let { return it }
        return try {
            val dao = AppDatabase.getInstance(appContext).pcProfileDao()
            val profile = (dao.getDefaultProfile() ?: dao.getFirstProfile())?.toDomain()
            if (host.activeProfile == null && profile != null) host.cacheActiveProfile(profile)
            profile
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppLogger.d("VlcCommandDispatcher", "Failed resolving default profile: ${e.message}")
            null
        }
    }

    fun withDefaultProfile(
        emitMissingError: Boolean = true,
        onMissingProfile: (suspend (String) -> Unit)? = null,
        block: suspend (PcProfile, String, String) -> Unit
    ) {
        host.scope.launch {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                if (emitMissingError) host.commandErrors.tryEmit(NO_PROFILE_MSG)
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
        onlyIfNoError: Boolean = false,
        expectedGeneration: Long = host.currentStatusGeneration()
    ) {
        delay(delayMs)
        if (host.currentStatusGeneration() != expectedGeneration) return
        val (devId, devName) = ensureDeviceIdentity()
        val updated = host.mediaRepo.getStatus(profile, devId, devName)
        if (host.currentStatusGeneration() != expectedGeneration) return
        if (!onlyIfNoError || updated.errorMessage.isNullOrBlank()) {
            host.updateStatusIfCurrent(expectedGeneration, updated)
        }
        if (refreshPlaylist && host.currentStatusGeneration() == expectedGeneration) fetchPlaylist()
    }

    fun reportMissingProfile(command: String) {
        AppLogger.w("VlcPlayback", "Cannot send VLC command '$command': $NO_PROFILE_MSG")
        host.commandErrors.tryEmit(NO_PROFILE_MSG)
    }

    fun reportVlcCommandFailure(command: String, profile: PcProfile, err: Throwable) {
        val detail = err.message ?: "Could not reach PC"
        AppLogger.e("VlcPlayback", "VLC command '$command' failed on ${profile.name} (${profile.host}:${profile.agentPort}): $detail")
        host.commandErrors.tryEmit("VLC command failed: $detail")
    }

    fun dispatchVlcCommand(
        command: String,
        params: Map<String, String> = emptyMap(),
        forceApplyStatus: Boolean = false,
        onComplete: (() -> Unit)? = null,
        expectedGeneration: Long = host.currentStatusGeneration(),
        afterSend: (suspend (PcProfile) -> Unit)? = null
    ) {
        if (host.isSimulatedMode) {
            onComplete?.invoke()
            return
        }
        host.scope.launch {
            try {
                val profile = resolveDefaultProfile()
                if (profile == null) {
                    reportMissingProfile(command)
                    return@launch
                }
                val (devId, devName) = ensureDeviceIdentity()
                host.mediaRepo.sendCommand(profile, command, params, devId, devName)
                    .onSuccess { returnedStatus ->
                        if (returnedStatus.errorMessage.isNullOrBlank() &&
                            (forceApplyStatus || !host.isStreamActive || !host.currentStatus.isConnected)
                        ) {
                            host.updateStatusIfCurrent(
                                expectedGeneration,
                                returnedStatus.copy(latencyMs = host.currentStatus.latencyMs)
                            )
                        }
                        if (host.currentStatusGeneration() == expectedGeneration) {
                            afterSend?.invoke(profile)
                        }
                    }
                    .onFailure { err -> reportVlcCommandFailure(command, profile, err) }
            } finally {
                onComplete?.invoke()
            }
        }
    }

    fun fetchPlaylist() {
        if (host.isSimulatedMode) {
            onSimulationFetchPlaylist()
            return
        }
        withDefaultProfile(emitMissingError = false) { profile, devId, devName ->
            host.isLoadingPlaylist.value = true
            host.mediaRepo.getPlaylist(profile, devId, devName)
                .onSuccess { list ->
                    host.playlistFlow.value = list
                    host.isLoadingPlaylist.value = false
                }
                .onFailure { err ->
                    host.isLoadingPlaylist.value = false
                    AppLogger.w("VlcPlayback", "Failed to fetch VLC playlist: ${err.message}")
                }
        }
    }

    fun playPlaylistItem(itemId: String) {
        if (host.isSimulatedMode) {
            onSimulationPlayItem(itemId)
            return
        }
        host.clearRateCooldown()
        val generation = host.advanceStatusGeneration()
        dispatchVlcCommand("pl_play", mapOf("id" to itemId), expectedGeneration = generation) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 400L, refreshPlaylist = true, expectedGeneration = generation)
        }
    }

    fun removePlaylistItem(itemId: String) {
        if (host.isSimulatedMode) {
            onSimulationRemoveItem(itemId)
            return
        }
        host.playlistFlow.update { list -> list.filterNot { it.id == itemId } }
        dispatchVlcCommand("pl_delete", mapOf("id" to itemId)) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 300L, refreshPlaylist = true)
        }
    }

    fun clearPlaylist() {
        if (host.isSimulatedMode) {
            onSimulationClearPlaylist()
            return
        }
        val generation = host.advanceStatusGeneration()
        host.playlistFlow.value = emptyList()
        host.mutateStatus { state ->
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
        host.ensureTickerState()
        host.clearMediaNotification()
        dispatchVlcCommand("pl_empty", expectedGeneration = generation) { profile ->
            refreshStatusAfterCommand(profile, delayMs = 300L, refreshPlaylist = true, expectedGeneration = generation)
        }
    }

    companion object {
        internal const val NO_PROFILE_MSG = "No PC profile selected. Add or select a PC in Devices."
    }
}
