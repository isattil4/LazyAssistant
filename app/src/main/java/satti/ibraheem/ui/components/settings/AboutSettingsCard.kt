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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.BuildConfig
import satti.ibraheem.R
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
internal fun AboutSettingsSection(
    state: LazyAssUiState,
    onCheckCompanionUpdate: () -> Unit = {},
    onCheckAppUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    SectionHeaderLabel(title = stringResource(R.string.about_section_title), icon = Icons.Default.Info)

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
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = stringResource(R.string.app_tagline),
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
                    text = stringResource(R.string.about_version_badge, BuildConfig.VERSION_NAME),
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
                text = stringResource(R.string.about_app_version_label),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    fontWeight = FontWeight.Medium
                )
            )
            Text(
                text = stringResource(
                    R.string.about_app_version_value,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE
                ),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextMutedDark,
                    fontWeight = FontWeight.SemiBold
                ),
                modifier = Modifier.testTag("about_app_version_value")
            )
        }

        val appUpdate = state.appUpdateAvailable
        if (appUpdate != null) {
            ReleaseUpdateBanner(
                title = stringResource(
                    R.string.about_app_update_available,
                    appUpdate.versionName,
                    appUpdate.channel
                ),
                releaseNotes = appUpdate.releaseNotes,
                releaseUrl = satti.ibraheem.util.ReleaseUrlResolver.resolveApkDownloadUrl(
                    rawUrl = appUpdate.url,
                    versionName = appUpdate.versionName,
                    allowHttp = false,
                    fallbackToDefaultWhenBlank = true
                ),
                bannerTestTag = "about_app_update_banner",
                buttonTestTag = "about_app_view_release_button"
            )
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        val serverVer = state.companionServerVersion?.trim()?.takeIf { it.isNotEmpty() }
        val isVersionMismatch = state.isCompanionOnline &&
            serverVer != null &&
            !serverVer.equals(BuildConfig.VERSION_NAME, ignoreCase = true)

        val companionLabel = when {
            state.isCompanionOnline && serverVer != null -> {
                if (state.isSimulatedMode) {
                    stringResource(R.string.about_companion_version_demo, serverVer)
                } else {
                    stringResource(R.string.about_version_badge, serverVer)
                }
            }
            state.isCompanionOnline -> stringResource(R.string.about_companion_connected_unknown)
            else -> stringResource(R.string.about_companion_not_connected)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.about_pc_companion_label),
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
            val minBuild = availableUpdate.minAndroidVersionCode
                ?.takeIf { it > BuildConfig.VERSION_CODE }
            ReleaseUpdateBanner(
                title = stringResource(
                    R.string.about_update_available,
                    availableUpdate.version,
                    availableUpdate.channel
                ),
                releaseNotes = availableUpdate.releaseNotes,
                warningText = minBuild?.let { stringResource(R.string.about_requires_android_build, it) },
                releaseUrl = satti.ibraheem.util.ReleaseUrlResolver.resolveApkDownloadUrl(
                    rawUrl = availableUpdate.url,
                    versionName = availableUpdate.version,
                    allowHttp = true,
                    fallbackToDefaultWhenBlank = false
                ),
                bannerTestTag = "about_companion_update_banner",
                buttonTestTag = "about_view_release_button"
            )
        }

        if (isVersionMismatch && serverVer != null) {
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
                    text = stringResource(
                        R.string.about_version_mismatch_hint,
                        serverVer,
                        BuildConfig.VERSION_NAME
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseAmber,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                )
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        val isAdmin = state.deviceRole.equals("admin", ignoreCase = true)
        val canCheckUpdate = !state.isCheckingCompanionUpdate &&
            (state.isSimulatedMode || (state.isCompanionOnline && isAdmin))

        OutlinedButton(
            onClick = onCheckCompanionUpdate,
            enabled = canCheckUpdate,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("about_check_update_button")
        ) {
            if (state.isCheckingCompanionUpdate) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = PulseCyan
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = if (canCheckUpdate) PulseCyan else TextMutedDark,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (state.isCheckingCompanionUpdate) {
                    stringResource(R.string.about_checking_updates)
                } else {
                    stringResource(R.string.about_check_pc_update)
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    color = if (canCheckUpdate) TextPrimaryDark else TextMutedDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }

        val statusNote = state.lastCompanionUpdateCheckStatus
        if (!statusNote.isNullOrBlank()) {
            Text(
                text = statusNote,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                ),
                modifier = Modifier.testTag("about_check_update_status")
            )
        } else if (!state.isSimulatedMode && (!state.isCompanionOnline || !isAdmin)) {
            Text(
                text = if (!state.isCompanionOnline) {
                    stringResource(R.string.about_check_update_connect_hint)
                } else {
                    stringResource(R.string.about_check_update_admin_hint)
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextMutedDark,
                    fontSize = 11.sp
                ),
                modifier = Modifier.testTag("about_check_update_hint")
            )
        }

        OutlinedButton(
            onClick = onCheckAppUpdate,
            enabled = !state.isCheckingAppUpdate,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("about_check_app_update_button")
        ) {
            if (state.isCheckingAppUpdate) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = PulseCyan
                )
            } else {
                Icon(
                    imageVector = Icons.Default.SystemUpdateAlt,
                    contentDescription = null,
                    tint = PulseCyan,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (state.isCheckingAppUpdate) {
                    stringResource(R.string.about_checking_app_updates)
                } else {
                    stringResource(R.string.about_check_app_update)
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }

        val appStatusNote = state.lastAppUpdateCheckStatus
        if (!appStatusNote.isNullOrBlank()) {
            Text(
                text = appStatusNote,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                ),
                modifier = Modifier.testTag("about_check_app_update_status")
            )
        }

        val diagnosticsLabel = stringResource(R.string.about_diagnostics_label)
        val diagnosticsCopiedMsg = stringResource(R.string.about_diagnostics_copied)
        val clipboardUnavailableMsg = stringResource(R.string.about_clipboard_unavailable)

        OutlinedButton(
            onClick = {
                val summary = buildDiagnosticsSummary(state)
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText(diagnosticsLabel, summary))
                    AppToast.show(context, diagnosticsCopiedMsg, isError = false)
                } else {
                    AppToast.show(context, clipboardUnavailableMsg, isError = true)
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
                text = stringResource(R.string.about_copy_diagnostics),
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

@Composable
private fun ReleaseUpdateBanner(
    title: String,
    releaseNotes: String,
    releaseUrl: String?,
    bannerTestTag: String,
    buttonTestTag: String,
    warningText: String? = null
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openErrorMsg = stringResource(R.string.about_unable_open_release)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(PulseEmerald.copy(alpha = 0.1f))
            .border(0.8.dp, PulseEmerald.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(bannerTestTag),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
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
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseEmerald,
                        fontWeight = FontWeight.Bold
                    )
                )
                if (releaseNotes.isNotBlank()) {
                    Text(
                        text = releaseNotes.trim(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = TextSecondaryDark,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!warningText.isNullOrBlank()) {
                    Text(
                        text = warningText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseAmber,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp
                        )
                    )
                }
            }
        }
        if (releaseUrl != null) {
            TextButton(
                onClick = {
                    runCatching { uriHandler.openUri(releaseUrl) }.onFailure {
                        AppToast.show(context, openErrorMsg, isError = true)
                    }
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = 48.dp)
                    .testTag(buttonTestTag)
            ) {
                Text(
                    text = stringResource(R.string.about_view_release),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseEmerald,
                        fontWeight = FontWeight.Bold
                    )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = PulseEmerald,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
