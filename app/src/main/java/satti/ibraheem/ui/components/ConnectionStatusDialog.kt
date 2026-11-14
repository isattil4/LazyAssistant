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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

@Composable
fun ConnectionStatusDialog(
    state: LazyAssUiState,
    onRefresh: () -> Unit,
    onOpenGuide: () -> Unit,
    onRetrustCert: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val profile = state.selectedProfile

    val infiniteTransition = rememberInfiniteTransition(label = "refresh_spin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing)
        ),
        label = "spin"
    )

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
                        .background(
                            when (state.overallStatus) {
                                OverallConnectionStatus.ONLINE -> PulseEmerald.copy(alpha = 0.2f)
                                OverallConnectionStatus.PARTIAL -> PulseAmber.copy(alpha = 0.2f)
                                OverallConnectionStatus.OFFLINE -> PulseRose.copy(alpha = 0.2f)
                                OverallConnectionStatus.SIMULATED -> PulseCyan.copy(alpha = 0.2f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = null,
                        tint = when (state.overallStatus) {
                            OverallConnectionStatus.ONLINE -> PulseEmerald
                            OverallConnectionStatus.PARTIAL -> PulseAmber
                            OverallConnectionStatus.OFFLINE -> PulseRose
                            OverallConnectionStatus.SIMULATED -> PulseCyan
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column {
                    Text(
                        text = "Connection Status",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = profile?.name ?: "No Target PC",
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
                // Overall Status Banner
                val (statusBg, statusBorder, statusTitle, statusSubtitle) = when (state.overallStatus) {
                    OverallConnectionStatus.ONLINE -> listOf(
                        PulseEmerald.copy(alpha = 0.15f),
                        PulseEmerald.copy(alpha = 0.4f),
                        "All Services Connected",
                        "Companion Agent & VLC HTTP reachable"
                    )

                    OverallConnectionStatus.PARTIAL -> listOf(
                        PulseAmber.copy(alpha = 0.15f),
                        PulseAmber.copy(alpha = 0.4f),
                        "Partial Connection",
                        if (state.isCompanionOnline) "Companion online, VLC offline" else "VLC online, Companion offline"
                    )

                    OverallConnectionStatus.OFFLINE -> listOf(
                        PulseRose.copy(alpha = 0.15f),
                        PulseRose.copy(alpha = 0.4f),
                        "Disconnected / Standby",
                        "Cannot reach ${profile?.host ?: "target host"}"
                    )

                    OverallConnectionStatus.SIMULATED -> listOf(
                        PulseCyan.copy(alpha = 0.15f),
                        PulseCyan.copy(alpha = 0.4f),
                        "Simulator Demo Mode",
                        "Using simulated response for testing"
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(statusBg as Color)
                        .border(1.dp, statusBorder as Color, RoundedCornerShape(10.dp))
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
                                .background(statusBorder)
                        )
                        Column {
                            Text(
                                text = statusTitle as String,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = statusSubtitle as String,
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                        }
                    }
                }

                // Mode Mismatch Warning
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
                                    text = "SECURITY REJECTION / MODE MISMATCH",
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
                                        modifier = Modifier.testTag("retrust_tls_cert_button")
                                    ) {
                                        Text(
                                            text = "Re-trust PC Certificate",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Service 1: Companion Server
                ServiceStatusRow(
                    name = "PC Companion Agent",
                    endpoint = "${profile?.host ?: "127.0.0.1"}:${profile?.agentPort ?: 5000}",
                    isOnline = state.isCompanionOnline || state.isSimulatedMode,
                    latencyMs = state.companionLatencyMs,
                    icon = Icons.Default.Terminal
                )

                // Service 2: VLC HTTP Server
                ServiceStatusRow(
                    name = "VLC Media HTTP",
                    endpoint = "${profile?.host ?: "127.0.0.1"}:${profile?.vlcPort ?: 8080}",
                    isOnline = state.isVlcOnline || state.isSimulatedMode,
                    latencyMs = state.vlcLatencyMs,
                    icon = Icons.Default.OndemandVideo
                )

                // Service 3: Security & E2EE Status Card
                val isHttps = profile?.useHttps == true
                val isE2ee = !isHttps && (profile?.isE2eeEnabled == true && profile.encryptionKey.isNotBlank())
                val isAuth = !isE2ee && (profile?.authToken?.isNotBlank() == true)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            if (isE2ee) listOf(PulseEmerald.copy(alpha = 0.5f), PulseBorder)
                            else if (isHttps) listOf(PulseCyan.copy(alpha = 0.5f), PulseBorder)
                            else listOf(PulseBorder, PulseBorder)
                        )
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (isE2ee || isAuth || isHttps) PulseEmerald.copy(alpha = 0.2f) else PulseBorder.copy(
                                                alpha = 0.4f
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = if (isE2ee || isAuth || isHttps) PulseEmerald else TextMutedDark,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = "API Security",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        when {
                                            isHttps -> PulseCyan.copy(alpha = 0.2f)
                                            isE2ee -> PulseAmber.copy(alpha = 0.2f)
                                            isAuth -> PulseCyan.copy(alpha = 0.2f)
                                            else -> PulseEmerald.copy(alpha = 0.15f)
                                        }
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isHttps) "HTTPS TLS" else if (isE2ee) "E2EE ACTIVE" else if (isAuth) "TOKEN AUTH" else "OPEN LAN",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (isHttps) PulseCyan else if (isE2ee) PulseAmber else if (isAuth) PulseCyan else PulseEmerald,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Text(
                            text = buildString {
                                append("• Security Tier: ")
                                append(if (isE2ee) "End-to-End Encrypted (AES-256-GCM AEAD)\n" else if (isAuth) "Token Authenticated (HMAC-SHA256)\n" else "Non-Secure Connection (Open LAN - zero overhead)\n")
                                append("• Payload Encryption: ")
                                append(if (isE2ee) "AES-256-GCM (12-byte random IVs + 128-bit tag)\n" else "None (Plaintext JSON for home LAN)\n")
                                append("• Transport Protocol: ")
                                append(if (isHttps) "HTTPS (TLS encrypted tunnel)" else "HTTP (Direct socket, cleartext allowed)")
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondaryDark,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        )
                    }
                }

                // Timestamp & Heartbeat Info
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (state.autoHeartbeatEnabled) {
                            "Auto-heartbeat: Every ${state.heartbeatIntervalSeconds}s"
                        } else {
                            "Auto-heartbeat: Paused"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                    )

                    if (state.lastCheckedTimestamp != null) {
                        val secondsAgo =
                            (System.currentTimeMillis() - state.lastCheckedTimestamp) / 1000
                        Text(
                            text = if (secondsAgo < 5) "Checked just now" else "Checked ${secondsAgo}s ago",
                            style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                        )
                    }
                }

                // Diagnostic Tips Card if offline
                if (state.overallStatus == OverallConnectionStatus.OFFLINE) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(PulseCardBgElevated)
                            .padding(10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                tint = PulseAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Column {
                                Text(
                                    "Connection Checklist:",
                                    color = PulseAmber,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "1. Make sure PC and phone are on the same Wi-Fi.",
                                    color = TextSecondaryDark,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "2. Start 'python lazy_assistant_server.py' on PC.",
                                    color = TextSecondaryDark,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "3. Allow Python through Windows Firewall if prompted.",
                                    color = TextSecondaryDark,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onRefresh,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(8.dp),
                enabled = !state.isCheckingConnection,
                modifier = Modifier.testTag("test_connection_dialog_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(if (state.isCheckingConnection) spinAngle else 0f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (state.isCheckingConnection) "Checking..." else "Test Connection",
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
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark)
            ) {
                Text("Setup Guide")
            }
        }
    )
}

@Composable
private fun ServiceStatusRow(
    name: String,
    endpoint: String,
    isOnline: Boolean,
    latencyMs: Long?,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(end = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isOnline) PulseEmerald.copy(alpha = 0.2f) else PulseRose.copy(
                                alpha = 0.2f
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isOnline) PulseEmerald else PulseRose,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = endpoint,
                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Latency or Offline Pill
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isOnline) PulseEmerald.copy(alpha = 0.18f) else PulseRose.copy(
                            alpha = 0.18f
                        )
                    )
                    .border(
                        0.8.dp,
                        (if (isOnline) PulseEmerald else PulseRose).copy(alpha = 0.4f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isOnline) "${latencyMs ?: 8} ms" else "Offline",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (isOnline) PulseEmerald else PulseRose,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
