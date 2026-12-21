package satti.ibraheem.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.ui.theme.withMonoNumerals
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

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
private fun LastCheckedLabel(timestampMs: Long) {
    val secondsAgo by produceState(
        initialValue = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L),
        key1 = timestampMs
    ) {
        while (isActive) {
            value = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }
    Text(
        text = if (secondsAgo < 5L) {
            stringResource(R.string.conn_checked_just_now)
        } else {
            stringResource(R.string.conn_checked_ago, secondsAgo)
        },
        style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(color = TextMutedDark)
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
        properties = DialogSizing.UnconstrainedWidthProperties,
        modifier = Modifier
            .standardDialogWidth()
            .testTag("connection_status_dialog"),
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 0.dp,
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
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val targetHost = profile?.host ?: stringResource(R.string.conn_banner_target_host)
                ConnectionOverallStatusBanner(
                    overallStatus = state.overallStatus,
                    isCompanionOnline = state.isCompanionOnline,
                    targetHost = targetHost
                )

                state.modeMismatchWarning?.let { warning ->
                    ConnectionModeMismatchCard(
                        warningMessage = warning,
                        onRetrustCert = onRetrustCert
                    )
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
                    icon = Icons.Default.Terminal,
                    badgeTestTag = "conn_companion_status_badge"
                )

                val companionUpdate = if (state.isCompanionOnline) state.companionUpdateAvailable else null
                if (companionUpdate != null) {
                    CompanionUpdateNoticeBox(update = companionUpdate)
                }

                ServiceStatusRow(
                    name = stringResource(R.string.conn_service_vlc),
                    endpoint = stringResource(R.string.conn_vlc_proxied, profile?.agentPort ?: 5000),
                    isOnline = state.isVlcOnline,
                    latencyMs = state.vlcLatencyMs,
                    icon = Icons.Default.OndemandVideo,
                    showLatency = false,
                    badgeTestTag = "conn_vlc_status_badge"
                )

                ApiSecurityCard(
                    isHttps = profile?.useHttps == true,
                    isAuth = profile?.authToken?.isNotBlank() == true
                )

                AdaptiveOverflowPair(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 8.dp,
                    verticalSpacing = 4.dp,
                    stackEndAligned = false
                ) {
                    Text(
                        text = if (state.autoHeartbeatEnabled) {
                            stringResource(R.string.conn_heartbeat_every, state.heartbeatIntervalSeconds)
                        } else {
                            stringResource(R.string.conn_heartbeat_paused)
                        },
                        style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(color = TextMutedDark)
                    )

                    state.lastCheckedTimestamp?.let { ts ->
                        LastCheckedLabel(timestampMs = ts)
                    }
                }

                if (!state.isSimulatedMode && profile != null && !state.isCompanionOnline) {
                    FindMovedPcButton(
                        isSearching = state.isSearchingMovedPc,
                        onClick = onFindMovedPc,
                        testTag = "dialog_find_moved_pc_button"
                    )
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
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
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
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.conn_setup_guide),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}
