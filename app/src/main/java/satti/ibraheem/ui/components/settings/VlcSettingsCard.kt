package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

private val VLC_SEEK_INTERVAL_PRESETS = listOf(5, 10, 15, 30, 60)

@Composable
internal fun VlcSettingsSection(
    state: LazyAssUiState,
    onSetVlcSeekSeconds: (Int) -> Unit
) {
    SectionHeaderLabel(
        title = stringResource(R.string.vlc_settings_title),
        icon = Icons.Default.OndemandVideo
    )

    SettingsCard(
        modifier = Modifier.testTag("vlc_settings_card"),
        verticalSpacing = 10.dp
    ) {
        AdaptiveOverflowPair(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 4.dp,
            stackEndAligned = true,
            minPrimaryWidth = 140.dp
        ) {
            Column {
                Text(
                    text = stringResource(R.string.vlc_settings_seek_title),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = stringResource(R.string.vlc_settings_seek_desc),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Text(
                text = stringResource(R.string.vlc_settings_seek_badge, state.vlcSeekSeconds),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseAmber,
                    fontWeight = FontWeight.Bold
                )
            )
        }

        SettingsSecondsPresetChipsRow(
            presets = VLC_SEEK_INTERVAL_PRESETS,
            selectedSeconds = state.vlcSeekSeconds,
            accentColor = PulseAmber,
            onSelectSeconds = onSetVlcSeekSeconds,
            testTagPrefix = "vlc_seek"
        )

        SettingsFineTuneStepperRow(
            label = stringResource(R.string.vlc_settings_custom_seek),
            currentSeconds = state.vlcSeekSeconds,
            stepSeconds = 5,
            minSeconds = 1,
            maxSeconds = 300,
            decreaseDescription = stringResource(R.string.vlc_settings_decrease_seek_cd),
            increaseDescription = stringResource(R.string.vlc_settings_increase_seek_cd),
            onChangeSeconds = onSetVlcSeekSeconds
        )
    }
}
