package satti.ibraheem.ui.components.dashboard

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import satti.ibraheem.ui.components.horizontalScrollWithPagerGuard
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val BRIGHTNESS_STEP_DELTAS = listOf(-10, -5, 5, 10)
private val BRIGHTNESS_PERCENT_PRESETS = listOf(0, 25, 50, 75, 100)

@Composable
fun DisplayBrightnessCard(
    brightnessState: DisplayBrightnessState,
    onBrightnessChange: (Int) -> Unit,
    onStepBrightness: (Int) -> Unit,
    onSelectMonitor: (String?) -> Unit,
    isCompanionOnline: Boolean = true
) {
    val isSupported = brightnessState.isSupported
    val canControl = isSupported && isCompanionOnline
    val effectiveBrightness = brightnessState.effectiveBrightness
    val selectedMonitor = brightnessState.monitors.find { it.id == brightnessState.selectedMonitorId }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("display_brightness_card")
            .alpha(if (canControl) 1f else 0.55f),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (!isCompanionOnline) {
                ControlCardOfflineBadge(
                    tag = "brightness_offline_badge",
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Unsupported Hardware Warning Banner (if PC hardware does not support DDC/CI or brightness control)
            if (!isSupported) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PulseRose.copy(alpha = 0.15f))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = PulseRose,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = brightnessState.unsupportedReason
                                ?: stringResource(R.string.brightness_fallback_unsupported),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = PulseRose,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Header Row with Glowing Sun Icon, Title, and Value readout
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
                            .background(if (isSupported) PulseAmber.copy(alpha = 0.2f) else TextMutedDark.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                !isSupported -> Icons.Default.BrightnessLow
                                effectiveBrightness < 30 -> Icons.Default.BrightnessLow
                                effectiveBrightness < 70 -> Icons.Default.BrightnessMedium
                                else -> Icons.Default.BrightnessHigh
                            },
                            contentDescription = stringResource(R.string.brightness_icon_cd),
                            tint = if (isSupported) PulseAmber else TextMutedDark,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = if (isSupported) {
                                stringResource(R.string.common_percent, effectiveBrightness)
                            } else {
                                stringResource(R.string.brightness_unsupported)
                            },
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isSupported) PulseAmber else TextMutedDark
                            )
                        )
                        Text(
                            text = when {
                                !isSupported -> stringResource(R.string.brightness_disabled_sub)
                                selectedMonitor != null -> selectedMonitor.name
                                brightnessState.monitors.isNotEmpty() -> stringResource(
                                    R.string.brightness_all_displays_count,
                                    brightnessState.monitors.size
                                )
                                else -> stringResource(R.string.brightness_monitor_title)
                            },
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                // Quick Mode Dim / Max Toggle Button
                FilledTonalButton(
                    onClick = {
                        val next = if (effectiveBrightness > 50) 25 else 100
                        onBrightnessChange(next)
                    },
                    enabled = canControl,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseCardBgElevated,
                        contentColor = PulseAmber,
                        disabledContainerColor = PulseCardBgElevated.copy(alpha = 0.4f),
                        disabledContentColor = TextMutedDark
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("brightness_quick_toggle_button")
                ) {
                    Icon(
                        imageVector = if (effectiveBrightness > 50) Icons.Default.BrightnessLow else Icons.Default.BrightnessHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (effectiveBrightness > 50) R.string.brightness_dim else R.string.brightness_max),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            // Multi-Monitor Selection Tabs (if 2 or more monitors detected)
            if (isSupported && brightnessState.monitors.size > 1) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScrollWithPagerGuard(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isAllSelected = brightnessState.selectedMonitorId == null
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isAllSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .selectable(
                                selected = isAllSelected,
                                enabled = canControl,
                                role = Role.Tab,
                                onClick = { onSelectMonitor(null) }
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DesktopWindows,
                                contentDescription = null,
                                tint = if (isAllSelected) PulseAmber else TextMutedDark,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.brightness_all_displays),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isAllSelected) PulseAmber else TextMutedDark,
                                    fontWeight = if (isAllSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            )
                        }
                    }

                    brightnessState.monitors.forEach { mon ->
                        val isSelected = brightnessState.selectedMonitorId == mon.id
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBgElevated)
                                .selectable(
                                    selected = isSelected,
                                    enabled = canControl,
                                    role = Role.Tab,
                                    onClick = { onSelectMonitor(mon.id) }
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${mon.name} (${mon.brightness}%)",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isSelected) PulseAmber else TextMutedDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Brightness Slider with sun endpoint icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.BrightnessLow,
                    contentDescription = stringResource(R.string.brightness_min_cd),
                    tint = if (canControl) TextMutedDark else TextMutedDark.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Slider(
                    value = effectiveBrightness.toFloat(),
                    onValueChange = { onBrightnessChange(it.toInt()) },
                    valueRange = 0f..100f,
                    enabled = canControl,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("brightness_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = PulseAmber,
                        activeTrackColor = PulseAmber,
                        inactiveTrackColor = PulseCardBgElevated,
                        disabledThumbColor = TextMutedDark,
                        disabledActiveTrackColor = TextMutedDark.copy(alpha = 0.4f),
                        disabledInactiveTrackColor = PulseCardBgElevated.copy(alpha = 0.2f)
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.BrightnessHigh,
                    contentDescription = stringResource(R.string.brightness_max_cd),
                    tint = if (canControl) PulseAmber else TextMutedDark.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Steppers Row (-10%, -5%, +5%, +10%)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BRIGHTNESS_STEP_DELTAS.forEach { delta ->
                    VolumeStepChip(
                        label = if (delta > 0) "+$delta%" else "$delta%",
                        enabled = canControl,
                        onClick = { onStepBrightness(delta) },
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
                BRIGHTNESS_PERCENT_PRESETS.forEach { targetVal ->
                    val isSelected = canControl && effectiveBrightness == targetVal
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .selectable(
                                selected = isSelected,
                                enabled = canControl,
                                role = Role.Tab,
                                onClick = { onBrightnessChange(targetVal) }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (targetVal == 0) {
                                stringResource(R.string.brightness_off)
                            } else {
                                stringResource(R.string.common_percent, targetVal)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = when {
                                    !canControl -> TextMutedDark.copy(alpha = 0.4f)
                                    isSelected -> PulseAmber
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
