package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val ASPECT_RATIO_PRESETS = listOf(
    "default" to "Default",
    "16:9" to "16:9",
    "4:3" to "4:3",
    "16:10" to "16:10",
    "221:100" to "2.21:1",
    "1:1" to "1:1"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VlcToolsSheet(
    show: Boolean,
    vlc: VlcStatus,
    onDismiss: () -> Unit,
    onStepAudioDelay: (Int) -> Unit,
    onResetAudioDelay: () -> Unit,
    onStepSubtitleDelay: (Int) -> Unit,
    onResetSubtitleDelay: () -> Unit,
    onSetAspectRatio: (String) -> Unit,
    onCycleAspectRatio: () -> Unit,
    onCycleCrop: () -> Unit
) {
    if (!show) return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PulseCardBg,
        contentColor = TextPrimaryDark,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    tint = PulseAmber,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "VLC AV & Sync Tools",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = "Fine-tune audio/subtitle sync delay, aspect ratio, and video crop",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Audio Sync Delay
            DelayControlSection(
                title = "AUDIO SYNC DELAY (MS)",
                icon = Icons.Default.GraphicEq,
                accent = PulseAmber,
                delayMs = vlc.audioDelayMs,
                valueTestTag = "vlc_audio_delay_value",
                buttonTagPrefix = "vlc_audio_delay",
                onStepDelay = onStepAudioDelay,
                onResetDelay = onResetAudioDelay
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = PulseBorder)
            Spacer(modifier = Modifier.height(16.dp))

            // Subtitle Sync Delay
            DelayControlSection(
                title = "SUBTITLE SYNC DELAY (MS)",
                icon = Icons.Default.Subtitles,
                accent = PulseCyan,
                delayMs = vlc.subtitleDelayMs,
                valueTestTag = "vlc_subtitle_delay_value",
                buttonTagPrefix = "vlc_subtitle_delay",
                onStepDelay = onStepSubtitleDelay,
                onResetDelay = onResetSubtitleDelay
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = PulseBorder)
            Spacer(modifier = Modifier.height(16.dp))

            // Aspect Ratio Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AspectRatio,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "ASPECT RATIO",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = PulseCyan,
                            letterSpacing = 1.sp
                        )
                    )
                }

                FilledTonalButton(
                    onClick = onCycleAspectRatio,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("vlc_aspect_ratio_cycle")
                ) {
                    Text(
                        text = "Cycle",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ASPECT_RATIO_PRESETS.forEach { (wireValue, label) ->
                    val isSelected = vlc.aspectRatio.equals(wireValue, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.16f) else PulseCardBgElevated)
                            .border(
                                1.dp,
                                if (isSelected) PulseCyan else PulseBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSetAspectRatio(wireValue) }
                            .testTag("vlc_aspect_ratio_${wireValue.replace(':', '_')}")
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = if (isSelected) PulseCyan else TextSecondaryDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = PulseBorder)
            Spacer(modifier = Modifier.height(16.dp))

            // Video Crop Toggle Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Crop,
                        contentDescription = null,
                        tint = PulseAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "VIDEO CROP",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = PulseAmber,
                            letterSpacing = 1.sp
                        )
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(PulseAmber.copy(alpha = 0.14f))
                        .border(1.dp, PulseAmber.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = vlc.cropRatio,
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = PulseAmber,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.testTag("vlc_crop_ratio_value")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FilledTonalButton(
                onClick = onCycleCrop,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = PulseAmber.copy(alpha = 0.18f),
                    contentColor = PulseAmber
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("vlc_crop_cycle_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Crop,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "Cycle Crop (${vlc.cropRatio})",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun DelayControlSection(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    delayMs: Int,
    valueTestTag: String,
    buttonTagPrefix: String,
    onStepDelay: (Int) -> Unit,
    onResetDelay: () -> Unit
) {
    val formattedDelay = when {
        delayMs > 0 -> "+$delayMs ms"
        else -> "$delayMs ms"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    letterSpacing = 1.sp
                )
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(accent.copy(alpha = 0.14f))
                .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = formattedDelay,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = accent,
                    fontWeight = FontWeight.Bold
                ),
                modifier = Modifier.testTag(valueTestTag)
            )
        }
    }

    Spacer(modifier = Modifier.height(10.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DelayStepButton(
            label = "-100",
            description = "Decrease delay by 100 milliseconds",
            onClick = { onStepDelay(-100) },
            modifier = Modifier
                .weight(1f)
                .testTag("${buttonTagPrefix}_minus_100")
        )
        DelayStepButton(
            label = "-50",
            description = "Decrease delay by 50 milliseconds",
            onClick = { onStepDelay(-50) },
            modifier = Modifier
                .weight(1f)
                .testTag("${buttonTagPrefix}_minus_50")
        )
        FilledTonalButton(
            onClick = onResetDelay,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (delayMs == 0) accent.copy(alpha = 0.18f) else PulseCardBgElevated,
                contentColor = if (delayMs == 0) accent else TextPrimaryDark
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "Reset delay to 0 milliseconds" }
                .testTag("${buttonTagPrefix}_reset")
        ) {
            Text(
                text = "0ms",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1
            )
        }
        DelayStepButton(
            label = "+50",
            description = "Increase delay by 50 milliseconds",
            onClick = { onStepDelay(50) },
            modifier = Modifier
                .weight(1f)
                .testTag("${buttonTagPrefix}_plus_50")
        )
        DelayStepButton(
            label = "+100",
            description = "Increase delay by 100 milliseconds",
            onClick = { onStepDelay(100) },
            modifier = Modifier
                .weight(1f)
                .testTag("${buttonTagPrefix}_plus_100")
        )
    }
}

@Composable
private fun DelayStepButton(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = description }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = TextPrimaryDark,
                fontWeight = FontWeight.SemiBold
            ),
            maxLines = 1
        )
    }
}
