package satti.ibraheem.ui.components.dashboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.components.FindMovedPcButton
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseGuestPillText
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.PulseSurfaceHighlight
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.ui.theme.withMonoNumerals
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

@Composable
fun ConnectionStatusCard(
    state: LazyAssUiState,
    onRefresh: () -> Unit,
    onWakeOnLan: () -> Unit,
    onChangeTarget: () -> Unit,
    onOpenDetails: () -> Unit,
    onFindMovedPc: () -> Unit = {}
) {
    ConnectionStatusCardContent(
        profile = state.effectiveProfile,
        overallStatus = state.overallStatus,
        primaryLatencyMs = state.primaryLatencyMs,
        isCheckingConnection = state.isCheckingConnection,
        isCompanionOnline = state.isCompanionOnline,
        isVlcOnline = state.isVlcOnline,
        isSimulatedMode = state.isSimulatedMode,
        deviceRole = state.deviceRole,
        isGuestSystemControlsLocked = state.isGuestSystemControlsLocked,
        modeMismatchWarning = state.modeMismatchWarning,
        isSearchingMovedPc = state.isSearchingMovedPc,
        onRefresh = onRefresh,
        onWakeOnLan = onWakeOnLan,
        onChangeTarget = onChangeTarget,
        onOpenDetails = onOpenDetails,
        onFindMovedPc = onFindMovedPc
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionStatusCardContent(
    profile: PcProfile?,
    overallStatus: OverallConnectionStatus,
    primaryLatencyMs: Long?,
    isCheckingConnection: Boolean,
    isCompanionOnline: Boolean,
    isVlcOnline: Boolean,
    isSimulatedMode: Boolean,
    deviceRole: String,
    isGuestSystemControlsLocked: Boolean,
    modeMismatchWarning: String?,
    isSearchingMovedPc: Boolean,
    onRefresh: () -> Unit,
    onWakeOnLan: () -> Unit,
    onChangeTarget: () -> Unit,
    onOpenDetails: () -> Unit,
    onFindMovedPc: () -> Unit
) {
    val borderColor = PulseBorder
    val highlightColor = PulseSurfaceHighlight
    val targetStatusTint = when (overallStatus) {
        OverallConnectionStatus.ONLINE -> PulseEmerald
        OverallConnectionStatus.PARTIAL -> PulseAmber
        OverallConnectionStatus.OFFLINE -> PulseRose
        OverallConnectionStatus.SIMULATED -> PulseCyan
    }
    val statusIconTint by animateColorAsState(
        targetValue = targetStatusTint,
        animationSpec = tween(durationMillis = 260),
        label = "connection_card_status_tint"
    )
    val cardBorderBrush = remember(borderColor, highlightColor) {
        Brush.verticalGradient(
            listOf(
                highlightColor,
                borderColor
            )
        )
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenDetails)
            .testTag("connection_status_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = cardBorderBrush)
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
                            .background(statusIconTint.copy(alpha = 0.15f))
                            .border(1.dp, statusIconTint.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = statusIconTint,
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
                            style = if (profile != null) {
                                MaterialTheme.typography.bodySmall.withMonoNumerals().copy(
                                    color = TextSecondaryDark,
                                    fontSize = 11.sp
                                )
                            } else {
                                MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !isCheckingConnection,
                    modifier = Modifier.testTag("refresh_connection_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.dashboard_refresh_cd),
                        tint = if (isCheckingConnection) PulseCyan.copy(alpha = 0.5f) else PulseCyan
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val (statusColor, statusText) = when (overallStatus) {
                    OverallConnectionStatus.SIMULATED -> if (isCompanionOnline) {
                        Pair(PulseCyan, stringResource(R.string.dashboard_sim_online))
                    } else {
                        Pair(PulseAmber, stringResource(R.string.dashboard_sim_standby))
                    }

                    OverallConnectionStatus.ONLINE -> Pair(
                        PulseEmerald,
                        stringResource(R.string.dashboard_connected_ms, primaryLatencyMs ?: 8)
                    )

                    OverallConnectionStatus.PARTIAL -> Pair(
                        PulseAmber,
                        stringResource(R.string.dashboard_partial_ms, primaryLatencyMs ?: 0)
                    )

                    OverallConnectionStatus.OFFLINE -> Pair(
                        PulseRose,
                        stringResource(R.string.common_offline)
                    )
                }

                StatusPillBadge(label = statusText, color = statusColor, isOutlined = true)

                StatusDotPill(
                    label = stringResource(R.string.dashboard_pc_agent),
                    isActive = isCompanionOnline,
                    activeDotColor = PulseEmerald
                )

                StatusDotPill(
                    label = stringResource(R.string.nav_vlc),
                    isActive = isVlcOnline,
                    activeDotColor = PulseAmber
                )

                if (profile != null && ((!isSimulatedMode && profile.isGuest) || deviceRole.equals("guest", ignoreCase = true))) {
                    Box(
                        modifier = Modifier
                            .testTag(if (isGuestSystemControlsLocked) "guest_vlc_only_pill" else "guest_role_pill")
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseAmber.copy(alpha = 0.16f))
                            .border(1.dp, PulseAmber.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (isGuestSystemControlsLocked) R.string.common_guest_vlc_only_badge else R.string.common_guest_badge
                            ),
                            color = PulseGuestPillText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (modeMismatchWarning != null) {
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
                            text = modeMismatchWarning,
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

            if (!isSimulatedMode && profile != null && !isCompanionOnline) {
                Spacer(modifier = Modifier.height(10.dp))
                FindMovedPcButton(
                    isSearching = isSearchingMovedPc,
                    onClick = onFindMovedPc,
                    testTag = "find_moved_pc_button"
                )
            }

            if (!isCompanionOnline && profile?.isWolEnabled == true) {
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
private fun StatusPillBadge(
    label: String,
    color: Color,
    isOutlined: Boolean
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.18f))
            .then(
                if (isOutlined) {
                    Modifier.border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                } else {
                    Modifier
                }
            )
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
                    .background(color)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(
                    color = color,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun StatusDotPill(
    label: String,
    isActive: Boolean,
    activeDotColor: Color
) {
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
                    .background(if (isActive) activeDotColor else PulseRose)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (isActive) TextPrimaryDark else TextMutedDark,
                    fontSize = 10.sp
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
