package satti.ibraheem.ui.components.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.OsType
import satti.ibraheem.ui.theme.LocalLazyAssColors
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private data class OsBadgeVisuals(
    val iconBg: Color,
    val iconTint: Color,
    val badgeBg: Color,
    val badgeBorder: Color,
    val badgeText: Color,
    val labelRes: Int
)

@Composable
private fun resolveOsBadgeVisuals(osType: OsType, isDark: Boolean): OsBadgeVisuals = when (osType) {
    OsType.WINDOWS -> OsBadgeVisuals(
        iconBg = Color(0xFF0078D4).copy(alpha = 0.22f),
        iconTint = Color(0xFF60A5FA),
        badgeBg = Color(0xFF0078D4).copy(alpha = if (isDark) 0.22f else 0.12f),
        badgeBorder = Color(0xFF0078D4).copy(alpha = 0.55f),
        badgeText = if (isDark) Color(0xFF93C5FD) else Color(0xFF0369A1),
        labelRes = R.string.conn_os_windows
    )
    OsType.LINUX -> OsBadgeVisuals(
        iconBg = PulseAmber.copy(alpha = 0.22f),
        iconTint = Color(0xFFFBBF24),
        badgeBg = PulseAmber.copy(alpha = if (isDark) 0.22f else 0.14f),
        badgeBorder = PulseAmber.copy(alpha = 0.55f),
        badgeText = if (isDark) Color(0xFFFDE68A) else Color(0xFFB45309),
        labelRes = R.string.conn_os_linux
    )
    OsType.MACOS -> OsBadgeVisuals(
        iconBg = Color(0xFFA855F7).copy(alpha = 0.22f),
        iconTint = Color(0xFFC084FC),
        badgeBg = Color(0xFFA855F7).copy(alpha = if (isDark) 0.22f else 0.12f),
        badgeBorder = Color(0xFFA855F7).copy(alpha = 0.55f),
        badgeText = if (isDark) Color(0xFFD8B4FE) else Color(0xFF7E22CE),
        labelRes = R.string.conn_os_macos
    )
}

@Composable
fun LanDiscoveryCard(
    currentHost: String,
    isScanning: Boolean,
    hasScanned: Boolean,
    discoveredPcs: List<DiscoveredPc>,
    autoConfiguredBanner: String?,
    onStartScan: () -> Unit,
    onSelectPc: (DiscoveredPc) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.horizontalGradient(
                listOf(
                    PulseCyan.copy(alpha = 0.5f),
                    PulseBorder
                )
            )
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(PulseCyan.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sensors,
                            contentDescription = null,
                            tint = PulseCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.lan_discovery_header),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseCyan,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                        )
                        Text(
                            text = stringResource(R.string.lan_discovery_subtitle),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = TextMutedDark,
                                fontSize = 10.sp
                            )
                        )
                    }
                }

                Button(
                    onClick = onStartScan,
                    enabled = !isScanning,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isScanning) PulseCyan.copy(alpha = 0.3f) else PulseCyan,
                        contentColor = PulseOnCyan
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("scan_local_pcs_button")
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp,
                            color = PulseOnCyan
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.lan_discovery_scanning),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Radar,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = PulseOnCyan
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (hasScanned) R.string.lan_discovery_rescan else R.string.lan_discovery_scan_pcs
                            ),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (isScanning) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(PulseCyan.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp,
                            color = PulseCyan
                        )
                        Text(
                            text = stringResource(R.string.lan_discovery_listening),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = PulseCyan,
                                fontSize = 11.sp
                            )
                        )
                    }
                }
            }

            if (autoConfiguredBanner != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(PulseEmerald.copy(alpha = 0.15f))
                        .border(
                            0.8.dp,
                            PulseEmerald.copy(alpha = 0.4f),
                            RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = PulseEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.lan_discovery_auto_configured, autoConfiguredBanner),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = PulseEmerald,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp
                            )
                        )
                    }
                }
            }

            if (discoveredPcs.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.lan_discovery_found_header),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    discoveredPcs.forEach { pc ->
                        val isCurrentConfig = currentHost == pc.ip
                        DiscoveredPcRow(
                            pc = pc,
                            isCurrentConfig = isCurrentConfig,
                            onSelect = { onSelectPc(pc) }
                        )
                    }
                }
            } else if (hasScanned && !isScanning) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(PulseAmber.copy(alpha = 0.1f))
                        .border(
                            0.8.dp,
                            PulseAmber.copy(alpha = 0.3f),
                            RoundedCornerShape(6.dp)
                        )
                        .padding(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.lan_discovery_empty),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = TextSecondaryDark,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoveredPcRow(
    pc: DiscoveredPc,
    isCurrentConfig: Boolean,
    onSelect: () -> Unit
) {
    val isDark = LocalLazyAssColors.current.isDark
    val osVisuals = resolveOsBadgeVisuals(pc.osType, isDark)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onSelect)
            .testTag("discovered_pc_${pc.ip.replace('.', '_')}"),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrentConfig) PulseCyan.copy(alpha = 0.18f) else PulseCardBg
        ),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.horizontalGradient(
                listOf(
                    if (isCurrentConfig) PulseCyan else PulseBorder,
                    if (isCurrentConfig) PulseCyan else PulseBorder
                )
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(osVisuals.iconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = null,
                        tint = osVisuals.iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = pc.hostname,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(osVisuals.badgeBg)
                                .border(0.8.dp, osVisuals.badgeBorder, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(osVisuals.labelRes),
                                fontSize = 10.sp,
                                color = osVisuals.badgeText,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${pc.ip}:${pc.port} · /${pc.subnetPrefixLength}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseCyan,
                                fontSize = 11.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (pc.isAuthenticated) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(PulseCyan.copy(alpha = 0.2f))
                                    .border(0.6.dp, PulseCyan.copy(alpha = 0.4f), RoundedCornerShape(3.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.lan_discovery_auth_badge),
                                    fontSize = 8.sp,
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onSelect,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isCurrentConfig) PulseCyan.copy(alpha = 0.2f) else Color.Transparent,
                    contentColor = PulseCyan
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                border = BorderStroke(0.8.dp, PulseCyan.copy(alpha = 0.6f)),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(
                        if (isCurrentConfig) R.string.lan_discovery_configured else R.string.lan_discovery_setup_cta
                    ),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

