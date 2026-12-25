package satti.ibraheem.ui.screens.vlc

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseSurfaceHighlight
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.ui.theme.withMonoNumerals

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
    playlistCount: Int = 0,
    onOpenTracks: () -> Unit,
    onOpenPlaylist: () -> Unit,
    onOpenEndAction: () -> Unit,
    onOpenMediaBrowser: () -> Unit,
    onOpenTools: () -> Unit,
    showEndAction: Boolean = true
) {
    // Only tick frame animation while actively playing audio (zero frame overhead when paused/video)
    val shouldSpinVinyl = isPlaying && !isVideoMedia
    val vinylRotationState = rememberVinylRotationState(shouldSpin = shouldSpinVinyl)
    val accent by animateColorAsState(
        targetValue = if (isVideoMedia) PulseCyan else PulseAmber,
        animationSpec = tween(260),
        label = "vlc_accent_color"
    )

    val borderColor = PulseBorder
    val highlightColor = PulseSurfaceHighlight
    val cardBorderBrush = remember(isPlaying, accent, borderColor, highlightColor) {
        Brush.verticalGradient(
            listOf(
                if (isPlaying) accent.copy(alpha = 0.45f) else highlightColor,
                borderColor
            )
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vlc_track_info_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = cardBorderBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isCompactHeight) 16.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            VlcMediaTypePill(isVideoMedia = isVideoMedia, accent = accent)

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

                val haloColor by animateColorAsState(
                    targetValue = if (isPlaying) accent.copy(alpha = 0.22f) else Color.Transparent,
                    animationSpec = tween(220),
                    label = "vlc_artwork_halo"
                )
                val artBorderColor by animateColorAsState(
                    targetValue = if (isPlaying) accent else PulseBorder,
                    animationSpec = tween(220),
                    label = "vlc_artwork_border"
                )
                val haloShape = if (isVideoMedia && validArtwork != null) {
                    RoundedCornerShape(20.dp)
                } else {
                    CircleShape
                }
                Box(
                    modifier = Modifier
                        .size(artworkSize + 8.dp)
                        .clip(haloShape)
                        .background(haloColor)
                        .padding(4.dp)
                        .clip(artworkShape)
                        .background(PulseCardBgElevated)
                        .border(
                            2.dp,
                            artBorderColor,
                            artworkShape
                        )
                        .graphicsLayer {
                            rotationZ = if (shouldSpinVinyl) vinylRotationState.value else 0f
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val artworkKey = remember(validArtwork, vlc.title, isVideoMedia, isPlaying) {
                        ArtworkTransitionKey(
                            hasArtwork = validArtwork != null,
                            artworkRef = validArtwork,
                            trackKey = if (validArtwork != null) vlc.title else "",
                            isVideoMedia = isVideoMedia,
                            isPlayingPlaceholder = validArtwork == null && isPlaying
                        )
                    }
                    AnimatedContent(
                        targetState = artworkKey,
                        transitionSpec = {
                            (fadeIn(tween(240)) + scaleIn(
                                initialScale = 0.94f,
                                animationSpec = tween(240)
                            )) togetherWith fadeOut(tween(180))
                        },
                        contentAlignment = Alignment.Center,
                        label = "vlc_artwork_transition"
                    ) { target ->
                        if (target.artworkRef != null) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = target.artworkRef,
                                    contentDescription = stringResource(R.string.vlc_artwork_cd, mediaTitleForCd),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("vlc_artwork_image")
                                )
                                if (!target.isVideoMedia) {
                                    // Subtle vinyl spindle ring over album cover
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(PulseCardBg.copy(alpha = 0.85f))
                                            .border(1.5.dp, accent, CircleShape)
                                    )
                                }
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
                                        target.isVideoMedia -> Icons.Default.Movie
                                        target.isPlayingPlaceholder -> Icons.Default.GraphicEq
                                        else -> Icons.Default.MusicNote
                                    },
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(if (isCompactHeight) 22.dp else 26.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (isCompactHeight) 12.dp else 16.dp))

                val titleText = vlc.title.ifBlank { stringResource(R.string.vlc_no_media_loaded) }
                val subtitleText = when {
                    vlc.artist.isNotBlank() -> vlc.artist
                    vlc.album.isNotBlank() -> vlc.album
                    else -> stringResource(R.string.vlc_player_name)
                }
                AnimatedContent(
                    targetState = titleText to subtitleText,
                    transitionSpec = {
                        fadeIn(tween(220)) togetherWith fadeOut(tween(150))
                    },
                    label = "vlc_track_text_transition"
                ) { (displayTitle, displaySubtitle) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = displayTitle,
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
                            text = displaySubtitle,
                            style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondaryDark),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                val hasActiveSub = vlc.hasActiveMedia && vlc.currentSubtitleTrackId != -1
                val hasCustomTools = vlc.aspectRatio != "default" ||
                    !vlc.cropRatio.equals("Default", ignoreCase = true)

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VlcQuickActionChip(
                        icon = Icons.Default.Subtitles,
                        label = stringResource(R.string.vlc_chip_subtitles),
                        iconTint = PulseCyan,
                        hasActiveDot = hasActiveSub,
                        onClick = onOpenTracks,
                        modifier = Modifier.testTag("vlc_subtitles_button")
                    )

                    VlcQuickActionChip(
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        label = stringResource(R.string.vlc_chip_playlist),
                        iconTint = PulseAmber,
                        badgeCount = playlistCount,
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
                        hasActiveDot = hasCustomTools,
                        onClick = onOpenTools,
                        modifier = Modifier.testTag("vlc_tools_button")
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
    highlighted: Boolean = false,
    hasActiveDot: Boolean = false,
    badgeCount: Int = 0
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
        if (badgeCount > 0) {
            Spacer(modifier = Modifier.size(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(iconTint.copy(alpha = 0.2f))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    text = badgeCount.toString(),
                    style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(
                        color = iconTint,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                )
            }
        } else if (hasActiveDot) {
            Spacer(modifier = Modifier.size(6.dp))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(iconTint)
            )
        }
    }
}

private data class ArtworkTransitionKey(
    val hasArtwork: Boolean,
    val artworkRef: ImageBitmap?,
    val trackKey: String,
    val isVideoMedia: Boolean,
    val isPlayingPlaceholder: Boolean
)

