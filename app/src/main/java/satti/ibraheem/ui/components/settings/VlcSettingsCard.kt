package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun VlcSettingsSection(
    state: LazyAssUiState,
    onSetVlcSeekSeconds: (Int) -> Unit
) {
    SectionHeaderLabel(title = "VLC PLAYBACK CONTROLS", icon = Icons.Default.OndemandVideo)

    SettingsCard(
        modifier = Modifier.testTag("vlc_settings_card"),
        verticalSpacing = 10.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Rewind / Fast-Forward Step",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = "Time skipped when tapping rewind or forward buttons in VLC remote",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Text(
                text = "±${state.vlcSeekSeconds}s",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseAmber,
                    fontWeight = FontWeight.Bold
                )
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(5, 10, 15, 30, 60).forEach { seconds ->
                val isSelected = state.vlcSeekSeconds == seconds
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBg)
                        .clickable { onSetVlcSeekSeconds(seconds) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${seconds}s",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (isSelected) PulseAmber else TextMutedDark,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp
                        )
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Custom Seek Interval",
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onSetVlcSeekSeconds((state.vlcSeekSeconds - 5).coerceAtLeast(1)) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease seek time", modifier = Modifier.size(12.dp))
                }
                Text(
                    text = "${state.vlcSeekSeconds}s",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = TextPrimaryDark,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                OutlinedButton(
                    onClick = { onSetVlcSeekSeconds((state.vlcSeekSeconds + 5).coerceAtMost(300)) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Increase seek time", modifier = Modifier.size(12.dp))
                }
            }
        }
    }
}
