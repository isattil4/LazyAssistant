package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.TextMutedDark

@Composable
fun VlcTimelineScrubber(
    vlc: VlcStatus,
    onSeekPosition: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var isUserScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }

    Column(modifier = modifier.fillMaxWidth()) {
        val currentFraction =
            if (isUserScrubbing) scrubPosition else vlc.positionPercent.coerceIn(0f, 1f)

        Slider(
            value = currentFraction,
            onValueChange = {
                isUserScrubbing = true
                scrubPosition = it
            },
            onValueChangeFinished = {
                isUserScrubbing = false
                onSeekPosition(scrubPosition)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vlc_timeline_scrubber"),
            colors = SliderDefaults.colors(
                thumbColor = PulseAmber,
                activeTrackColor = PulseAmber,
                inactiveTrackColor = PulseCardBgElevated
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = vlc.formattedTime,
                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
            )
            Text(
                text = vlc.formattedLength,
                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
            )
        }
    }
}
