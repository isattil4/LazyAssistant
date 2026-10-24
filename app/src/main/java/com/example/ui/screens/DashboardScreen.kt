package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.PlaybackState
import com.example.model.PowerAction
import com.example.ui.components.PowerConfirmationDialog
import com.example.ui.components.SeekJumpIcon
import com.example.ui.theme.PulseAmber
import com.example.ui.theme.PulseBorder
import com.example.ui.theme.PulseCardBg
import com.example.ui.theme.PulseCardBgElevated
import com.example.ui.theme.PulseCyan
import com.example.ui.theme.PulseEmerald
import com.example.ui.theme.PulseRose
import com.example.ui.theme.TextMutedDark
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.viewmodel.DeskPulseUiState

@Composable
fun DashboardScreen(
    state: DeskPulseUiState,
    onExecutePowerAction: (PowerAction, Int) -> Unit,
    onCancelShutdown: () -> Unit,
    onSetVolume: (Int) -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    onStepBrightness: (Int) -> Unit,
    onVlcTogglePlayPause: () -> Unit,
    onVlcStop: () -> Unit,
    onVlcNext: () -> Unit,
    onVlcPrevious: () -> Unit,
    onVlcSeekDelta: (Int) -> Unit,
    onSendWakeOnLan: () -> Unit,
    onRefreshConnection: () -> Unit,
    onOpenConnectionDetails: () -> Unit,
    onNavigateToVlc: () -> Unit,
    onNavigateToProfiles: () -> Unit
) {
    var pendingPowerAction by remember { mutableStateOf<PowerAction?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Connection Header & Status Card
        item {
            ConnectionStatusCard(
                state = state,
                onRefresh = onRefreshConnection,
                onWakeOnLan = onSendWakeOnLan,
                onChangeTarget = onNavigateToProfiles,
                onOpenDetails = onOpenConnectionDetails
            )
        }

        // 2. Active Scheduled Shutdown Banner
        if (state.scheduledShutdownSecondsRemaining != null) {
            item {
                ShutdownTimerBanner(
                    secondsRemaining = state.scheduledShutdownSecondsRemaining,
                    onCancel = onCancelShutdown
                )
            }
        }

        // 3. Remote Power Management Section
        item {
            SectionHeader(
                title = "POWER CONTROL",
                subtitle = "Remote shutdown, hibernate, and session management"
            )
            Spacer(modifier = Modifier.height(10.dp))
            PowerControlGrid(
                onActionSelected = { action ->
                    if (action.confirmationRequired) {
                        pendingPowerAction = action
                    } else {
                        onExecutePowerAction(action, 0)
                    }
                }
            )
        }

        // 4. System Volume Control Section
        item {
            SectionHeader(
                title = "SYSTEM VOLUME",
                subtitle = "Master audio output and mute controls"
            )
            Spacer(modifier = Modifier.height(10.dp))
            SystemVolumeCard(
                volume = state.systemAudio.volume,
                isMuted = state.systemAudio.isMuted,
                onVolumeChange = onSetVolume,
                onStepVolume = onStepVolume,
                onToggleMute = onToggleMute
            )
        }

        // 5. Display Brightness Control Section
        item {
            SectionHeader(
                title = "DISPLAY BRIGHTNESS",
                subtitle = "Monitor backlight and illumination controls"
            )
            Spacer(modifier = Modifier.height(10.dp))
            DisplayBrightnessCard(
                brightness = state.displayBrightness,
                onBrightnessChange = onSetBrightness,
                onStepBrightness = onStepBrightness
            )
        }

        // 6. VLC Media Player Quick Remote Section
        item {
            SectionHeader(
                title = "VLC MEDIA PLAYER",
                subtitle = "Control movies and audio tracks playing on VLC"
            )
            Spacer(modifier = Modifier.height(10.dp))
            VlcQuickPlayerCard(
                state = state,
                onTogglePlayPause = onVlcTogglePlayPause,
                onStop = onVlcStop,
                onNext = onVlcNext,
                onPrevious = onVlcPrevious,
                onSeekDelta = onVlcSeekDelta,
                onOpenFullVlc = onNavigateToVlc
            )
        }
    }

    // Confirmation Modal for Shutdown / Hibernate / Sleep / Restart
    pendingPowerAction?.let { action ->
        PowerConfirmationDialog(
            action = action,
            pcName = state.selectedProfile?.name ?: "Target PC",
            onConfirm = { delayMinutes ->
                onExecutePowerAction(action, delayMinutes)
                pendingPowerAction = null
            },
            onDismiss = { pendingPowerAction = null }
        )
    }
}

@Composable
private fun ConnectionStatusCard(
    state: DeskPulseUiState,
    onRefresh: () -> Unit,
    onWakeOnLan: () -> Unit,
    onChangeTarget: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val profile = state.selectedProfile

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenDetails)
            .testTag("connection_status_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder.copy(alpha = 0.5f))))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when (state.overallStatus) {
                                    com.example.viewmodel.OverallConnectionStatus.ONLINE -> PulseEmerald.copy(alpha = 0.15f)
                                    com.example.viewmodel.OverallConnectionStatus.PARTIAL -> PulseAmber.copy(alpha = 0.15f)
                                    com.example.viewmodel.OverallConnectionStatus.OFFLINE -> PulseRose.copy(alpha = 0.15f)
                                    com.example.viewmodel.OverallConnectionStatus.SIMULATED -> PulseCyan.copy(alpha = 0.15f)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = when (state.overallStatus) {
                                com.example.viewmodel.OverallConnectionStatus.ONLINE -> PulseEmerald
                                com.example.viewmodel.OverallConnectionStatus.PARTIAL -> PulseAmber
                                com.example.viewmodel.OverallConnectionStatus.OFFLINE -> PulseRose
                                com.example.viewmodel.OverallConnectionStatus.SIMULATED -> PulseCyan
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = profile?.name ?: "No Target Selected",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = if (profile != null) "${profile.host} : ${profile.agentPort} • Tap for details" else "Tap to add PC",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isCheckingConnection,
                    modifier = Modifier.testTag("refresh_connection_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh connection status",
                        tint = if (state.isCheckingConnection) PulseCyan.copy(alpha = 0.5f) else PulseCyan
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Badges row (horizontal scrollable to avoid crushing)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Overall Status Pill
                val (statusColor, statusText) = when (state.overallStatus) {
                    com.example.viewmodel.OverallConnectionStatus.SIMULATED -> Pair(PulseCyan, "Simulator (8ms)")
                    com.example.viewmodel.OverallConnectionStatus.ONLINE -> Pair(PulseEmerald, "Connected (${state.primaryLatencyMs ?: 8}ms)")
                    com.example.viewmodel.OverallConnectionStatus.PARTIAL -> Pair(PulseAmber, "Partial (${state.primaryLatencyMs ?: 0}ms)")
                    com.example.viewmodel.OverallConnectionStatus.OFFLINE -> Pair(PulseRose, "Offline")
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(statusColor.copy(alpha = 0.18f))
                        .border(1.dp, statusColor.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = statusColor,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Companion Pill
                val companionOnline = state.isCompanionOnline || state.isSimulatedMode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(PulseCardBgElevated)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (companionOnline) PulseEmerald else PulseRose)
                        )
                        Text(
                            text = "PC Agent",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (companionOnline) TextPrimaryDark else TextMutedDark,
                                fontSize = 10.sp
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // VLC Pill
                val vlcOnline = state.isVlcOnline || state.isSimulatedMode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(PulseCardBgElevated)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (vlcOnline) PulseAmber else PulseRose)
                        )
                        Text(
                            text = "VLC",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (vlcOnline) TextPrimaryDark else TextMutedDark,
                                fontSize = 10.sp
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Security E2EE / Auth / Open LAN Badge
                if (profile?.isE2eeEnabled == true && profile.encryptionKey.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseEmerald.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = PulseEmerald, modifier = Modifier.size(10.dp))
                            Text("E2EE", color = PulseEmerald, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1, softWrap = false)
                        }
                    }
                } else if (profile?.authToken?.isNotBlank() == true) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseCyan.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text("AUTH", color = PulseCyan, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1, softWrap = false)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseEmerald.copy(alpha = 0.12f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text("OPEN LAN", color = PulseEmerald, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1, softWrap = false)
                    }
                }
            }

            // Wake-on-LAN quick action banner if target PC is offline and WOL is enabled for this profile
            if (!state.isCompanionOnline && !state.isSimulatedMode && profile?.isWolEnabled == true) {
                Spacer(modifier = Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = onWakeOnLan,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseEmerald.copy(alpha = 0.2f),
                        contentColor = PulseEmerald
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth().testTag("wake_on_lan_button")
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Wake PC via Wake-on-LAN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ShutdownTimerBanner(
    secondsRemaining: Int,
    onCancel: () -> Unit
) {
    val mins = secondsRemaining / 60
    val secs = secondsRemaining % 60
    val formattedTime = String.format("%02d:%02d", mins, secs)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shutdown_timer_banner"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseRose.copy(alpha = 0.15f)),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseRose, PulseAmber)))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(PulseRose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "Shutdown Scheduled",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = PulseRose
                        )
                    )
                    Text(
                        text = "Shutting down in $formattedTime",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimaryDark
                        )
                    )
                }
            }

            Button(
                onClick = onCancel,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCardBgElevated,
                    contentColor = TextPrimaryDark
                ),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("cancel_shutdown_button")
            ) {
                Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Cancel", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PowerControlGrid(
    onActionSelected: (PowerAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Big primary actions: Shutdown & Hibernate
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PowerActionButton(
                title = "Shutdown",
                subtitle = "Turn off PC safely",
                icon = Icons.Default.PowerSettingsNew,
                accentColor = PulseRose,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_shutdown_button"),
                onClick = { onActionSelected(PowerAction.SHUTDOWN) }
            )

            PowerActionButton(
                title = "Hibernate",
                subtitle = "Save session to disk",
                icon = Icons.Default.Bedtime,
                accentColor = PulseAmber,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_hibernate_button"),
                onClick = { onActionSelected(PowerAction.HIBERNATE) }
            )
        }

        // Secondary actions: Sleep, Restart, Lock
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactPowerButton(
                title = "Sleep",
                icon = Icons.Default.NightlightRound,
                accentColor = Color(0xFF818CF8),
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_sleep_button"),
                onClick = { onActionSelected(PowerAction.SLEEP) }
            )

            CompactPowerButton(
                title = "Restart",
                icon = Icons.Default.RestartAlt,
                accentColor = PulseCyan,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_restart_button"),
                onClick = { onActionSelected(PowerAction.RESTART) }
            )

            CompactPowerButton(
                title = "Lock PC",
                icon = Icons.Default.Lock,
                accentColor = Color(0xFF94A3B8),
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_lock_button"),
                onClick = { onActionSelected(PowerAction.LOCK) }
            )
        }
    }
}

@Composable
private fun PowerActionButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.5f), PulseBorder)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactPowerButton(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SystemVolumeCard(
    volume: Int,
    isMuted: Boolean,
    onVolumeChange: (Int) -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("system_volume_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Volume Header Row with Readout and Mute
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isMuted) PulseRose.copy(alpha = 0.2f) else PulseCyan.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                isMuted -> Icons.Default.VolumeOff
                                volume == 0 -> Icons.Default.VolumeMute
                                volume < 40 -> Icons.Default.VolumeDown
                                else -> Icons.Default.VolumeUp
                            },
                            contentDescription = "System Volume Icon",
                            tint = if (isMuted) PulseRose else PulseCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = if (isMuted) "MUTED" else "$volume%",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isMuted) PulseRose else TextPrimaryDark
                            )
                        )
                        Text(
                            text = "PC Master Volume",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                // Mute toggle button
                FilledTonalButton(
                    onClick = onToggleMute,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isMuted) PulseRose else PulseCardBgElevated,
                        contentColor = if (isMuted) Color.White else TextPrimaryDark
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("mute_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isMuted) "Unmute" else "Mute",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Volume Slider
            Slider(
                value = if (isMuted) 0f else volume.toFloat(),
                onValueChange = { onVolumeChange(it.toInt()) },
                valueRange = 0f..100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("system_volume_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = PulseCyan,
                    activeTrackColor = PulseCyan,
                    inactiveTrackColor = PulseCardBgElevated
                )
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Steppers & Presets Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Stepper -5%
                VolumeStepChip(label = "-10%", onClick = { onStepVolume(-10) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "-5%", onClick = { onStepVolume(-5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+5%", onClick = { onStepVolume(5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+10%", onClick = { onStepVolume(10) }, modifier = Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Preset percentages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0 to "0%", 25 to "25%", 50 to "50%", 75 to "75%", 100 to "100%").forEach { (targetVol, label) ->
                    val isSelected = !isMuted && volume == targetVol
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .clickable { onVolumeChange(targetVol) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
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

@Composable
private fun VolumeStepChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(PulseCardBgElevated)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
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

@Composable
private fun DisplayBrightnessCard(
    brightness: Int,
    onBrightnessChange: (Int) -> Unit,
    onStepBrightness: (Int) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("display_brightness_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row with glowing Amber Sun Icon, Title, and Value readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(PulseAmber.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                brightness < 30 -> Icons.Default.BrightnessLow
                                brightness < 70 -> Icons.Default.BrightnessMedium
                                else -> Icons.Default.BrightnessHigh
                            },
                            contentDescription = "Display Brightness Icon",
                            tint = PulseAmber,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "$brightness%",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = PulseAmber
                            )
                        )
                        Text(
                            text = "Monitor Brightness",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                // Quick Mode Dim / Max Toggle Button
                FilledTonalButton(
                    onClick = {
                        val next = if (brightness > 50) 25 else 100
                        onBrightnessChange(next)
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseCardBgElevated,
                        contentColor = PulseAmber
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("brightness_quick_toggle_button")
                ) {
                    Icon(
                        imageVector = if (brightness > 50) Icons.Default.BrightnessLow else Icons.Default.BrightnessHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (brightness > 50) "Dim (25%)" else "Max (100%)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Brightness Slider with sun endpoint icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.BrightnessLow,
                    contentDescription = "Min Brightness",
                    tint = TextMutedDark,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Slider(
                    value = brightness.toFloat(),
                    onValueChange = { onBrightnessChange(it.toInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("brightness_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = PulseAmber,
                        activeTrackColor = PulseAmber,
                        inactiveTrackColor = PulseCardBgElevated
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.BrightnessHigh,
                    contentDescription = "Max Brightness",
                    tint = PulseAmber,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Steppers Row (-10%, -5%, +5%, +10%)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VolumeStepChip(label = "-10%", onClick = { onStepBrightness(-10) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "-5%", onClick = { onStepBrightness(-5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+5%", onClick = { onStepBrightness(5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+10%", onClick = { onStepBrightness(10) }, modifier = Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Preset percentages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to "Off",
                    25 to "25%",
                    50 to "50%",
                    75 to "75%",
                    100 to "100%"
                ).forEach { (targetVal, label) ->
                    val isSelected = brightness == targetVal
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .clickable { onBrightnessChange(targetVal) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isSelected) PulseAmber else TextMutedDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VlcQuickPlayerCard(
    state: DeskPulseUiState,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekDelta: (Int) -> Unit,
    onOpenFullVlc: () -> Unit
) {
    val vlc = state.vlcStatus
    val isPlaying = vlc.state == PlaybackState.PLAYING

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vlc_quick_player_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseAmber.copy(alpha = 0.4f), PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Track header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Animated spinning disk or orange VLC cone indicator
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(PulseAmber, Color(0xFFD97706), PulseCardBgElevated))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = vlc.title.ifBlank { "No media playing" },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (vlc.artist.isNotBlank()) vlc.artist else if (vlc.album.isNotBlank()) vlc.album else "VLC Media Player",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onOpenFullVlc,
                    modifier = Modifier.testTag("open_full_vlc_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = "Open Full VLC Remote",
                        tint = PulseAmber
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Progress bar
            LinearProgressIndicator(
                progress = { vlc.positionPercent.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = PulseAmber,
                trackColor = PulseCardBgElevated
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${vlc.formattedTime} / ${vlc.formattedLength}",
                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                )
                Text(
                    text = if (vlc.volumePercent > 100) "VLC Vol: ${vlc.volumePercent}% (BOOST)" else "VLC Vol: ${vlc.volumePercent}%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (vlc.volumePercent > 100) PulseRose else PulseAmber,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Media control buttons row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Previous
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.testTag("vlc_previous_button")
                ) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous Track", tint = TextPrimaryDark)
                }

                // Jump -vlcSeekSeconds
                IconButton(
                    onClick = { onSeekDelta(-state.vlcSeekSeconds) },
                    modifier = Modifier.testTag("vlc_jump_back_button")
                ) {
                    SeekJumpIcon(
                        seconds = state.vlcSeekSeconds,
                        isForward = false,
                        tint = TextSecondaryDark,
                        size = 28.dp
                    )
                }

                // Play / Pause Main Button
                Button(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseAmber,
                        contentColor = Color.Black
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("vlc_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(30.dp)
                    )
                }

                // Jump +vlcSeekSeconds
                IconButton(
                    onClick = { onSeekDelta(state.vlcSeekSeconds) },
                    modifier = Modifier.testTag("vlc_jump_forward_button")
                ) {
                    SeekJumpIcon(
                        seconds = state.vlcSeekSeconds,
                        isForward = true,
                        tint = TextSecondaryDark,
                        size = 28.dp
                    )
                }

                // Next
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.testTag("vlc_next_button")
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next Track", tint = TextPrimaryDark)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(
                color = PulseCyan,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp
            )
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
        )
    }
}
