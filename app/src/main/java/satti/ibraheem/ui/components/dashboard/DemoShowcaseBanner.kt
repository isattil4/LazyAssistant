package satti.ibraheem.ui.components.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun DemoShowcaseBanner(
    isAdmin: Boolean,
    isCompanionOnline: Boolean,
    vlcModeLabel: String,
    hasMonitors: Boolean,
    onExitDemo: () -> Unit,
    onToggleDemoRole: () -> Unit,
    onToggleDemoPcOnline: () -> Unit,
    onCycleDemoVlc: () -> Unit,
    onToggleDemoBrightnessSupported: () -> Unit,
    onTriggerDemoTimer: () -> Unit,
    onResetDemoSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(true) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("demo_showcase_banner"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = BorderStroke(1.dp, PulseAmber.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(PulseAmber.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Science,
                            contentDescription = null,
                            tint = PulseAmber,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "INTERACTIVE DEMO",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = PulseAmber,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${if (isAdmin) "Admin" else "Guest"} • ${if (isCompanionOnline) "Online" else "Standby"} • VLC $vlcModeLabel",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onExitDemo,
                        colors = ButtonDefaults.textButtonColors(contentColor = PulseRose),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("demo_exit_button")
                    ) {
                        Text("Exit Demo", fontWeight = FontWeight.Bold, softWrap = false)
                    }
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("demo_showcase_toggle_expand")
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (expanded) "Collapse Demo Controls" else "Expand Demo Controls",
                            tint = TextSecondaryDark
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val roleAccent = if (isAdmin) PulseEmerald else PulseAmber
                        DemoControlChip(
                            icon = Icons.Default.AdminPanelSettings,
                            label = if (isAdmin) "Role: Admin" else "Role: Guest",
                            containerColor = roleAccent.copy(alpha = 0.16f),
                            contentColor = roleAccent,
                            testTag = "demo_toggle_role_chip",
                            onClick = onToggleDemoRole,
                            modifier = Modifier.weight(1f)
                        )

                        val pcAccent = if (isCompanionOnline) PulseCyan else PulseRose
                        DemoControlChip(
                            icon = Icons.Default.PowerSettingsNew,
                            label = if (isCompanionOnline) "PC: Online" else "PC: Standby",
                            containerColor = pcAccent.copy(alpha = 0.16f),
                            contentColor = pcAccent,
                            testTag = "demo_toggle_pc_standby_chip",
                            onClick = onToggleDemoPcOnline,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DemoControlChip(
                            icon = Icons.Default.Movie,
                            label = "VLC: $vlcModeLabel",
                            containerColor = PulseAmber.copy(alpha = 0.16f),
                            contentColor = PulseAmber,
                            testTag = "demo_cycle_vlc_state_chip",
                            onClick = onCycleDemoVlc,
                            modifier = Modifier.weight(1f)
                        )

                        DemoControlChip(
                            icon = Icons.Default.DisplaySettings,
                            label = if (hasMonitors) "Displays: 2x" else "Displays: N/A",
                            containerColor = PulseCyan.copy(alpha = 0.14f),
                            contentColor = PulseCyan,
                            testTag = "demo_toggle_monitors_chip",
                            onClick = onToggleDemoBrightnessSupported,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DemoControlChip(
                            icon = Icons.Default.Timer,
                            label = "65s Timer",
                            containerColor = PulseAmber.copy(alpha = 0.16f),
                            contentColor = PulseAmber,
                            testTag = "demo_trigger_timer_chip",
                            onClick = onTriggerDemoTimer,
                            modifier = Modifier.weight(1f)
                        )

                        DemoControlChip(
                            icon = Icons.Default.RestartAlt,
                            label = "Reset Demo",
                            containerColor = PulseCardBg,
                            contentColor = TextSecondaryDark,
                            testTag = "demo_reset_chip",
                            onClick = onResetDemoSession,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DemoControlChip(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
