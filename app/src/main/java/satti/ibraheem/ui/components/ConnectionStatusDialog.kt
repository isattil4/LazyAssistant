package satti.ibraheem.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

private data class OverallStatusBannerInfo(
    val background: Color,
    val border: Color,
    val title: String,
    val subtitle: String
)

@Composable
private fun rememberCheckingSpinAngle(isChecking: Boolean): State<Float> {
    if (!isChecking) {
        return remember { mutableFloatStateOf(0f) }
    }
    val infiniteTransition = rememberInfiniteTransition(label = "refresh_spin")
    return infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing)
        ),
        label = "spin"
    )
}

@Composable
fun ConnectionStatusDialog(
    state: LazyAssUiState,
    onRefresh: () -> Unit,
    onOpenGuide: () -> Unit,
    onRetrustCert: () -> Unit = {},
    onFindMovedPc: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val profile = state.effectiveProfile
    val spinAngleState = rememberCheckingSpinAngle(state.isCheckingConnection)

    val statusTint = when (state.overallStatus) {
        OverallConnectionStatus.ONLINE -> PulseEmerald
        OverallConnectionStatus.PARTIAL -> PulseAmber
        OverallConnectionStatus.OFFLINE -> PulseRose
        OverallConnectionStatus.SIMULATED -> PulseCyan
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("connection_status_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(statusTint.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = null,
                        tint = statusTint,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column {
                    Text(
                        text = stringResource(R.string.conn_dialog_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = profile?.name ?: stringResource(R.string.conn_dialog_no_target),
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val targetHost = profile?.host ?: stringResource(R.string.conn_banner_target_host)
                val banner = when (state.overallStatus) {
                    OverallConnectionStatus.ONLINE -> OverallStatusBannerInfo(
                        background = PulseEmerald.copy(alpha = 0.15f),
                        border = PulseEmerald.copy(alpha = 0.4f),
                        title = stringResource(R.string.conn_banner_all_title),
                        subtitle = stringResource(R.string.conn_banner_all_sub)
                    )

                    OverallConnectionStatus.PARTIAL -> OverallStatusBannerInfo(
                        background = PulseAmber.copy(alpha = 0.15f),
                        border = PulseAmber.copy(alpha = 0.4f),
                        title = stringResource(R.string.conn_banner_partial_title),
                        subtitle = stringResource(
                            if (state.isCompanionOnline) {
                                R.string.conn_banner_partial_companion
                            } else {
                                R.string.conn_banner_partial_vlc
                            }
                        )
                    )

                    OverallConnectionStatus.OFFLINE -> OverallStatusBannerInfo(
                        background = PulseRose.copy(alpha = 0.15f),
                        border = PulseRose.copy(alpha = 0.4f),
                        title = stringResource(R.string.conn_banner_offline_title),
                        subtitle = stringResource(R.string.conn_banner_offline_sub, targetHost)
                    )

                    OverallConnectionStatus.SIMULATED -> OverallStatusBannerInfo(
                        background = PulseCyan.copy(alpha = 0.15f),
                        border = PulseCyan.copy(alpha = 0.4f),
                        title = stringResource(R.string.conn_banner_sim_title),
                        subtitle = stringResource(R.string.conn_banner_sim_sub)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(banner.background)
                        .border(1.dp, banner.border, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(banner.border)
                        )
                        Column {
                            Text(
                                text = banner.title,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = banner.subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                        }
                    }
                }

                if (state.modeMismatchWarning != null) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dialog_mode_mismatch_warning"),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseRose.copy(alpha = 0.15f)),
                        border = CardDefaults.outlinedCardBorder()
                            .copy(brush = Brush.horizontalGradient(listOf(PulseRose, PulseAmber)))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = PulseRose,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.conn_security_rejection_title),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = PulseRose,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.6.sp
                                    )
                                )
                                Text(
                                    text = state.modeMismatchWarning,
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextPrimaryDark)
                                )
                                if (state.modeMismatchWarning.contains("TLS certificate changed", ignoreCase = true)) {
                                    OutlinedButton(
                                        onClick = onRetrustCert,
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseAmber),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("retrust_tls_cert_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.conn_retrust_cert),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val companionEndpoint = buildString {
                    append("${profile?.host ?: "127.0.0.1"}:${profile?.agentPort ?: 5000}")
                    if (state.isCompanionOnline && !state.companionServerVersion.isNullOrBlank()) {
                        append(" • v${state.companionServerVersion}")
                    }
                }
                ServiceStatusRow(
                    name = stringResource(R.string.conn_service_companion),
                    endpoint = companionEndpoint,
                    isOnline = state.isCompanionOnline,
                    latencyMs = state.companionLatencyMs,
                    icon = Icons.Default.Terminal
                )

                val companionUpdate = if (state.isCompanionOnline) state.companionUpdateAvailable else null
                if (companionUpdate != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(PulseEmerald.copy(alpha = 0.12f))
                            .border(0.8.dp, PulseEmerald.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("connection_dialog_update_notice")
                    ) {
                        Text(
                            text = stringResource(
                                R.string.conn_companion_update_notice,
                                companionUpdate.version,
                                companionUpdate.channel
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseEmerald,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 15.sp
                            )
                        )
                    }
                }

                ServiceStatusRow(
                    name = stringResource(R.string.conn_service_vlc),
                    endpoint = stringResource(R.string.conn_vlc_proxied, profile?.agentPort ?: 5000),
                    isOnline = state.isVlcOnline,
                    latencyMs = state.vlcLatencyMs,
                    icon = Icons.Default.OndemandVideo
                )

                ApiSecurityCard(
                    isHttps = profile?.useHttps == true,
                    isAuth = profile?.authToken?.isNotBlank() == true
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (state.autoHeartbeatEnabled) {
                            stringResource(R.string.conn_heartbeat_every, state.heartbeatIntervalSeconds)
                        } else {
                            stringResource(R.string.conn_heartbeat_paused)
                        },
                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                    )

                    if (state.lastCheckedTimestamp != null) {
                        val secondsAgo =
                            (System.currentTimeMillis() - state.lastCheckedTimestamp) / 1000
                        Text(
                            text = if (secondsAgo < 5) {
                                stringResource(R.string.conn_checked_just_now)
                            } else {
                                stringResource(R.string.conn_checked_ago, secondsAgo)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                        )
                    }
                }

                if (!state.isSimulatedMode && profile != null && !state.isCompanionOnline) {
                    FilledTonalButton(
                        onClick = onFindMovedPc,
                        enabled = !state.isSearchingMovedPc,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = PulseCyan.copy(alpha = 0.18f),
                            contentColor = PulseCyan
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("dialog_find_moved_pc_button")
                    ) {
                        if (state.isSearchingMovedPc) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = PulseCyan,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (state.isSearchingMovedPc) R.string.dashboard_finding_moved_pc
                                else R.string.dashboard_find_moved_pc
                            ),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (state.overallStatus == OverallConnectionStatus.OFFLINE) {
                    ConnectionChecklistCard()
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onRefresh,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = PulseOnCyan
                ),
                shape = RoundedCornerShape(8.dp),
                enabled = !state.isCheckingConnection,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("test_connection_dialog_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer {
                            rotationZ = if (state.isCheckingConnection) spinAngleState.value else 0f
                        }
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (state.isCheckingConnection) R.string.conn_checking else R.string.conn_test_connection
                    ),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenGuide()
                },
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.conn_setup_guide))
            }
        }
    )
}
