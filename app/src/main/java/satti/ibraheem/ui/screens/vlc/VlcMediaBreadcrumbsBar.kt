package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import satti.ibraheem.R
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

internal data class FolderCrumb(val label: String, val path: String)

@Composable
internal fun MediaFolderBreadcrumbsBar(
    browse: VlcMediaBrowseResult,
    hasEntries: Boolean,
    showSearchAndFilters: Boolean,
    onBrowse: (String?) -> Unit,
    onToggleSearch: () -> Unit
) {
    val currentFolder = browse.currentFolder ?: return
    val breadcrumbs = remember(browse.rootFolder, currentFolder) {
        buildFolderBreadcrumbs(browse.rootFolder, currentFolder)
    }
    val upLabel = stringResource(
        if (browse.parentFolder == null) R.string.vlc_media_tab_folders else R.string.vlc_media_up
    )
    val upTextStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val upButtonNeededWidth = remember(upLabel, upTextStyle, density) {
        with(density) {
            textMeasurer.measure(upLabel, style = upTextStyle).size.width.toDp()
        } + 44.dp
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(PulseCardBgElevated)
            .border(1.dp, PulseBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        val searchSlotWidth = if (hasEntries) 56.dp else 0.dp
        val fitsInline = (maxWidth - upButtonNeededWidth - searchSlotWidth - 8.dp) >= 120.dp

        val upButton: @Composable () -> Unit = {
            FilledTonalButton(
                onClick = { onBrowse(browse.parentFolder) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("vlc_media_up_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.vlc_media_up_cd),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                    text = upLabel,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = upTextStyle
                )
            }
        }

        val breadcrumbTrail: @Composable (Modifier) -> Unit = { trailModifier ->
            if (breadcrumbs.size > 1) {
                Row(
                    modifier = trailModifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    breadcrumbs.forEachIndexed { idx, crumb ->
                        val isCurrent = idx == breadcrumbs.lastIndex
                        if (idx > 0) {
                            Text(
                                text = "/",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .then(
                                    if (!isCurrent) {
                                        Modifier.clickable { onBrowse(crumb.path) }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = crumb.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = if (isCurrent) TextPrimaryDark else PulseCyan,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = currentFolder,
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = trailModifier
                )
            }
        }

        val searchButton: @Composable () -> Unit = {
            IconButton(
                onClick = onToggleSearch,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("vlc_media_search_toggle")
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = stringResource(R.string.vlc_media_search_toggle_cd),
                    tint = if (showSearchAndFilters) PulseCyan else TextSecondaryDark
                )
            }
        }

        if (fitsInline) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                upButton()
                breadcrumbTrail(Modifier.weight(1f))
                if (hasEntries) {
                    searchButton()
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    upButton()
                    if (hasEntries) {
                        searchButton()
                    }
                }
                breadcrumbTrail(Modifier.fillMaxWidth())
            }
        }
    }
}

internal fun buildFolderBreadcrumbs(rootFolder: String?, currentFolder: String): List<FolderCrumb> {
    val cleanCurrent = trimTrailingSeparator(currentFolder)
    if (cleanCurrent.isBlank()) return emptyList()
    val separator = if (cleanCurrent.contains('\\')) '\\' else '/'
    val cleanRoot = rootFolder?.let { trimTrailingSeparator(it) }.orEmpty()

    if (cleanRoot.isNotBlank()) {
        val normRoot = cleanRoot.replace('\\', '/').lowercase(Locale.US)
        val normCurrent = cleanCurrent.replace('\\', '/').lowercase(Locale.US)
        if (normCurrent == normRoot || normCurrent.startsWith("$normRoot/")) {
            val rootLabel = VlcStatus.filenameFromPath(cleanRoot, cleanRoot)
            val crumbs = mutableListOf(FolderCrumb(rootLabel, cleanRoot))
            val suffix = cleanCurrent.substring(cleanRoot.length).trimStart('/', '\\')
            if (suffix.isNotEmpty()) {
                var acc = cleanRoot
                suffix.split('/', '\\').filter { it.isNotEmpty() }.forEach { part ->
                    acc = if (acc.endsWith(separator)) "$acc$part" else "$acc$separator$part"
                    crumbs.add(FolderCrumb(part, acc))
                }
            }
            return crumbs
        }
    }

    val parts = cleanCurrent.split('/', '\\').filter { it.isNotEmpty() }
    if (parts.size <= 1) return listOf(FolderCrumb(cleanCurrent, cleanCurrent))
    val crumbs = mutableListOf<FolderCrumb>()
    var acc = ""
    parts.forEachIndexed { idx, part ->
        acc = when {
            idx == 0 && cleanCurrent.startsWith("/") -> "/$part"
            idx == 0 -> part
            else -> "$acc$separator$part"
        }
        val pathForCrumb = if (idx == 0 && part.endsWith(":")) "$part$separator" else acc
        crumbs.add(FolderCrumb(part, pathForCrumb))
    }
    return if (crumbs.size > 4) crumbs.takeLast(4) else crumbs
}

private fun trimTrailingSeparator(path: String): String {
    val trimmed = path.trim()
    if (trimmed.length <= 1) return trimmed
    if (trimmed.length == 3 && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) {
        return trimmed
    }
    return trimmed.trimEnd('/', '\\')
}
