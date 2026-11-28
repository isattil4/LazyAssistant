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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.RestartAlt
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.theme.LocalLazyAssColors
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
    val profile = state.effectiveProfile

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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = profile?.name ?: stringResource(R.string.dashboard_no_target),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (profile?.useHttps == true) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = stringResource(R.string.dashboard_tls_cd),
                                    tint = PulseCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        val metaSubtitle = if (profile != null) {
                            val osLabel = stringResource(
                                when (profile.osType) {
                                    OsType.WINDOWS -> R.string.conn_os_windows
                                    OsType.LINUX -> R.string.conn_os_linux
                                    OsType.MACOS -> R.string.conn_os_macos
                                }
                            )
                            val securityLabel = stringResource(
                                when {
                                    profile.useHttps -> R.string.conn_sec_https
                                    profile.authToken.isNotBlank() -> R.string.conn_sec_auth
                                    else -> R.string.conn_sec_open_lan
                                }
                            )
                            "${profile.host}:${profile.agentPort} · $osLabel · $securityLabel"
                        } else {
                            stringResource(R.string.dashboard_tap_add_pc)
                        }
                        Text(
                            text = metaSubtitle,
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                        contentDescription = stringResource(R.string.dashboard_refresh_cd),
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
                    satti.ibraheem.viewmodel.OverallConnectionStatus.SIMULATED -> if (state.isCompanionOnline) {
                        Pair(PulseCyan, stringResource(R.string.dashboard_sim_online))
                    } else {
                        Pair(PulseAmber, stringResource(R.string.dashboard_sim_standby))
                    }

                    satti.ibraheem.viewmodel.OverallConnectionStatus.ONLINE -> Pair(
                        PulseEmerald,
                        stringResource(R.string.dashboard_connected_ms, state.primaryLatencyMs ?: 8)
                    )

                    satti.ibraheem.viewmodel.OverallConnectionStatus.PARTIAL -> Pair(
                        PulseAmber,
                        stringResource(R.string.dashboard_partial_ms, state.primaryLatencyMs ?: 0)
                    )

                    satti.ibraheem.viewmodel.OverallConnectionStatus.OFFLINE -> Pair(
                        PulseRose,
                        stringResource(R.string.common_offline)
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
                val companionOnline = state.isCompanionOnline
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
                            text = stringResource(R.string.dashboard_pc_agent),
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
                val vlcOnline = state.isVlcOnline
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
                            text = stringResource(R.string.nav_vlc),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (vlcOnline) TextPrimaryDark else TextMutedDark,
                                fontSize = 10.sp
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Role badge when connected as Guest
                if (profile != null && ((!state.isSimulatedMode && profile.isGuest) || state.deviceRole.equals("guest", ignoreCase = true))) {
                    val isDark = LocalLazyAssColors.current.isDark
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseAmber.copy(alpha = 0.16f))
                            .border(1.dp, PulseAmber.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.common_guest_badge),
                            color = if (isDark) Color(0xFFFDE68A) else PulseAmber,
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
                                contentDescription = stringResource(R.string.dashboard_mode_mismatch_cd),
                                tint = PulseRose,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.dashboard_mode_mismatch_title),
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
                                    containerColor = PulseRose.copy(alpha = 0.18f),
                                    contentColor = PulseRose
                                ),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("fix_mode_mismatch_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.dashboard_edit_pc_profile),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Wake-on-LAN quick action banner if target PC is offline and WOL is enabled for this profile
            if (!state.isCompanionOnline && profile?.isWolEnabled == true) {
                Spacer(modifier = Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = onWakeOnLan,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseEmerald.copy(alpha = 0.2f),
                        contentColor = PulseEmerald
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wake_on_lan_button")
                ) {
                    Icon(
                        Icons.Default.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.dashboard_wake_wol), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ShutdownTimerBanner(
    secondsRemaining: Int,
    action: PowerAction = PowerAction.SHUTDOWN,
    onCancel: () -> Unit
) {
    val mins = secondsRemaining / 60
    val secs = secondsRemaining % 60
    val formattedTime = String.format(java.util.Locale.US, "%02d:%02d", mins, secs)

    val accentColor = if (action == PowerAction.RESTART) PulseCyan else PulseRose
    val secondaryBorderColor = if (action == PowerAction.RESTART) Color(0xFF38BDF8) else PulseAmber
    val actionIcon = if (action == PowerAction.RESTART) Icons.Default.RestartAlt else Icons.Default.PowerSettingsNew

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shutdown_timer_banner"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = accentColor.copy(alpha = 0.15f)),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.horizontalGradient(listOf(accentColor, secondaryBorderColor)))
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
                        .background(accentColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = actionIcon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.dashboard_timer_scheduled, action.title),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                    )
                    Text(
                        text = stringResource(R.string.dashboard_timer_executing, formattedTime),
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
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cancel_shutdown_button")
            ) {
                Icon(
                    Icons.Default.Cancel,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.common_cancel), fontSize = 12.sp)
            }
        }
    }
}

