package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import satti.ibraheem.R
import satti.ibraheem.model.LogLevel
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppLogger

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiagnosticsSettingsSection(
    isDebugMode: Boolean,
    logLevel: LogLevel,
    onToggleDebugMode: (Boolean) -> Unit,
    onSetLogLevel: (LogLevel) -> Unit,
    onViewLogs: () -> Unit
) {
    val logs by AppLogger.logs.collectAsStateWithLifecycle()
    val matchingLogCount = remember(logs, logLevel) {
        logs.count { it.level.priority >= logLevel.priority }
    }
    SectionHeaderLabel(
        title = stringResource(R.string.diagnostics_section_title),
        icon = Icons.Default.BugReport
    )

    SettingsCard(modifier = Modifier.testTag("diagnostics_settings_card")) {
        GranularToggleRow(
            title = stringResource(R.string.diagnostics_debug_title),
            subtitle = stringResource(
                if (isDebugMode) R.string.diagnostics_debug_on else R.string.diagnostics_debug_off
            ),
            isChecked = isDebugMode,
            onToggle = onToggleDebugMode,
            titleBold = true,
            verticalSpacing = 4.dp,
            switchTestTag = "debug_mode_switch"
        )

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.diagnostics_verbosity_header),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseCyan,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            )
            Text(
                text = stringResource(R.string.diagnostics_verbosity_desc),
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LogLevel.entries.forEach { level ->
                    val isSelected = logLevel == level
                    val chipColor = when (level) {
                        LogLevel.VERBOSE -> TextMutedDark
                        LogLevel.DEBUG -> PulseCyan
                        LogLevel.INFO -> PulseEmerald
                        LogLevel.WARN -> PulseAmber
                        LogLevel.ERROR -> PulseRose
                    }

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 54.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) chipColor.copy(alpha = 0.25f) else PulseCardBg)
                            .border(
                                1.dp,
                                if (isSelected) chipColor else PulseBorder,
                                RoundedCornerShape(8.dp)
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = { onSetLogLevel(level) }
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = level.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isSelected) chipColor else TextSecondaryDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        Button(
            onClick = onViewLogs,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("view_logs_button"),
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PulseCyan,
                contentColor = PulseOnCyan
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Icon(
                Icons.Default.History,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = PulseOnCyan
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.diagnostics_view_logs, matchingLogCount),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center
            )
        }
    }
}
