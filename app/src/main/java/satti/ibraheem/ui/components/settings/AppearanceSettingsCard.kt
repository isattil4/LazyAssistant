package satti.ibraheem.ui.components.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.AppThemeMode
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
    SectionHeaderLabel(title = "APPEARANCE & THEME", icon = Icons.Default.Palette)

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
                    text = "AMOLED Dark Mode",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = if (isDarkTheme) {
                        "Pure black (#000000) surfaces for OLED battery savings"
                    } else {
                        "Applies pure black (#000000) whenever dark mode is active"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.isAmoledDark,
                onCheckedChange = onSetAmoledDark,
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
                        text = "Dynamic Color (Material You)",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                }
                Text(
                    text = if (supportsDynamicColor) {
                        "Adapt app accents and surfaces to your Android wallpaper palette"
                    } else {
                        "Requires Android 12 or higher"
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
            text = "THEME MODE PREFERENCE",
            style = MaterialTheme.typography.labelSmall.copy(
                color = PulseCyan,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppThemeMode.entries.forEach { mode ->
                val isSelected = state.themeMode == mode
                val (icon, label) = when (mode) {
                    AppThemeMode.SYSTEM -> Icons.Default.BrightnessAuto to "Auto"
                    AppThemeMode.LIGHT -> Icons.Default.LightMode to "Light"
                    AppThemeMode.DARK -> Icons.Default.DarkMode to "Dark"
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) PulseCyan.copy(alpha = 0.2f) else PulseCardBg)
                        .border(
                            1.dp,
                            if (isSelected) PulseCyan else PulseBorder,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onSetThemeMode(mode) }
                        .heightIn(min = 48.dp)
                        .padding(vertical = 10.dp, horizontal = 4.dp)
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
                        text = "Lock to Portrait Mode",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                }
                Text(
                    text = if (state.isPortraitLocked) {
                        "Orientation is locked to portrait mode (auto-rotation disabled)"
                    } else {
                        "Lock display strictly to portrait orientation and prevent auto-rotation"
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
