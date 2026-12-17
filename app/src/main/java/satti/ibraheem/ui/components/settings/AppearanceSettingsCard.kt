package satti.ibraheem.ui.components.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun AppearanceSettingsSection(
    themeMode: AppThemeMode,
    isAmoledDark: Boolean,
    isDynamicColor: Boolean,
    isPortraitLocked: Boolean,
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
        GranularToggleRow(
            title = stringResource(R.string.appearance_amoled_title),
            subtitle = if (isDarkTheme) {
                stringResource(R.string.appearance_amoled_desc_dark)
            } else {
                stringResource(R.string.appearance_amoled_desc_light)
            },
            isChecked = isAmoledDark,
            onToggle = onSetAmoledDark,
            titleBold = true,
            enabled = isDarkTheme,
            verticalSpacing = 4.dp,
            switchTestTag = "amoled_dark_mode_switch"
        )

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        GranularToggleRow(
            title = stringResource(R.string.appearance_dynamic_color_title),
            subtitle = if (supportsDynamicColor) {
                stringResource(R.string.appearance_dynamic_color_desc)
            } else {
                stringResource(R.string.appearance_dynamic_color_unsupported)
            },
            isChecked = isDynamicColor && supportsDynamicColor,
            onToggle = onSetDynamicColor,
            icon = Icons.Default.AutoAwesome,
            iconTint = if (isDynamicColor && supportsDynamicColor) PulseCyan else TextSecondaryDark,
            titleBold = true,
            enabled = supportsDynamicColor,
            verticalSpacing = 4.dp,
            switchTestTag = "dynamic_color_switch"
        )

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
                val isSelected = themeMode == mode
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

        GranularToggleRow(
            title = stringResource(R.string.appearance_portrait_title),
            subtitle = if (isPortraitLocked) {
                stringResource(R.string.appearance_portrait_desc_on)
            } else {
                stringResource(R.string.appearance_portrait_desc_off)
            },
            isChecked = isPortraitLocked,
            onToggle = onSetPortraitLocked,
            icon = Icons.Default.ScreenLockPortrait,
            titleBold = true,
            verticalSpacing = 4.dp,
            switchTestTag = "portrait_mode_lock_switch"
        )
    }
}
