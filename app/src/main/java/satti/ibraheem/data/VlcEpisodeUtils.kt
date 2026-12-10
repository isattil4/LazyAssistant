package satti.ibraheem.data

import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaKind
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcStatus
import java.util.Locale

internal object VlcEpisodeUtils {

    private val NATURAL_SPLIT_REGEX = Regex("""(\d+)|(\D+)""")
    private val SE_REGEX = Regex("""(?:^|[.\s_\-\[\]()])(S(\d{1,3})E(\d{1,4}))(?:$|[.\s_\-\[\]()])""", RegexOption.IGNORE_CASE)
    private val NXN_REGEX = Regex("""(?:^|[.\s_\-\[\]()])((\d{1,3})x(\d{1,4}))(?:$|[.\s_\-\[\]()])""", RegexOption.IGNORE_CASE)
    private val EP_REGEX = Regex("""(?:^|[.\s_\-\[\]()])(E(?:p|pisode)?[.\s_-]*(\d{1,4}))(?:$|[.\s_\-\[\]()])""", RegexOption.IGNORE_CASE)
    private val PART_REGEX = Regex("""(?:^|[.\s_\-\[\]()])(Part[.\s_-]*(\d{1,3}))(?:$|[.\s_\-\[\]()])""", RegexOption.IGNORE_CASE)
    private val LEADING_NUM_REGEX = Regex("""^\d{1,4}(?:[.\s_\-]|$)""")
    private val PREFIX_CLEAN_REGEX = Regex("""[\s._\-]+""")
    private val NUMBER_TOKEN_REGEX = Regex("""\d+""")
    private val TOKEN_SPLIT_REGEX = Regex("""[^a-z0-9]+""")

    private val IGNORED_MEDIA_NAMES = setOf(
        "",
        "no media loaded",
        "no media playing",
        "active playback",
        "vlc media player"
    )

    private val STOP_TOKENS = setOf(
        "the", "and", "for", "with", "season", "episode", "series", "complete",
        "mkv", "mp4", "avi", "mov", "webm", "wmv", "m4v", "mp3", "flac",
        "720p", "1080p", "2160p", "480p", "webrip", "web", "hdrip", "bluray", "x264", "x265", "hevc"
    )

    private data class EpisodeMatchInfo(
        val label: String,
        val prefix: String
    )

    fun compareNatural(a: String, b: String): Int {
        val stemA = a.trim().substringBeforeLast('.', a.trim()).lowercase(Locale.US)
        val stemB = b.trim().substringBeforeLast('.', b.trim()).lowercase(Locale.US)
        val tokensA = NATURAL_SPLIT_REGEX.findAll(stemA).map { it.value }.toList()
        val tokensB = NATURAL_SPLIT_REGEX.findAll(stemB).map { it.value }.toList()
        val count = minOf(tokensA.size, tokensB.size)
        for (i in 0 until count) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            val numA = ta.toLongOrNull()
            val numB = tb.toLongOrNull()
            val cmp = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1
                numB != null -> 1
                else -> ta.compareTo(tb)
            }
            if (cmp != 0) return cmp
        }
        val sizeCmp = tokensA.size.compareTo(tokensB.size)
        if (sizeCmp != 0) return sizeCmp
        return a.lowercase(Locale.US).compareTo(b.lowercase(Locale.US))
    }

    private fun parseEpisodeMatch(filename: String): EpisodeMatchInfo? {
        val stem = filename.trim().substringBeforeLast('.', filename.trim())
        SE_REGEX.find(stem)?.let { m ->
            val season = m.groupValues[2].toIntOrNull() ?: return@let
            val ep = m.groupValues[3].toIntOrNull() ?: return@let
            val prefix = PREFIX_CLEAN_REGEX.replace(stem.substring(0, m.range.first), " ").trim().lowercase(Locale.US)
            return EpisodeMatchInfo(String.format(Locale.US, "S%02dE%02d", season, ep), prefix)
        }
        NXN_REGEX.find(stem)?.let { m ->
            val season = m.groupValues[2].toIntOrNull() ?: return@let
            val ep = m.groupValues[3].toIntOrNull() ?: return@let
            val prefix = PREFIX_CLEAN_REGEX.replace(stem.substring(0, m.range.first), " ").trim().lowercase(Locale.US)
            return EpisodeMatchInfo(String.format(Locale.US, "%dx%02d", season, ep), prefix)
        }
        EP_REGEX.find(stem)?.let { m ->
            val ep = m.groupValues[2].toIntOrNull() ?: return@let
            val prefix = PREFIX_CLEAN_REGEX.replace(stem.substring(0, m.range.first), " ").trim().lowercase(Locale.US)
            return EpisodeMatchInfo("Ep $ep", prefix)
        }
        PART_REGEX.find(stem)?.let { m ->
            val part = m.groupValues[2].toIntOrNull() ?: return@let
            val prefix = PREFIX_CLEAN_REGEX.replace(stem.substring(0, m.range.first), " ").trim().lowercase(Locale.US)
            return EpisodeMatchInfo("Part $part", prefix)
        }
        return null
    }

    fun extractEpisodeLabel(filename: String): String = parseEpisodeMatch(filename)?.label.orEmpty()

    private fun episodesMatch(a: EpisodeMatchInfo, b: EpisodeMatchInfo): Boolean {
        if (a.label != b.label) return false
        return a.prefix.isBlank() || b.prefix.isBlank() || a.prefix == b.prefix
    }

    private fun looksRelatedEpisode(currName: String, nextName: String): Boolean {
        val currEp = parseEpisodeMatch(currName)
        val nextEp = parseEpisodeMatch(nextName)
        if (currEp != null && nextEp != null) {
            return if (currEp.prefix.isNotBlank() && nextEp.prefix.isNotBlank()) {
                currEp.prefix == nextEp.prefix
            } else {
                true
            }
        }
        val currStem = currName.substringBeforeLast('.', currName).trim().lowercase(Locale.US)
        val nextStem = nextName.substringBeforeLast('.', nextName).trim().lowercase(Locale.US)
        if (LEADING_NUM_REGEX.containsMatchIn(currStem) && LEADING_NUM_REGEX.containsMatchIn(nextStem)) {
            return true
        }
        val currSkel = NUMBER_TOKEN_REGEX.replace(currStem, "#")
        val nextSkel = NUMBER_TOKEN_REGEX.replace(nextStem, "#")
        return "#" in currSkel && currSkel == nextSkel
    }

    fun mediaHintsFor(status: VlcStatus): List<String> {
        val rawHints = listOf(status.filename, status.title)
        val result = ArrayList<String>(2)
        val seen = HashSet<String>(2)
        for (raw in rawHints) {
            val cleaned = raw.trim()
            val lower = cleaned.lowercase(Locale.US)
            if (lower !in IGNORED_MEDIA_NAMES && seen.add(lower)) {
                result.add(cleaned)
            }
        }
        return result
    }

    fun matchesMediaHint(candidateNameOrPath: String, hints: List<String>): Boolean {
        if (hints.isEmpty()) return false
        val candBase = candidateNameOrPath.substringAfterLast('/').substringAfterLast('\\').trim()
        if (candBase.isBlank()) return false
        val candEp = parseEpisodeMatch(candBase)
        return hints.any { hint ->
            val hintBase = hint.substringAfterLast('/').substringAfterLast('\\').trim()
            if (hintBase.isBlank()) return@any false
            if (candBase.equals(hintBase, ignoreCase = true)) return@any true
            if (candEp != null) {
                val hintEp = parseEpisodeMatch(hintBase)
                if (hintEp != null && episodesMatch(candEp, hintEp)) return@any true
            }
            false
        }
    }

    fun folderMatchScore(folderName: String, folderPath: String, hints: List<String>): Int {
        if (hints.isEmpty()) return 0
        val haystack = "$folderName $folderPath".lowercase(Locale.US)
        var score = 0
        val tokens = HashSet<String>()
        for (hint in hints) {
            val ep = parseEpisodeMatch(hint)
            if (ep != null && ep.prefix.isNotBlank()) {
                if (haystack.contains(ep.prefix)) score += 10
                TOKEN_SPLIT_REGEX.split(ep.prefix).filter { it.length >= 3 && it !in STOP_TOKENS }.forEach { tokens.add(it) }
            }
            TOKEN_SPLIT_REGEX.split(hint.lowercase(Locale.US))
                .filter { it.length >= 3 && it !in STOP_TOKENS && !SE_REGEX.matches(it) }
                .forEach { tokens.add(it) }
        }
        for (tok in tokens) {
            if (haystack.contains(tok)) score += 2
        }
        return score
    }

    fun findNextEpisodeInFolder(
        currentNameOrPath: String,
        entries: List<VlcMediaEntry>,
        currentPath: String? = null,
        isFinished: Boolean = false
    ): VlcNextEpisodeInfo? {
        val playable = entries
            .filter { !it.isDirectory && (it.resolvedMediaKind == VlcMediaKind.VIDEO || it.resolvedMediaKind == VlcMediaKind.AUDIO) }
            .sortedWith { a, b -> compareNatural(a.name, b.name) }
        if (playable.size < 2) return null

        val normTargetPath = currentPath?.trim()?.takeIf { it.isNotBlank() }
        val baseName = currentNameOrPath.substringAfterLast('/').substringAfterLast('\\').trim()
        var idx = when {
            normTargetPath != null -> playable.indexOfFirst { it.path.equals(normTargetPath, ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: playable.indexOfFirst { it.name.equals(baseName, ignoreCase = true) }
            baseName.isNotBlank() -> playable.indexOfFirst { it.name.equals(baseName, ignoreCase = true) }
            else -> -1
        }
        if (idx < 0 && baseName.isNotBlank()) {
            val hintEp = parseEpisodeMatch(baseName)
            if (hintEp != null) {
                idx = playable.indexOfFirst { item ->
                    val itemEp = parseEpisodeMatch(item.name) ?: return@indexOfFirst false
                    episodesMatch(hintEp, itemEp)
                }
            }
        }
        if (idx < 0 || idx + 1 >= playable.size) return null

        val currItem = playable[idx]
        val nextItem = playable[idx + 1]
        if (!looksRelatedEpisode(currItem.name, nextItem.name)) return null

        return VlcNextEpisodeInfo(
            name = nextItem.name,
            path = nextItem.path,
            episodeLabel = extractEpisodeLabel(nextItem.name),
            afterName = currItem.name,
            isFinished = isFinished
        )
    }

    fun resolveNextEpisodeFromBrowse(
        status: VlcStatus,
        browse: VlcMediaBrowseResult
    ): VlcNextEpisodeInfo? {
        if (!status.hasActiveMedia) return null
        val hints = mediaHintsFor(status)
        if (hints.isEmpty()) return null

        if (browse.entries.isNotEmpty()) {
            for (hint in hints) {
                findNextEpisodeInFolder(currentNameOrPath = hint, entries = browse.entries)?.let {
                    return it
                }
            }
        }

        val candidate = browse.nextEpisode
        if (candidate != null && candidate.path.isNotBlank() && candidate.name.isNotBlank()) {
            if (candidate.afterName.isNotBlank() && matchesMediaHint(candidate.afterName, hints)) {
                return candidate
            }
        }
        return null
    }
}
