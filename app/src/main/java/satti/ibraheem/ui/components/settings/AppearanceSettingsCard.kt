package satti.ibraheem.ui.components.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.ui.components.AdaptiveChipGrid
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun AppearanceSettingsSection(
    state: LazyAssUiState,
    isDarkTheme: Boolean,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetAmoledDark: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit = {},
    onSetPortraitLocked: (Boolean) -> Unit
) {
    SectionHeaderLabel(
        title = stringResource(R.string.appearance_section_title),
        icon = Icons.Default.Palette
    )

    SettingsCard(modifier = Modifier.testTag("theme_settings_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.appearance_amoled_title),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (isDarkTheme) TextPrimaryDark else TextMutedDark
                    )
                )
                Text(
                    text = if (isDarkTheme) {
                        stringResource(R.string.appearance_amoled_desc_dark)
                    } else {
                        stringResource(R.string.appearance_amoled_desc_light)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.isAmoledDark,
                onCheckedChange = onSetAmoledDark,
                enabled = isDarkTheme,
                colors = settingsSwitchColors(),
                modifier = Modifier.testTag("amoled_dark_mode_switch")
            )
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = if (state.isDynamicColor && supportsDynamicColor) PulseCyan else TextSecondaryDark,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.appearance_dynamic_color_title),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                }
                Text(
                    text = if (supportsDynamicColor) {
                        stringResource(R.string.appearance_dynamic_color_desc)
                    } else {
                        stringResource(R.string.appearance_dynamic_color_unsupported)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.isDynamicColor && supportsDynamicColor,
                onCheckedChange = onSetDynamicColor,
                enabled = supportsDynamicColor,
                colors = settingsSwitchColors(),
                modifier = Modifier.testTag("dynamic_color_switch")
            )
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        Text(
            text = stringResource(R.string.appearance_theme_mode_header),
            style = MaterialTheme.typography.labelSmall.copy(
                color = PulseCyan,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        )

        AdaptiveChipGrid(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp
        ) {
            AppThemeMode.entries.forEach { mode ->
                val isSelected = state.themeMode == mode
                val (icon, label) = when (mode) {
                    AppThemeMode.SYSTEM -> Icons.Default.BrightnessAuto to stringResource(R.string.appearance_theme_auto)
                    AppThemeMode.LIGHT -> Icons.Default.LightMode to stringResource(R.string.appearance_theme_light)
                    AppThemeMode.DARK -> Icons.Default.DarkMode to stringResource(R.string.appearance_theme_dark)
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) PulseCyan.copy(alpha = 0.2f) else PulseCardBg)
                        .border(
                            1.dp,
                            if (isSelected) PulseCyan else PulseBorder,
                            RoundedCornerShape(8.dp)
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSetThemeMode(mode) }
                        )
                        .heightIn(min = 48.dp)
                        .padding(vertical = 10.dp, horizontal = 6.dp)
                        .testTag("theme_mode_button_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isSelected) PulseCyan else TextSecondaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) PulseCyan else TextMutedDark
                            )
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ScreenLockPortrait,
                        contentDescription = null,
                        tint = if (state.isPortraitLocked) PulseCyan else TextSecondaryDark,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.appearance_portrait_title),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                }
                Text(
                    text = if (state.isPortraitLocked) {
                        stringResource(R.string.appearance_portrait_desc_on)
                    } else {
                        stringResource(R.string.appearance_portrait_desc_off)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.isPortraitLocked,
                onCheckedChange = onSetPortraitLocked,
                colors = settingsSwitchColors(),
                modifier = Modifier.testTag("portrait_mode_lock_switch")
            )
        }
    }
}
