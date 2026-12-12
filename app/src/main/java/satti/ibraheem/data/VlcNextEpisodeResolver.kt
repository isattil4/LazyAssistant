package satti.ibraheem.data

import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcStatus
import java.util.Locale

internal class VlcNextEpisodeResolver(
    private val host: VlcSessionHost
) {
    private val fallbackLock = Any()
    private var lastFallbackLookupKey: String? = null
    private var fallbackLookupJob: Job? = null

    fun resetNextEpisodeFallback() {
        synchronized(fallbackLock) {
            lastFallbackLookupKey = null
            fallbackLookupJob?.cancel()
            fallbackLookupJob = null
        }
    }

    private fun fallbackLookupKeyFor(status: VlcStatus): String? {
        if (!status.hasActiveMedia) return null
        return VlcEpisodeUtils.mediaHintsFor(status).firstOrNull()?.lowercase(Locale.US)
    }

    fun syncNextEpisodeFromBrowse(browseResult: VlcMediaBrowseResult) {
        val latest = host.currentStatus
        if (!latest.hasActiveMedia || latest.nextEpisode != null) return
        val matched = VlcEpisodeUtils.resolveNextEpisodeFromBrowse(latest, browseResult) ?: return
        host.mutateStatus { curr ->
            if (!curr.hasActiveMedia || curr.nextEpisode != null) curr
            else curr.copy(nextEpisode = matched)
        }
    }

    fun ensureNextEpisodeFromAllowedFoldersIfNeeded(status: VlcStatus) {
        if (host.isSimulatedMode || !status.hasActiveMedia || status.nextEpisode != null) return
        val lookupKey = fallbackLookupKeyFor(status) ?: return
        synchronized(fallbackLock) {
            if (lastFallbackLookupKey == lookupKey) return
            lastFallbackLookupKey = lookupKey
            fallbackLookupJob?.cancel()
            fallbackLookupJob = host.scope.launch {
                delay(NEXT_EPISODE_FALLBACK_DEBOUNCE_MS)
                val latest = host.currentStatus
                if (!latest.hasActiveMedia || latest.nextEpisode != null) return@launch
                if (fallbackLookupKeyFor(latest) != lookupKey) return@launch

                val profile = host.activeProfile ?: host.resolveDefaultProfile() ?: return@launch
                val (devId, devName) = host.ensureDeviceIdentity()
                val resolved = resolveNextEpisodeViaAllowedFolders(profile, devId, devName, latest)
                    ?: return@launch

                host.mutateStatus { curr ->
                    if (!curr.hasActiveMedia || curr.nextEpisode != null) curr
                    else if (fallbackLookupKeyFor(curr) != lookupKey) curr
                    else curr.copy(nextEpisode = resolved)
                }
            }
        }
    }

    private suspend fun resolveNextEpisodeViaAllowedFolders(
        profile: PcProfile,
        devId: String,
        devName: String,
        status: VlcStatus
    ): VlcNextEpisodeInfo? {
        val hints = VlcEpisodeUtils.mediaHintsFor(status)
        if (hints.isEmpty()) return null

        val rootBrowse = host.mediaRepo.browseMedia(profile, null, devId, devName).getOrNull() ?: return null
        if (host.currentStatus.nextEpisode != null) return null

        // 1. Direct parent folder of matching recent file item
        val matchingRecent = rootBrowse.recent.firstOrNull { recent ->
            !recent.mediaType.equals("stream", ignoreCase = true) &&
                recent.target.isNotBlank() &&
                VlcEpisodeUtils.matchesMediaHint(recent.name.ifBlank { recent.target }, hints)
        }
        if (matchingRecent != null) {
            val parentFolder = matchingRecent.target
                .replace('\\', '/')
                .substringBeforeLast('/', "")
                .trim()
            if (parentFolder.isNotBlank()) {
                val parentBrowse = host.mediaRepo.browseMedia(profile, parentFolder, devId, devName).getOrNull()
                if (parentBrowse != null) {
                    VlcEpisodeUtils.resolveNextEpisodeFromBrowse(status, parentBrowse)?.let { return it }
                }
            }
        }

        // 2. Top-scoring shared media folders queried concurrently (+ up to 1 child directory level)
        val rankedRoots = rootBrowse.folders
            .sortedByDescending { VlcEpisodeUtils.folderMatchScore(it.name, it.path, hints) }
            .take(3)
        if (rankedRoots.isEmpty()) return null

        val rootBrowses = coroutineScope {
            rankedRoots.map { folder ->
                async {
                    if (host.currentStatus.nextEpisode != null) null
                    else host.mediaRepo.browseMedia(profile, folder.path, devId, devName).getOrNull()
                }
            }.awaitAll()
        }

        for (dirBrowse in rootBrowses) {
            if (dirBrowse == null) continue
            VlcEpisodeUtils.resolveNextEpisodeFromBrowse(status, dirBrowse)?.let { return it }
        }

        for (dirBrowse in rootBrowses) {
            if (dirBrowse == null) continue
            if (host.currentStatus.nextEpisode != null) return null
            val matchingChildDirs = dirBrowse.entries
                .asSequence()
                .filter { it.isDirectory }
                .map { it to VlcEpisodeUtils.folderMatchScore(it.name, it.path, hints) }
                .filter { (_, score) -> score > 0 }
                .sortedByDescending { (_, score) -> score }
                .take(2)
                .map { (entry, _) -> entry }
                .toList()
            if (matchingChildDirs.isEmpty()) continue

            val childBrowses = coroutineScope {
                matchingChildDirs.map { childDir ->
                    async {
                        if (host.currentStatus.nextEpisode != null) null
                        else host.mediaRepo.browseMedia(profile, childDir.path, devId, devName).getOrNull()
                    }
                }.awaitAll()
            }
            for (childBrowse in childBrowses) {
                if (childBrowse != null) {
                    VlcEpisodeUtils.resolveNextEpisodeFromBrowse(status, childBrowse)?.let { return it }
                }
            }
        }
        return null
    }

    private companion object {
        const val NEXT_EPISODE_FALLBACK_DEBOUNCE_MS = 350L
    }
}
