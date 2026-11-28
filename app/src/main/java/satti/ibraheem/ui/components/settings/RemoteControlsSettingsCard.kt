package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun RemoteControlsSettingsSection(
    state: LazyAssUiState,
    onSetVolumeKeysControlRemote: (Boolean) -> Unit
) {
    SectionHeaderLabel(
        title = stringResource(R.string.controls_hw_volume_section_title),
        icon = Icons.AutoMirrored.Filled.VolumeUp
    )

    SettingsCard(
        modifier = Modifier.testTag("hardware_keys_settings_card"),
        verticalSpacing = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = state.volumeKeysControlRemote,
                    role = Role.Switch,
                    onValueChange = onSetVolumeKeysControlRemote
                )
                .testTag("volume_keys_control_toggle"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.controls_hw_volume_title),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = stringResource(R.string.controls_hw_volume_desc),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.volumeKeysControlRemote,
                onCheckedChange = null,
                colors = settingsSwitchColors()
            )
        }
    }
}
