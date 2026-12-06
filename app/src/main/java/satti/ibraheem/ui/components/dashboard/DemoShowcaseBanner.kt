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
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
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
    modifier: Modifier = Modifier,
    guestVlcOnly: Boolean = false,
    onToggleDemoGuestPolicy: () -> Unit = {}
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
                            text = stringResource(R.string.demo_banner_title),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = PulseAmber,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val roleText = stringResource(
                            if (isAdmin) R.string.demo_role_name_admin else R.string.demo_role_name_guest
                        )
                        val pcStateText = stringResource(
                            if (isCompanionOnline) R.string.demo_pc_state_online else R.string.demo_pc_state_standby
                        )
                        Text(
                            text = stringResource(R.string.demo_summary_line, roleText, pcStateText, vlcModeLabel),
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
                        Text(stringResource(R.string.demo_banner_exit), fontWeight = FontWeight.Bold, softWrap = false)
                    }
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("demo_showcase_toggle_expand")
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = stringResource(
                                if (expanded) R.string.demo_banner_collapse_cd else R.string.demo_banner_expand_cd
                            ),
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
                            label = stringResource(if (isAdmin) R.string.demo_role_admin else R.string.demo_role_guest),
                            containerColor = roleAccent.copy(alpha = 0.16f),
                            contentColor = roleAccent,
                            testTag = "demo_toggle_role_chip",
                            onClick = onToggleDemoRole,
                            modifier = Modifier.weight(1f)
                        )

                        val pcAccent = if (isCompanionOnline) PulseCyan else PulseRose
                        DemoControlChip(
                            icon = Icons.Default.PowerSettingsNew,
                            label = stringResource(if (isCompanionOnline) R.string.demo_pc_online else R.string.demo_pc_standby),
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
                            label = stringResource(R.string.demo_vlc_label, vlcModeLabel),
                            containerColor = PulseAmber.copy(alpha = 0.16f),
                            contentColor = PulseAmber,
                            testTag = "demo_cycle_vlc_state_chip",
                            onClick = onCycleDemoVlc,
                            modifier = Modifier.weight(1f)
                        )

                        DemoControlChip(
                            icon = Icons.Default.DisplaySettings,
                            label = stringResource(if (hasMonitors) R.string.demo_displays_2x else R.string.demo_displays_na),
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
                            label = stringResource(R.string.demo_timer_chip),
                            containerColor = PulseAmber.copy(alpha = 0.16f),
                            contentColor = PulseAmber,
                            testTag = "demo_trigger_timer_chip",
                            onClick = onTriggerDemoTimer,
                            modifier = Modifier.weight(1f)
                        )

                        DemoControlChip(
                            icon = Icons.Default.RestartAlt,
                            label = stringResource(R.string.demo_reset_chip),
                            containerColor = PulseCardBg,
                            contentColor = TextSecondaryDark,
                            testTag = "demo_reset_chip",
                            onClick = onResetDemoSession,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    AnimatedVisibility(visible = !isAdmin) {
                        val policyAccent = if (guestVlcOnly) PulseRose else PulseEmerald
                        DemoControlChip(
                            icon = Icons.Default.Lock,
                            label = stringResource(
                                if (guestVlcOnly) R.string.demo_guest_vlc_only_on else R.string.demo_guest_vlc_only_off
                            ),
                            containerColor = policyAccent.copy(alpha = 0.16f),
                            contentColor = policyAccent,
                            testTag = "demo_toggle_guest_policy_chip",
                            onClick = onToggleDemoGuestPolicy,
                            modifier = Modifier.fillMaxWidth()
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
