package satti.ibraheem.ui.components.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.OsType
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
fun ConnectionStatusCard(
    state: LazyAssUiState,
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
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.horizontalGradient(
                listOf(
                    PulseBorder,
                    PulseBorder.copy(alpha = 0.5f)
                )
            )
        )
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
                                    satti.ibraheem.viewmodel.OverallConnectionStatus.ONLINE -> PulseEmerald.copy(
                                        alpha = 0.15f
                                    )

                                    satti.ibraheem.viewmodel.OverallConnectionStatus.PARTIAL -> PulseAmber.copy(
                                        alpha = 0.15f
                                    )

                                    satti.ibraheem.viewmodel.OverallConnectionStatus.OFFLINE -> PulseRose.copy(
                                        alpha = 0.15f
                                    )

                                    satti.ibraheem.viewmodel.OverallConnectionStatus.SIMULATED -> PulseCyan.copy(
                                        alpha = 0.15f
                                    )
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = when (state.overallStatus) {
                                satti.ibraheem.viewmodel.OverallConnectionStatus.ONLINE -> PulseEmerald
                                satti.ibraheem.viewmodel.OverallConnectionStatus.PARTIAL -> PulseAmber
                                satti.ibraheem.viewmodel.OverallConnectionStatus.OFFLINE -> PulseRose
                                satti.ibraheem.viewmodel.OverallConnectionStatus.SIMULATED -> PulseCyan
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
                    satti.ibraheem.viewmodel.OverallConnectionStatus.SIMULATED -> Pair(
                        PulseCyan,
                        "Simulator (8ms)"
                    )

                    satti.ibraheem.viewmodel.OverallConnectionStatus.ONLINE -> Pair(
                        PulseEmerald,
                        "Connected (${state.primaryLatencyMs ?: 8}ms)"
                    )

                    satti.ibraheem.viewmodel.OverallConnectionStatus.PARTIAL -> Pair(
                        PulseAmber,
                        "Partial (${state.primaryLatencyMs ?: 0}ms)"
                    )

                    satti.ibraheem.viewmodel.OverallConnectionStatus.OFFLINE -> Pair(
                        PulseRose,
                        "Offline"
                    )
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

                // Security HTTPS / E2EE / Auth / Open LAN Badge
                if (profile?.useHttps == true) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseCyan.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = PulseCyan,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                "HTTPS",
                                color = PulseCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                } else if (profile?.isE2eeEnabled == true && profile.encryptionKey.isNotBlank()) {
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
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = PulseEmerald,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                "E2EE",
                                color = PulseEmerald,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                } else if (profile?.authToken?.isNotBlank() == true) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseCyan.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "AUTH",
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseEmerald.copy(alpha = 0.12f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "OPEN LAN",
                            color = PulseEmerald,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // OS Badge
                if (profile != null) {
                    val (osBg, osBorder, osText) = when (profile.osType) {
                        OsType.WINDOWS -> Triple(
                            PulseCyan.copy(alpha = 0.15f),
                            PulseCyan.copy(alpha = 0.4f),
                            PulseCyan
                        )

                        OsType.LINUX -> Triple(
                            PulseAmber.copy(alpha = 0.15f),
                            PulseAmber.copy(alpha = 0.4f),
                            Color(0xFFFDE68A)
                        )

                        OsType.MACOS -> Triple(
                            Color(0xFFA855F7).copy(alpha = 0.18f),
                            Color(0xFFA855F7).copy(alpha = 0.45f),
                            Color(0xFFD8B4FE)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(osBg)
                            .border(1.dp, osBorder, RoundedCornerShape(20.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = when (profile.osType) {
                                OsType.WINDOWS -> "WINDOWS"
                                OsType.LINUX -> "LINUX"
                                OsType.MACOS -> "MACOS"
                            },
                            color = osText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Connection Mode Mismatch Warning Banner
            if (state.modeMismatchWarning != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = PulseRose.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, PulseRose.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mode_mismatch_warning_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Mode Mismatch Warning",
                                tint = PulseRose,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "CONNECTION MODE MISMATCH",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    color = PulseRose,
                                    letterSpacing = 0.8.sp
                                )
                            )
                        }
                        Text(
                            text = state.modeMismatchWarning,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextPrimaryDark,
                                lineHeight = 17.sp
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            FilledTonalButton(
                                onClick = onChangeTarget,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = PulseRose.copy(alpha = 0.25f),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("fix_mode_mismatch_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Edit PC Profile",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wake_on_lan_button")
                ) {
                    Icon(
                        Icons.Default.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Wake PC via Wake-on-LAN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ShutdownTimerBanner(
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
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.horizontalGradient(listOf(PulseRose, PulseAmber)))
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
                Icon(
                    Icons.Default.Cancel,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Cancel", fontSize = 12.sp)
            }
        }
    }
}

