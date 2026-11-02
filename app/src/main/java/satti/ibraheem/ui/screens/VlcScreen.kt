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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.ui.components.SeekJumpIcon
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

@OptIn(ExperimentalMaterial3Api::class)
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
    onSetPlaybackRate: (Float) -> Unit,
    onOpenConnectionDetails: () -> Unit,
    onSetSeekSeconds: ((Int) -> Unit)? = null,
    onFetchPlaylist: () -> Unit = {},
    onPlayPlaylistItem: (String) -> Unit = {},
    onSetAudioTrack: (Int) -> Unit = {},
    onSetSubtitleTrack: (Int) -> Unit = {},
    onVlcScreenActive: (Boolean) -> Unit = {},
    onRefreshConnection: () -> Unit = {}
) {
    val vlc = state.vlcStatus
    val isPlaying = vlc.state == PlaybackState.PLAYING

    // Signal active screen viewing for adaptive polling
    DisposableEffect(Unit) {
        onVlcScreenActive(true)
        onDispose {
            onVlcScreenActive(false)
        }
    }

    // Infinite rotation for vinyl disc when playing
    val infiniteTransition = rememberInfiniteTransition(label = "disc_spin")
    val discRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )

    // Scrubber local state
    var isUserScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }

    // Volume slider debouncing/throttling state
    var isUserDraggingVolume by remember { mutableStateOf(false) }
    var localVolume by remember { mutableFloatStateOf(vlc.volumePercent.toFloat()) }
    LaunchedEffect(vlc.volumePercent) {
        if (!isUserDraggingVolume) {
            localVolume = vlc.volumePercent.toFloat()
        }
    }

    // Sheets
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showTracksSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Status & Target PC banner
        item {
            VlcTargetHeader(
                state = state,
                onOpenDetails = onOpenConnectionDetails,
                onRefresh = onRefreshConnection
            )
        }

        // Quick Navigation Buttons: Playlist & Tracks / Subtitles
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        onFetchPlaylist()
                        showPlaylistSheet = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vlc_open_playlist_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseCardBgElevated,
                        contentColor = TextPrimaryDark
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = null,
                        tint = PulseAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.vlcPlaylist.isNotEmpty()) "Playlist (${state.vlcPlaylist.size})" else "Playlist",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }

                FilledTonalButton(
                    onClick = { showTracksSheet = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vlc_open_tracks_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseCardBgElevated,
                        contentColor = TextPrimaryDark
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Subtitles,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Tracks & Subs",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }

        // Media Vinyl Art / Disc Visualization
        item {
            Box(
                modifier = Modifier
                    .size(200.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                Color(0xFF1E293B),
                                Color(0xFF0F172A),
                                Color(0xFF020617)
                            )
                        )
                    )
                    .border(3.dp, if (isPlaying) PulseAmber else PulseBorder, CircleShape)
                    .rotate(if (isPlaying) discRotation else 0f),
                contentAlignment = Alignment.Center
            ) {
                // Vinyl grooves
                Box(
                    modifier = Modifier
                        .size(150.dp)
                        .border(1.dp, Color(0xFF334155), CircleShape)
                )
                Box(
                    modifier = Modifier
                        .size(100.dp)
                        .border(1.dp, Color(0xFF334155), CircleShape)
                )

                // Center label
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(PulseAmber, Color(0xFFD97706))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        // Track Info
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = vlc.title.ifBlank { "No media playing" },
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
            }
        }

        // Interactive Scrubber
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                val currentFraction =
                    if (isUserScrubbing) scrubPosition else vlc.positionPercent.coerceIn(0f, 1f)

                Slider(
                    value = currentFraction,
                    onValueChange = {
                        isUserScrubbing = true
                        scrubPosition = it
                    },
                    onValueChangeFinished = {
                        isUserScrubbing = false
                        onSeekPosition(scrubPosition)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vlc_timeline_scrubber"),
                    colors = SliderDefaults.colors(
                        thumbColor = PulseAmber,
                        activeTrackColor = PulseAmber,
                        inactiveTrackColor = PulseCardBgElevated
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = vlc.formattedTime,
                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                    )
                    Text(
                        text = vlc.formattedLength,
                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                    )
                }
            }
        }

        // Main Transport Controls
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Stop
                IconButton(
                    onClick = onStop,
                    modifier = Modifier.testTag("vlc_full_stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = "Stop",
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Previous
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.testTag("vlc_full_previous_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Previous Track",
                        tint = TextPrimaryDark,
                        modifier = Modifier.size(32.dp)
                    )
                }

                // Jump -vlcSeekSeconds
                IconButton(
                    onClick = { onSeekDelta(-state.vlcSeekSeconds) },
                    modifier = Modifier.testTag("vlc_full_rewind_10_button")
                ) {
                    SeekJumpIcon(
                        seconds = state.vlcSeekSeconds,
                        isForward = false,
                        tint = PulseCyan,
                        size = 30.dp
                    )
                }

                // Play / Pause (Hero Button)
                Button(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseAmber,
                        contentColor = Color.Black
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(68.dp)
                        .testTag("vlc_full_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(38.dp)
                    )
                }

                // Jump +vlcSeekSeconds
                IconButton(
                    onClick = { onSeekDelta(state.vlcSeekSeconds) },
                    modifier = Modifier.testTag("vlc_full_forward_10_button")
                ) {
                    SeekJumpIcon(
                        seconds = state.vlcSeekSeconds,
                        isForward = true,
                        tint = PulseCyan,
                        size = 30.dp
                    )
                }

                // Next
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.testTag("vlc_full_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next Track",
                        tint = TextPrimaryDark,
                        modifier = Modifier.size(32.dp)
                    )
                }

                // Fullscreen
                IconButton(
                    onClick = onToggleFullscreen,
                    modifier = Modifier.testTag("vlc_fullscreen_button")
                ) {
                    Icon(
                        imageVector = if (vlc.isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = "Toggle Fullscreen",
                        tint = if (vlc.isFullscreen) PulseAmber else TextSecondaryDark,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        // Quick Seek Step Selector Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Seek Interval",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextMutedDark,
                        fontWeight = FontWeight.SemiBold
                    )
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 30, 60).forEach { sec ->
                        val isSelected = state.vlcSeekSeconds == sec
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBgElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) PulseAmber else Color.Transparent,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { onSetSeekSeconds?.invoke(sec) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${sec}s",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isSelected) PulseAmber else TextSecondaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 11.sp
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // VLC Dedicated Volume Card (Throttled & Debounced)
        item {
            val displayVolume = if (isUserDraggingVolume) localVolume.toInt() else vlc.volumePercent

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vlc_volume_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder()
                    .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (displayVolume == 0) Icons.AutoMirrored.Filled.VolumeMute else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                tint = if (displayVolume > 100) PulseRose else PulseAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "VLC Player Volume",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = if (displayVolume > 100) "Audio Boost Active (up to 200%)" else "Standard Volume (0-100%)",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (displayVolume > 100) PulseRose else TextMutedDark,
                                        fontSize = 10.sp
                                    )
                                )
                            }
                        }

                        Text(
                            text = if (displayVolume > 100) "$displayVolume% BOOST" else "$displayVolume%",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (displayVolume > 100) PulseRose else PulseAmber
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Slider(
                        value = localVolume,
                        onValueChange = {
                            isUserDraggingVolume = true
                            localVolume = it
                        },
                        onValueChangeFinished = {
                            isUserDraggingVolume = false
                            onSetVlcVolume(localVolume.toInt())
                        },
                        valueRange = 0f..200f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vlc_volume_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = if (displayVolume > 100) PulseRose else PulseAmber,
                            activeTrackColor = if (displayVolume > 100) PulseRose else PulseAmber,
                            inactiveTrackColor = PulseCardBgElevated
                        )
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Quick steppers
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            -10 to "-10%",
                            -5 to "-5%",
                            5 to "+5%",
                            10 to "+10%"
                        ).forEach { (delta, label) ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(PulseCardBgElevated)
                                    .clickable {
                                        val newVol = (vlc.volumePercent + delta).coerceIn(0, 200)
                                        localVolume = newVol.toFloat()
                                        onSetVlcVolume(newVol)
                                    }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = TextSecondaryDark,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Preset chips including 150% and 200% Max Boost
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            0 to "Mute",
                            50 to "50%",
                            100 to "100%",
                            150 to "150%",
                            200 to "200% Max"
                        ).forEach { (vol, label) ->
                            val isSelected = displayVolume == vol
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isSelected) {
                                            if (vol > 100) PulseRose.copy(alpha = 0.25f) else PulseAmber.copy(
                                                alpha = 0.25f
                                            )
                                        } else PulseCardBgElevated
                                    )
                                    .clickable {
                                        localVolume = vol.toFloat()
                                        onSetVlcVolume(vol)
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (isSelected) {
                                            if (vol > 100) PulseRose else PulseAmber
                                        } else TextMutedDark,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.sp
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        // Playback Speed Selector
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder()
                    .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.Speed,
                            contentDescription = null,
                            tint = PulseCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Playback Speed",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { rate ->
                            val isSelected =
                                (vlc.playbackRate - rate).let { kotlin.math.abs(it) < 0.05f }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                                    .clickable { onSetPlaybackRate(rate) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${rate}x",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (isSelected) PulseCyan else TextMutedDark,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Playlist Bottom Sheet
    if (showPlaylistSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPlaylistSheet = false },
            containerColor = PulseCardBg,
            contentColor = TextPrimaryDark,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "VLC Playlist",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = "${state.vlcPlaylist.size} items queued",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                        )
                    }

                    IconButton(
                        onClick = onFetchPlaylist,
                        modifier = Modifier.testTag("vlc_refresh_playlist_button")
                    ) {
                        if (state.isLoadingPlaylist) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = PulseAmber,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh Playlist",
                                tint = PulseAmber
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (state.vlcPlaylist.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (state.isLoadingPlaylist) "Loading playlist..." else "No items found in VLC playlist",
                            style = MaterialTheme.typography.bodyMedium.copy(color = TextMutedDark)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.vlcPlaylist, key = { it.id }) { item ->
                            val isCurrent = item.isCurrent
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) PulseAmber.copy(alpha = 0.15f) else PulseCardBgElevated)
                                    .border(
                                        1.dp,
                                        if (isCurrent) PulseAmber else Color.Transparent,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        onPlayPlaylistItem(item.id)
                                        showPlaylistSheet = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isCurrent) Icons.Default.PlayArrow else Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = if (isCurrent) PulseAmber else TextMutedDark,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isCurrent) PulseAmber else TextPrimaryDark
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.formattedDuration.isNotBlank()) {
                                            Text(
                                                text = item.formattedDuration,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    color = TextMutedDark
                                                )
                                            )
                                        }
                                    }
                                }

                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(PulseAmber)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "PLAYING",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = Color.Black,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 9.sp
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Tracks & Subtitles Bottom Sheet
    if (showTracksSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTracksSheet = false },
            containerColor = PulseCardBg,
            contentColor = TextPrimaryDark,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = "Audio & Subtitle Streams",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = "Switch active audio stream or subtitle track in VLC",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Audio Tracks Section
                Text(
                    text = "AUDIO TRACKS",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = PulseAmber,
                        letterSpacing = 1.sp
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (vlc.audioTracks.isEmpty()) {
                    Text(
                        text = "No audio streams detected for current media",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        vlc.audioTracks.forEach { track ->
                            val isSelected = track.id == vlc.currentAudioTrackId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) PulseAmber.copy(alpha = 0.15f) else PulseCardBgElevated)
                                    .border(
                                        1.dp,
                                        if (isSelected) PulseAmber else Color.Transparent,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        onSetAudioTrack(track.id)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = track.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        color = if (isSelected) PulseAmber else TextPrimaryDark,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = PulseAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
                HorizontalDivider(color = PulseBorder)
                Spacer(modifier = Modifier.height(16.dp))

                // Subtitle Tracks Section
                Text(
                    text = "SUBTITLE TRACKS",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = PulseCyan,
                        letterSpacing = 1.sp
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (vlc.subtitleTracks.isEmpty()) {
                    Text(
                        text = "No subtitle streams detected (or disabled)",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val isNoneSelected = vlc.currentSubtitleTrackId == -1
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isNoneSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated)
                                .border(
                                    1.dp,
                                    if (isNoneSelected) PulseCyan else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onSetSubtitleTrack(-1)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Disable Subtitles",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = if (isNoneSelected) PulseCyan else TextSecondaryDark,
                                    fontWeight = if (isNoneSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                            if (isNoneSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = PulseCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        vlc.subtitleTracks.forEach { track ->
                            val isSelected = track.id == vlc.currentSubtitleTrackId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated)
                                    .border(
                                        1.dp,
                                        if (isSelected) PulseCyan else Color.Transparent,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        onSetSubtitleTrack(track.id)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = track.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        color = if (isSelected) PulseCyan else TextPrimaryDark,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = PulseCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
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
