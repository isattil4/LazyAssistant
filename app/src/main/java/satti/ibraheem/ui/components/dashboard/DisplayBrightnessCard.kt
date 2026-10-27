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
fun DisplayBrightnessCard(
    brightness: Int,
    onBrightnessChange: (Int) -> Unit,
    onStepBrightness: (Int) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("display_brightness_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row with glowing Amber Sun Icon, Title, and Value readout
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
                            .background(PulseAmber.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                brightness < 30 -> Icons.Default.BrightnessLow
                                brightness < 70 -> Icons.Default.BrightnessMedium
                                else -> Icons.Default.BrightnessHigh
                            },
                            contentDescription = "Display Brightness Icon",
                            tint = PulseAmber,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "$brightness%",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = PulseAmber
                            )
                        )
                        Text(
                            text = "Monitor Brightness",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                // Quick Mode Dim / Max Toggle Button
                FilledTonalButton(
                    onClick = {
                        val next = if (brightness > 50) 25 else 100
                        onBrightnessChange(next)
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseCardBgElevated,
                        contentColor = PulseAmber
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("brightness_quick_toggle_button")
                ) {
                    Icon(
                        imageVector = if (brightness > 50) Icons.Default.BrightnessLow else Icons.Default.BrightnessHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (brightness > 50) "Dim (25%)" else "Max (100%)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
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
                    contentDescription = "Min Brightness",
                    tint = TextMutedDark,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Slider(
                    value = brightness.toFloat(),
                    onValueChange = { onBrightnessChange(it.toInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("brightness_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = PulseAmber,
                        activeTrackColor = PulseAmber,
                        inactiveTrackColor = PulseCardBgElevated
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.BrightnessHigh,
                    contentDescription = "Max Brightness",
                    tint = PulseAmber,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Steppers Row (-10%, -5%, +5%, +10%)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VolumeStepChip(label = "-10%", onClick = { onStepBrightness(-10) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "-5%", onClick = { onStepBrightness(-5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+5%", onClick = { onStepBrightness(5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+10%", onClick = { onStepBrightness(10) }, modifier = Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Preset percentages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to "Off",
                    25 to "25%",
                    50 to "50%",
                    75 to "75%",
                    100 to "100%"
                ).forEach { (targetVal, label) ->
                    val isSelected = brightness == targetVal
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .clickable { onBrightnessChange(targetVal) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isSelected) PulseAmber else TextMutedDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
            }
        }
    }
}
