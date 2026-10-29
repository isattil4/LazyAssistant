package satti.ibraheem.ui.components.dashboard

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import satti.ibraheem.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.*
import satti.ibraheem.ui.components.SeekJumpIcon
import satti.ibraheem.ui.theme.*
import satti.ibraheem.viewmodel.DeskPulseUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

@Composable
fun PowerControlGrid(
    onActionSelected: (PowerAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Big primary actions: Shutdown & Hibernate
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PowerActionButton(
                title = "Shutdown",
                subtitle = "Turn off PC safely",
                icon = Icons.Default.PowerSettingsNew,
                accentColor = PulseRose,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_shutdown_button"),
                onClick = { onActionSelected(PowerAction.SHUTDOWN) }
            )

            PowerActionButton(
                title = "Hibernate",
                subtitle = "Save session to disk",
                icon = ImageVector.vectorResource(R.drawable.ic_qs_hibernate),
                accentColor = PulseAmber,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_hibernate_button"),
                onClick = { onActionSelected(PowerAction.HIBERNATE) }
            )
        }

        // Secondary actions: Sleep, Restart, Lock
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactPowerButton(
                title = "Sleep",
                icon = Icons.Default.NightlightRound,
                accentColor = Color(0xFF818CF8),
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_sleep_button"),
                onClick = { onActionSelected(PowerAction.SLEEP) }
            )

            CompactPowerButton(
                title = "Restart",
                icon = Icons.Default.RestartAlt,
                accentColor = PulseCyan,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_restart_button"),
                onClick = { onActionSelected(PowerAction.RESTART) }
            )

            CompactPowerButton(
                title = "Lock PC",
                icon = Icons.Default.Lock,
                accentColor = Color(0xFF94A3B8),
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_lock_button"),
                onClick = { onActionSelected(PowerAction.LOCK) }
            )
        }
    }
}

@Composable
private fun PowerActionButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.5f), PulseBorder)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                )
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
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                ),
                maxLines = 1
            )
        }
    }
}
