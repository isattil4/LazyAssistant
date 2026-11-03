package satti.ibraheem.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcPlaylistSheet
import satti.ibraheem.ui.screens.vlc.VlcTimelineScrubber
import satti.ibraheem.ui.screens.vlc.VlcTrackSelectorSheet
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.DeskPulseUiState

@Composable
fun VlcScreen(
    state: DeskPulseUiState,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekDelta: (Int) -> Unit,
    onSeekPosition: (Float) -> Unit,
    onSetVlcVolume: (Int) -> Unit,
    onToggleFullscreen: () -> Unit,
    onSetPlaybackRate: (Float) -> Unit = {},
    onOpenConnectionDetails: () -> Unit = {},
    onFetchPlaylist: () -> Unit,
    onPlayPlaylistItem: (String) -> Unit,
    onSetAudioTrack: (Int) -> Unit,
    onSetSubtitleTrack: (Int) -> Unit,
    onRefreshConnection: () -> Unit,
    onVlcScreenActive: (Boolean) -> Unit = {},
    onSetSeekSeconds: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    DisposableEffect(Unit) {
        onVlcScreenActive(true)
        onDispose {
            onVlcScreenActive(false)
        }
    }

    val vlc = state.vlcStatus
    val isPlaying = vlc.state == PlaybackState.PLAYING

    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showTracksSheet by remember { mutableStateOf(false) }

    // Vinyl rotation animation for active playback
    val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "vinyl_angle"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Target Header Card
        item {
            VlcTargetHeader(
                state = state,
                onOpenDetails = onOpenConnectionDetails,
                onRefresh = onRefreshConnection
            )
        }

        // Controlled Exponential Backoff Reconnection Banner
        if (state.reconnectionState.isReconnecting || state.reconnectionState.hasExhaustedRetries) {
            item {
                VlcReconnectionBanner(
                    reconnectionState = state.reconnectionState,
                    onRefresh = onRefreshConnection
                )
            }
        }

        // Animated Media Artwork & Track Info Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vlc_track_info_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder()
                    .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Artwork / Vinyl Graphic
                    Box(
                        modifier = Modifier
                            .size(150.dp)
                            .clip(CircleShape)
                            .background(PulseCardBgElevated)
                            .border(2.dp, if (isPlaying) PulseAmber else PulseBorder, CircleShape)
                            .rotate(if (isPlaying) rotation else 0f),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(PulseAmber.copy(alpha = 0.2f))
                                .border(1.dp, PulseAmber, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = PulseAmber,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        text = if (vlc.title.isNotBlank()) vlc.title else "No media loaded",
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
                        text = if (vlc.artist.isNotBlank()) vlc.artist else if (vlc.album.isNotBlank()) vlc.album else "VLC Media Player",
                        style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondaryDark),
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Media Action Chips: Streams / Subtitles / Playlist
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        FilledTonalButton(
                            onClick = { showTracksSheet = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Subtitles,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = PulseCyan
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Tracks",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                onFetchPlaylist()
                                showPlaylistSheet = true
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = PulseAmber
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Playlist",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }

        // Timeline Scrubber Component
        item {
            VlcTimelineScrubber(
                vlc = vlc,
                onSeekPosition = onSeekPosition
            )
        }

        // Transport Controls, Volume, Speed, and Seek Steps
        item {
            VlcPlayerControls(
                vlc = vlc,
                vlcSeekSeconds = state.vlcSeekSeconds,
                onTogglePlayPause = onTogglePlayPause,
                onStop = onStop,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeekDelta = onSeekDelta,
                onSetVlcVolume = onSetVlcVolume,
                onToggleFullscreen = onToggleFullscreen,
                onSetPlaybackRate = onSetPlaybackRate,
                onSetSeekSeconds = onSetSeekSeconds
            )
        }
    }

    // Playlist Bottom Sheet
    VlcPlaylistSheet(
        show = showPlaylistSheet,
        playlist = state.vlcPlaylist,
        isLoading = state.isLoadingPlaylist,
        onDismiss = { showPlaylistSheet = false },
        onRefresh = onFetchPlaylist,
        onPlayItem = onPlayPlaylistItem
    )

    // Tracks & Subtitles Bottom Sheet
    VlcTrackSelectorSheet(
        show = showTracksSheet,
        vlc = vlc,
        onDismiss = { showTracksSheet = false },
        onSetAudioTrack = onSetAudioTrack,
        onSetSubtitleTrack = onSetSubtitleTrack
    )
}

@Composable
private fun VlcTargetHeader(
    state: DeskPulseUiState,
    onOpenDetails: () -> Unit,
    onRefresh: () -> Unit
) {
    val profile = state.selectedProfile
    val isOnline = state.isVlcOnline || state.isSimulatedMode

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PulseCardBgElevated)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenDetails)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isOnline) PulseAmber else PulseRose)
            )
            Text(
                text = "VLC HTTP @ ${profile?.host ?: "127.0.0.1"}:${profile?.vlcPort ?: 8080}",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondaryDark
                )
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isOnline && state.vlcLatencyMs != null) {
                Text(
                    text = "${state.vlcLatencyMs}ms",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseAmber,
                        fontWeight = FontWeight.SemiBold
                    ),
                    modifier = Modifier.clickable(onClick = onOpenDetails)
                )
            }
            Text(
                text = if (isOnline) "Ready" else "Offline",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = if (isOnline) PulseAmber else PulseRose
                ),
                modifier = Modifier.clickable(onClick = onOpenDetails)
            )

            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("vlc_refresh_button")
            ) {
                if (state.isCheckingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = PulseAmber,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh VLC Connection",
                        tint = PulseAmber,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun VlcReconnectionBanner(
    reconnectionState: satti.ibraheem.model.ReconnectionState,
    onRefresh: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (reconnectionState.isReconnecting) PulseAmber.copy(alpha = 0.15f)
                else PulseRose.copy(alpha = 0.15f)
            )
            .border(
                1.dp,
                if (reconnectionState.isReconnecting) PulseAmber.copy(alpha = 0.4f)
                else PulseRose.copy(alpha = 0.4f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (reconnectionState.isReconnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = PulseAmber,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = PulseRose,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column {
                    Text(
                        text = if (reconnectionState.isReconnecting) {
                            "Reconnecting in ${reconnectionState.nextRetrySeconds}s..."
                        } else {
                            "Auto-reconnect exhausted (${reconnectionState.maxAttempts} attempts)"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (reconnectionState.isReconnecting) PulseAmber else PulseRose
                        )
                    )
                    Text(
                        text = if (reconnectionState.isReconnecting) {
                            "Attempt ${reconnectionState.attempt} of ${reconnectionState.maxAttempts} with exponential backoff"
                        } else {
                            "Connection lost after ${reconnectionState.maxAttempts} attempts. Tap Refresh."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                    )
                }
            }

            TextButton(
                onClick = onRefresh,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (reconnectionState.isReconnecting) PulseAmber else PulseRose
                )
            ) {
                Text("Refresh", fontWeight = FontWeight.Bold)
            }
        }
    }
}
