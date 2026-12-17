package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val DELAY_PRESETS = listOf(0, 5, 10, 30, 60)

@Composable
internal fun QuickTilesSettingsSection(
    requireUnlock: Boolean,
    shutdownDelaySeconds: Int,
    restartDelaySeconds: Int,
    onSetQuickTilesRequireUnlock: (Boolean) -> Unit,
    onSetQuickTilesShutdownDelay: (Int) -> Unit,
    onSetQuickTilesRestartDelay: (Int) -> Unit
) {
    SectionHeaderLabel(
        title = stringResource(R.string.qs_section_title),
        icon = Icons.Default.Tune
    )

    SettingsCard(modifier = Modifier.testTag("quick_settings_tiles_card")) {
        GranularToggleRow(
            title = stringResource(R.string.qs_require_unlock_title),
            subtitle = if (requireUnlock) {
                stringResource(R.string.qs_require_unlock_on)
            } else {
                stringResource(R.string.qs_require_unlock_off)
            },
            isChecked = requireUnlock,
            onToggle = onSetQuickTilesRequireUnlock,
            icon = Icons.Default.Lock,
            iconSize = 16.dp,
            titleBold = true,
            verticalSpacing = 4.dp,
            switchTestTag = "qs_require_unlock_switch"
        )

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        TileDelayControl(
            title = stringResource(R.string.qs_shutdown_delay_title),
            subtitle = stringResource(R.string.qs_shutdown_delay_subtitle),
            fineTuneLabel = stringResource(R.string.qs_shutdown_fine_tune),
            currentSeconds = shutdownDelaySeconds,
            accentColor = PulseRose,
            decreaseDesc = stringResource(R.string.qs_decrease_shutdown_cd),
            increaseDesc = stringResource(R.string.qs_increase_shutdown_cd),
            testTagPrefix = "qs_shutdown_delay",
            onChangeSeconds = onSetQuickTilesShutdownDelay
        )

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        TileDelayControl(
            title = stringResource(R.string.qs_restart_delay_title),
            subtitle = stringResource(R.string.qs_restart_delay_subtitle),
            fineTuneLabel = stringResource(R.string.qs_restart_fine_tune),
            currentSeconds = restartDelaySeconds,
            accentColor = PulseAmber,
            decreaseDesc = stringResource(R.string.qs_decrease_restart_cd),
            increaseDesc = stringResource(R.string.qs_increase_restart_cd),
            testTagPrefix = "qs_restart_delay",
            onChangeSeconds = onSetQuickTilesRestartDelay
        )
    }
}

@Composable
private fun TileDelayControl(
    title: String,
    subtitle: String,
    fineTuneLabel: String,
    currentSeconds: Int,
    accentColor: Color,
    decreaseDesc: String,
    increaseDesc: String,
    testTagPrefix: String,
    onChangeSeconds: (Int) -> Unit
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
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
            )
        }
        Text(
            text = if (currentSeconds > 0) {
                stringResource(R.string.common_seconds_short, currentSeconds)
            } else {
                stringResource(R.string.qs_immediate_zero)
            },
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.labelSmall.copy(
                color = accentColor,
                fontWeight = FontWeight.Bold
            )
        )
    }

    SettingsSecondsPresetChipsRow(
        presets = DELAY_PRESETS,
        selectedSeconds = currentSeconds,
        accentColor = accentColor,
        onSelectSeconds = onChangeSeconds,
        testTagPrefix = testTagPrefix
    )

    SettingsFineTuneStepperRow(
        label = fineTuneLabel,
        currentSeconds = currentSeconds,
        stepSeconds = 5,
        minSeconds = 0,
        maxSeconds = 300,
        decreaseDescription = decreaseDesc,
        increaseDescription = increaseDesc,
        onChangeSeconds = onChangeSeconds
    )
}
