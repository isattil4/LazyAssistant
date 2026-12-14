package satti.ibraheem.ui.components.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val VOLUME_STEP_DELTAS = listOf(-10, -5, 5, 10)
private val VOLUME_PERCENT_PRESETS = listOf(0, 25, 50, 75, 100)

@Composable
fun SystemVolumeCard(
    volume: Int,
    isMuted: Boolean,
    onVolumeChange: (Int) -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    isCompanionOnline: Boolean = true
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isCompanionOnline) 1f else 0.6f)
            .testTag("system_volume_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (!isCompanionOnline) {
                ControlCardOfflineBadge(
                    tag = "volume_offline_badge",
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Volume Header Row with Readout and Mute
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                if (isMuted) PulseRose.copy(alpha = 0.2f) else PulseCyan.copy(
                                    alpha = 0.2f
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                isMuted -> Icons.AutoMirrored.Filled.VolumeOff
                                volume == 0 -> Icons.AutoMirrored.Filled.VolumeMute
                                volume < 40 -> Icons.AutoMirrored.Filled.VolumeDown
                                else -> Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = stringResource(R.string.volume_icon_cd),
                            tint = if (isMuted) PulseRose else PulseCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = if (isMuted) stringResource(R.string.volume_muted) else stringResource(R.string.common_percent, volume),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isMuted) PulseRose else TextPrimaryDark
                            )
                        )
                        Text(
                            text = stringResource(R.string.volume_master_title),
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                // Mute toggle button
                FilledTonalButton(
                    onClick = onToggleMute,
                    enabled = isCompanionOnline,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isMuted) PulseRose else PulseCardBgElevated,
                        contentColor = if (isMuted) MaterialTheme.colorScheme.onError else TextPrimaryDark,
                        disabledContainerColor = PulseCardBgElevated.copy(alpha = 0.45f),
                        disabledContentColor = TextMutedDark
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mute_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (isMuted) R.string.volume_unmute else R.string.volume_mute),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Volume Slider
            Slider(
                value = if (isMuted) 0f else volume.toFloat(),
                onValueChange = { onVolumeChange(it.toInt()) },
                valueRange = 0f..100f,
                enabled = isCompanionOnline,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("system_volume_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = PulseCyan,
                    activeTrackColor = PulseCyan,
                    inactiveTrackColor = PulseCardBgElevated,
                    disabledThumbColor = TextMutedDark,
                    disabledActiveTrackColor = TextMutedDark.copy(alpha = 0.4f),
                    disabledInactiveTrackColor = PulseCardBgElevated.copy(alpha = 0.2f)
                )
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Steppers & Presets Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VOLUME_STEP_DELTAS.forEach { delta ->
                    VolumeStepChip(
                        label = if (delta > 0) "+$delta%" else "$delta%",
                        enabled = isCompanionOnline,
                        onClick = { onStepVolume(delta) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Preset percentages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VOLUME_PERCENT_PRESETS.forEach { targetVol ->
                    val isSelected = isCompanionOnline && !isMuted && volume == targetVol
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .selectable(
                                selected = isSelected,
                                enabled = isCompanionOnline,
                                role = Role.Tab,
                                onClick = { onVolumeChange(targetVol) }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.common_percent, targetVol),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = when {
                                    !isCompanionOnline -> TextMutedDark.copy(alpha = 0.45f)
                                    isSelected -> PulseCyan
                                    else -> TextMutedDark
                                },
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ControlCardOfflineBadge(
    tag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = PulseRose.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, PulseRose.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.dashboard_card_pc_offline),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseRose,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                ),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = stringResource(R.string.dashboard_card_offline_hint),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 10.sp
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
fun VolumeStepChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(PulseCardBgElevated)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (enabled) TextSecondaryDark else TextMutedDark.copy(alpha = 0.4f),
                fontWeight = FontWeight.Bold
            )
        )
    }
}
