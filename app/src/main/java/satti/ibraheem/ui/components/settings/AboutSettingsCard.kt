package satti.ibraheem.ui.components.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.BuildConfig
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppToast
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun AboutSettingsSection(state: LazyAssUiState) {
    val context = LocalContext.current
    SectionHeaderLabel(title = "ABOUT", icon = Icons.Default.Info)

    SettingsCard(modifier = Modifier.testTag("about_settings_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Lazy Assistant",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = "Local Wi-Fi PC & VLC remote companion",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(PulseCyan.copy(alpha = 0.14f))
                    .border(1.dp, PulseCyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = Modifier.testTag("about_app_version_badge")
                )
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "App Version",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    fontWeight = FontWeight.Medium
                )
            )
            Text(
                text = "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextMutedDark,
                    fontWeight = FontWeight.SemiBold
                ),
                modifier = Modifier.testTag("about_app_version_value")
            )
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        val serverVer = state.companionServerVersion?.trim()?.takeIf { it.isNotEmpty() }
        val isVersionMismatch = state.isCompanionOnline &&
            serverVer != null &&
            !serverVer.equals(BuildConfig.VERSION_NAME, ignoreCase = true)

        val companionLabel = when {
            state.isCompanionOnline && serverVer != null -> buildString {
                append("v$serverVer")
                if (state.isSimulatedMode) append(" [Demo]")
            }
            state.isCompanionOnline -> "Connected (version unknown)"
            else -> "Not connected"
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PC Companion",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    fontWeight = FontWeight.Medium
                )
            )
            Text(
                text = companionLabel,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = when {
                        isVersionMismatch -> PulseAmber
                        state.isCompanionOnline && serverVer != null -> PulseCyan
                        else -> TextMutedDark
                    },
                    fontWeight = FontWeight.SemiBold
                ),
                modifier = Modifier.testTag("about_companion_version_value")
            )
        }

        val availableUpdate = if (state.isCompanionOnline) state.companionUpdateAvailable else null
        if (availableUpdate != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PulseEmerald.copy(alpha = 0.1f))
                    .border(0.8.dp, PulseEmerald.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("about_companion_update_banner"),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SystemUpdateAlt,
                    contentDescription = null,
                    tint = PulseEmerald,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(15.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "PC Update Available: v${availableUpdate.version} (${availableUpdate.channel})",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseEmerald,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    if (availableUpdate.releaseNotes.isNotBlank()) {
                        Text(
                            text = availableUpdate.releaseNotes.trim(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = TextSecondaryDark,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (availableUpdate.minAndroidVersionCode != null &&
                        availableUpdate.minAndroidVersionCode > BuildConfig.VERSION_CODE
                    ) {
                        Text(
                            text = "Requires Android app build ${availableUpdate.minAndroidVersionCode}+",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseAmber,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp
                            )
                        )
                    }
                }
            }
        }

        if (isVersionMismatch) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PulseCardBgElevated)
                    .border(0.8.dp, PulseAmber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .testTag("about_version_mismatch_hint"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = PulseAmber,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Version mismatch: PC companion is v$serverVer while app is v${BuildConfig.VERSION_NAME}. Update both sides for full feature parity.",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseAmber,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                )
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        OutlinedButton(
            onClick = {
                val summary = buildDiagnosticsSummary(state)
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Lazy Assistant Diagnostics", summary))
                    AppToast.show(context, "Version & diagnostics copied", isError = false)
                } else {
                    AppToast.show(context, "Clipboard unavailable", isError = true)
                }
            },
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("about_copy_diagnostics_button")
        ) {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = null,
                tint = PulseCyan,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Copy Version & Diagnostics",
                style = MaterialTheme.typography.labelMedium.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }
    }
}

internal fun buildDiagnosticsSummary(state: LazyAssUiState): String {
    val profile = state.effectiveProfile
    val serverVer = state.companionServerVersion?.trim()?.takeIf { it.isNotEmpty() }
    val pcLine = when {
        state.isCompanionOnline && serverVer != null -> "v$serverVer"
        state.isCompanionOnline -> "Connected (version unknown)"
        else -> "Not connected"
    }
    return buildString {
        appendLine("Lazy Assistant Diagnostics")
        appendLine("App Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
        appendLine("Target PC: ${profile?.let { "${it.name} (${it.host}:${it.agentPort})" } ?: "None"}")
        appendLine("PC Companion: $pcLine")
        state.companionApiVersion?.let { appendLine("API Version: v$it") }
        appendLine("VLC Status: ${if (state.isVlcOnline) "Connected" else "Offline"}")
        state.companionUpdateAvailable?.let { upd ->
            appendLine("PC Update Available: v${upd.version} (${upd.channel})")
        }
    }.trim()
}
