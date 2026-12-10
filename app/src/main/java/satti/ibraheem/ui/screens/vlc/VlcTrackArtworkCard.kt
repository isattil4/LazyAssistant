package satti.ibraheem.ui.screens.vlc

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

internal val VLC_VIDEO_EXTENSIONS = listOf(
    ".mp4", ".mkv", ".avi", ".mov", ".webm", ".wmv", ".m4v", ".ts", ".flv"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VlcTrackArtworkCard(
    vlc: VlcStatus,
    isPlaying: Boolean,
    isVideoMedia: Boolean,
    isCompactHeight: Boolean,
    artworkSize: Dp,
    artworkBitmap: Bitmap? = null,
    onOpenTracks: () -> Unit,
    onOpenPlaylist: () -> Unit,
    onOpenEndAction: () -> Unit,
    onOpenMediaBrowser: () -> Unit,
    onOpenTools: () -> Unit,
    showEndAction: Boolean = true,
    @Suppress("UNUSED_PARAMETER") highlightNextEpisode: Boolean = false,
    onPlayNextEpisode: ((String) -> Unit)? = null
) {
    // Only tick frame animation while actively playing audio (zero frame overhead when paused/video)
    val shouldSpinVinyl = isPlaying && !isVideoMedia
    val vinylRotationState = rememberVinylRotationState(shouldSpin = shouldSpinVinyl)
    val accent = if (isVideoMedia) PulseCyan else PulseAmber
    val nextEp = vlc.nextEpisode

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vlc_track_info_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isCompactHeight) 16.dp else 20.dp)
        ) {
            val isVeryNarrow = maxWidth < 276.dp

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isVeryNarrow && nextEp != null && onPlayNextEpisode != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VlcMediaTypePill(isVideoMedia = isVideoMedia, accent = accent)
                        VlcNextEpisodeCornerButton(
                            nextEpisode = nextEp,
                            onClick = { onPlayNextEpisode(nextEp.path) },
                            modifier = Modifier.testTag("vlc_next_episode_chip")
                        )
                    }
                } else {
                    VlcMediaTypePill(isVideoMedia = isVideoMedia, accent = accent)
                }

                Spacer(modifier = Modifier.height(if (isCompactHeight) 10.dp else 14.dp))

                val validArtwork = remember(artworkBitmap) {
                    artworkBitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
                }
                val artworkShape = if (isVideoMedia && validArtwork != null) {
                    RoundedCornerShape(16.dp)
                } else {
                    CircleShape
                }
                val mediaTitleForCd = vlc.title.ifBlank { stringResource(R.string.vlc_player_name) }

                Box(
                    modifier = Modifier
                        .size(artworkSize)
                        .clip(artworkShape)
                        .background(PulseCardBgElevated)
                        .border(
                            2.dp,
                            if (isPlaying) accent else PulseBorder,
                            artworkShape
                        )
                        .graphicsLayer {
                            rotationZ = if (shouldSpinVinyl) vinylRotationState.value else 0f
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (validArtwork != null) {
                        Image(
                            bitmap = validArtwork,
                            contentDescription = stringResource(R.string.vlc_artwork_cd, mediaTitleForCd),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("vlc_artwork_image")
                        )
                        if (!isVideoMedia) {
                            // Subtle vinyl spindle ring over album cover
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(PulseCardBg.copy(alpha = 0.85f))
                                    .border(1.5.dp, accent, CircleShape)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(if (isCompactHeight) 44.dp else 52.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.2f))
                                .border(1.dp, accent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    isVideoMedia -> Icons.Default.Movie
                                    isPlaying -> Icons.Default.GraphicEq
                                    else -> Icons.Default.MusicNote
                                },
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(if (isCompactHeight) 22.dp else 26.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (isCompactHeight) 12.dp else 16.dp))

                Text(
                    text = vlc.title.ifBlank { stringResource(R.string.vlc_no_media_loaded) },
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("vlc_track_title")
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when {
                        vlc.artist.isNotBlank() -> vlc.artist
                        vlc.album.isNotBlank() -> vlc.album
                        else -> stringResource(R.string.vlc_player_name)
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondaryDark),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(12.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VlcQuickActionChip(
                        icon = Icons.Default.Subtitles,
                        label = stringResource(R.string.vlc_chip_subtitles),
                        iconTint = PulseCyan,
                        onClick = onOpenTracks,
                        modifier = Modifier.testTag("vlc_subtitles_button")
                    )

                    VlcQuickActionChip(
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        label = stringResource(R.string.vlc_chip_playlist),
                        iconTint = PulseAmber,
                        onClick = onOpenPlaylist
                    )

                    if (showEndAction) {
                        VlcQuickActionChip(
                            icon = Icons.Default.Timer,
                            label = if (vlc.endAction.armed) {
                                val timerName = vlc.endAction.action?.title ?: stringResource(R.string.vlc_timer_fallback)
                                stringResource(R.string.vlc_chip_timer_on, timerName)
                            } else {
                                stringResource(R.string.vlc_chip_on_finish)
                            },
                            iconTint = PulseAmber,
                            highlighted = vlc.endAction.armed,
                            onClick = onOpenEndAction,
                            modifier = Modifier.testTag("vlc_end_action_button")
                        )
                    }

                    VlcQuickActionChip(
                        icon = Icons.Default.FolderOpen,
                        label = stringResource(R.string.vlc_chip_browse),
                        iconTint = PulseCyan,
                        onClick = onOpenMediaBrowser,
                        modifier = Modifier.testTag("vlc_media_browser_button")
                    )

                    VlcQuickActionChip(
                        icon = Icons.Default.Tune,
                        label = stringResource(R.string.vlc_chip_tools),
                        iconTint = PulseAmber,
                        onClick = onOpenTools,
                        modifier = Modifier.testTag("vlc_tools_button")
                    )
                }
            }

            if (!isVeryNarrow && nextEp != null && onPlayNextEpisode != null) {
                VlcNextEpisodeCornerButton(
                    nextEpisode = nextEp,
                    onClick = { onPlayNextEpisode(nextEp.path) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("vlc_next_episode_chip")
                )
            }
        }
    }
}

@Composable
private fun VlcMediaTypePill(
    isVideoMedia: Boolean,
    accent: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(
                1.dp,
                accent.copy(alpha = 0.35f),
                RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .testTag("vlc_media_type_pill")
    ) {
        Text(
            text = stringResource(
                if (isVideoMedia) R.string.vlc_badge_video else R.string.vlc_badge_audio
            ),
            style = MaterialTheme.typography.labelSmall.copy(
                color = accent,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp
            )
        )
    }
}

@Composable
private fun VlcNextEpisodeCornerButton(
    nextEpisode: VlcNextEpisodeInfo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val labelTarget = nextEpisode.episodeLabel.ifBlank { nextEpisode.name }
    val cd = stringResource(R.string.vlc_next_episode_cd, labelTarget)
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.45f)),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = PulseCyan.copy(alpha = 0.20f),
            contentColor = PulseCyan
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = cd }
    ) {
        Icon(
            imageVector = Icons.Default.SkipNext,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = PulseCyan
        )
        Spacer(modifier = Modifier.size(4.dp))
        Column(horizontalAlignment = Alignment.Start) {
            Text(
                text = stringResource(R.string.vlc_next_episode_short),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = TextPrimaryDark
                ),
                maxLines = 1,
                softWrap = false
            )
            if (nextEpisode.episodeLabel.isNotBlank()) {
                Text(
                    text = nextEpisode.episodeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        color = PulseCyan
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun rememberVinylRotationState(shouldSpin: Boolean): State<Float> {
    if (!shouldSpin) {
        return remember { mutableFloatStateOf(0f) }
    }
    val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
    return infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "vinyl_angle"
    )
}

@Composable
private fun VlcQuickActionChip(
    icon: ImageVector,
    label: String,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        shape = RoundedCornerShape(10.dp),
        colors = if (highlighted) {
            ButtonDefaults.filledTonalButtonColors(
                containerColor = PulseAmber.copy(alpha = 0.22f),
                contentColor = PulseAmber
            )
        } else {
            ButtonDefaults.filledTonalButtonColors()
        },
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = iconTint
        )
        Spacer(modifier = Modifier.size(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}
