package satti.ibraheem.ui.components.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.components.AdaptiveChipGrid
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseIndigo
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.PulseSurfaceHighlight
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun PowerControlGrid(
    isGuest: Boolean = false,
    isGuestExpanded: Boolean? = null,
    onGuestExpandedChange: ((Boolean) -> Unit)? = null,
    onActionSelected: (PowerAction) -> Unit
) {
    val enabled = !isGuest
    var localGuestExpanded by remember(isGuest) { mutableStateOf(false) }
    val guestExpanded = isGuestExpanded ?: localGuestExpanded
    val toggleGuestExpanded = {
        val next = !guestExpanded
        if (onGuestExpandedChange != null) {
            onGuestExpandedChange(next)
        } else {
            localGuestExpanded = next
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isGuest) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { toggleGuestExpanded() }
                    .testTag("power_restricted_guest_banner"),
                shape = RoundedCornerShape(10.dp),
                color = PulseRose.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, PulseRose.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = PulseRose,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.power_guest_banner),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = PulseRose
                            )
                        )
                    }
                    Icon(
                        imageVector = if (guestExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(
                            if (guestExpanded) R.string.power_hide_controls_cd else R.string.power_show_controls_cd
                        ),
                        tint = PulseRose,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        AnimatedVisibility(visible = !isGuest || guestExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {

        // Big primary actions: Shutdown & Hibernate
        val shutdownTitle = stringResource(R.string.power_shutdown)
        val shutdownSub = stringResource(if (enabled) R.string.power_shutdown_sub else R.string.power_admin_only)
        val hibernateTitle = stringResource(R.string.power_hibernate)
        val hibernateSub = stringResource(if (enabled) R.string.power_hibernate_sub else R.string.power_admin_only)
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val primaryTitleStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val halfSlot = ((maxWidth - 10.dp) / 2f).coerceAtLeast(0.dp)
            val shutdownNeeded = with(density) {
                textMeasurer.measure(shutdownTitle, style = primaryTitleStyle).size.width.toDp()
            } + 32.dp
            val hibernateNeeded = with(density) {
                textMeasurer.measure(hibernateTitle, style = primaryTitleStyle).size.width.toDp()
            } + 32.dp
            val fitsTwoColumns = halfSlot >= maxOf(shutdownNeeded, hibernateNeeded)

            if (fitsTwoColumns) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PowerActionButton(
                        title = shutdownTitle,
                        subtitle = shutdownSub,
                        icon = Icons.Default.PowerSettingsNew,
                        accentColor = PulseRose,
                        enabled = enabled,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("power_shutdown_button"),
                        onClick = { if (enabled) onActionSelected(PowerAction.SHUTDOWN) }
                    )

                    PowerActionButton(
                        title = hibernateTitle,
                        subtitle = hibernateSub,
                        icon = ImageVector.vectorResource(R.drawable.ic_qs_hibernate),
                        accentColor = PulseAmber,
                        enabled = enabled,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("power_hibernate_button"),
                        onClick = { if (enabled) onActionSelected(PowerAction.HIBERNATE) }
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PowerActionButton(
                        title = shutdownTitle,
                        subtitle = shutdownSub,
                        icon = Icons.Default.PowerSettingsNew,
                        accentColor = PulseRose,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("power_shutdown_button"),
                        onClick = { if (enabled) onActionSelected(PowerAction.SHUTDOWN) }
                    )

                    PowerActionButton(
                        title = hibernateTitle,
                        subtitle = hibernateSub,
                        icon = ImageVector.vectorResource(R.drawable.ic_qs_hibernate),
                        accentColor = PulseAmber,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("power_hibernate_button"),
                        onClick = { if (enabled) onActionSelected(PowerAction.HIBERNATE) }
                    )
                }
            }
        }

        // Secondary actions: balanced 3-column row (Sleep, Restart, Lock PC)
        AdaptiveChipGrid(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 10.dp,
            verticalSpacing = 10.dp
        ) {
            CompactPowerButton(
                title = stringResource(R.string.power_sleep),
                icon = Icons.Default.NightlightRound,
                accentColor = PulseIndigo,
                enabled = enabled,
                containerColor = PulseCardBgElevated,
                modifier = Modifier.testTag("power_sleep_button"),
                onClick = { if (enabled) onActionSelected(PowerAction.SLEEP) }
            )

            CompactPowerButton(
                title = stringResource(R.string.power_restart),
                icon = Icons.Default.RestartAlt,
                accentColor = PulseCyan,
                enabled = enabled,
                containerColor = PulseCardBgElevated,
                borderColor = PulseCyan.copy(alpha = 0.38f),
                modifier = Modifier.testTag("power_restart_button"),
                onClick = { if (enabled) onActionSelected(PowerAction.RESTART) }
            )

            CompactPowerButton(
                title = stringResource(R.string.power_lock_pc),
                icon = Icons.Default.Lock,
                accentColor = TextSecondaryDark,
                enabled = enabled,
                containerColor = PulseCardBgElevated,
                modifier = Modifier.testTag("power_lock_button"),
                onClick = { if (enabled) onActionSelected(PowerAction.LOCK) }
            )
        }
            }
        }
    }
}

@Composable
private fun PowerActionButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val cardAlpha = if (enabled) 1.0f else 0.45f
    val effectiveAccent = if (enabled) accentColor else TextMutedDark

    Card(
        modifier = modifier
            .alpha(cardAlpha)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = if (enabled) {
                Brush.verticalGradient(
                    listOf(
                        accentColor.copy(alpha = 0.65f),
                        PulseBorder
                    )
                )
            } else {
                Brush.verticalGradient(
                    listOf(
                        PulseBorder.copy(alpha = 0.3f),
                        PulseBorder.copy(alpha = 0.3f)
                    )
                )
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (enabled) {
                        Brush.verticalGradient(
                            listOf(
                                accentColor.copy(alpha = 0.10f),
                                Color.Transparent
                            )
                        )
                    } else {
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                    }
                )
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(effectiveAccent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = effectiveAccent,
                        modifier = Modifier.size(24.dp)
                    )
                }
                if (!enabled) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = stringResource(R.string.power_locked_cd),
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) TextPrimaryDark else TextSecondaryDark
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
    enabled: Boolean = true,
    containerColor: Color = PulseCardBg,
    borderColor: Color? = null,
    iconContentDescription: String = title,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val cardAlpha = if (enabled) 1.0f else 0.45f
    val effectiveAccent = if (enabled) accentColor else TextMutedDark
    val effectiveBorderColor = borderColor ?: PulseBorder

    Card(
        modifier = modifier
            .heightIn(min = 48.dp)
            .alpha(cardAlpha)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = if (enabled) containerColor else PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.verticalGradient(
                listOf(
                    if (enabled) {
                        if (borderColor != null) borderColor else PulseSurfaceHighlight
                    } else {
                        effectiveBorderColor.copy(alpha = 0.3f)
                    },
                    effectiveBorderColor.copy(alpha = if (enabled) 1f else 0.3f)
                )
            )
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = if (enabled) icon else Icons.Default.Lock,
                contentDescription = iconContentDescription,
                tint = effectiveAccent,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) TextPrimaryDark else TextSecondaryDark
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
