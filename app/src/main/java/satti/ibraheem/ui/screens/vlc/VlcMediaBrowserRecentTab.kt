package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun RecentTabContent(
    browse: VlcMediaBrowseResult,
    onPlayOrQueue: (String, String, Boolean) -> Unit,
    onClearResume: (String, String, String) -> Unit = { _, _, _ -> },
    onRemoveRecent: (String, String) -> Unit,
    onClearRecent: () -> Unit
) {
    val recentItems = remember(browse.recent) { browse.recent.take(4) }
    if (recentItems.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PulseCardBgElevated)
                .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                .padding(16.dp)
                .testTag("vlc_recent_empty")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.History, contentDescription = null, tint = TextMutedDark)
                Text(
                    text = stringResource(R.string.vlc_media_recent_empty),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.vlc_media_recent_header, recentItems.size),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseAmber,
                    letterSpacing = 1.sp
                )
            )
            TextButton(
                onClick = onClearRecent,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("vlc_recent_clear_all")
            ) {
                Text(
                    text = stringResource(R.string.vlc_playlist_clear_all),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = TextSecondaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
        }

        recentItems.forEachIndexed { idx, item ->
            key(item.target, item.mediaType) {
                val isStream = item.mediaType.equals("stream", ignoreCase = true)
                val progressFraction = remember(item.resumeTimeSeconds, item.lengthSeconds) {
                    if (item.resumeTimeSeconds >= 10L && item.lengthSeconds > 0L) {
                        (item.resumeTimeSeconds.toFloat() / item.lengthSeconds.toFloat()).coerceIn(0.02f, 1f)
                    } else {
                        null
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PulseCardBgElevated)
                        .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                        .clickable { onPlayOrQueue(item.target, item.mediaType, false) }
                        .testTag("vlc_recent_item_$idx")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isStream) Icons.Default.Link else Icons.Default.Movie,
                            contentDescription = null,
                            tint = if (isStream) PulseCyan else PulseAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp)
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = TextPrimaryDark,
                                    fontWeight = FontWeight.Medium
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (item.formattedResumeTime.isNotBlank()) {
                                    MediaTypeBadge(
                                        label = stringResource(R.string.vlc_browser_resume_badge, item.formattedResumeTime),
                                        color = PulseAmber,
                                        modifier = Modifier.testTag("vlc_recent_resume_badge_$idx")
                                    )
                                }
                                Text(
                                    text = if (isStream) item.target else stringResource(R.string.vlc_media_local_file),
                                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (item.resumeTimeSeconds >= 10L) {
                            IconButton(
                                onClick = { onClearResume(item.target, item.name, item.name) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("vlc_recent_clear_resume_$idx")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RestartAlt,
                                    contentDescription = stringResource(R.string.vlc_resume_clear_cd, item.name),
                                    tint = PulseAmber
                                )
                            }
                        }
                        IconButton(
                            onClick = { onPlayOrQueue(item.target, item.mediaType, true) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("vlc_recent_enqueue_$idx")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                contentDescription = stringResource(R.string.vlc_media_queue_cd, item.name),
                                tint = PulseAmber
                            )
                        }
                        IconButton(
                            onClick = { onRemoveRecent(item.target, item.mediaType) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("vlc_recent_remove_$idx")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.vlc_media_recent_remove_cd, item.name),
                                tint = TextMutedDark
                            )
                        }
                    }
                    if (progressFraction != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(PulseBorder.copy(alpha = 0.4f))
                                .testTag("vlc_recent_progress_$idx")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressFraction)
                                    .fillMaxHeight()
                                    .background(PulseAmber)
                            )
                        }
                    }
                }
            }
        }
    }
}
