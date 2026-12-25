package satti.ibraheem.ui.components.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.BuildConfig
import satti.ibraheem.R
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.AppUpdateInfo
import satti.ibraheem.network.CompanionUpdateInfo
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppToast
import satti.ibraheem.util.ReleaseUrlResolver

@Composable
internal fun AboutSettingsSection(
    effectiveProfile: PcProfile?,
    isSimulatedMode: Boolean,
    isCompanionOnline: Boolean,
    isVlcOnline: Boolean,
    companionServerVersion: String?,
    companionApiVersion: Int?,
    companionUpdateAvailable: CompanionUpdateInfo?,
    isCheckingCompanionUpdate: Boolean,
    lastCompanionUpdateCheckStatus: String?,
    appUpdateAvailable: AppUpdateInfo?,
    isCheckingAppUpdate: Boolean,
    lastAppUpdateCheckStatus: String?,
    lastAppUpdateCheckMs: Long,
    deviceRole: String,
    onCheckCompanionUpdate: () -> Unit = {},
    onCheckAppUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    SectionHeaderLabel(title = stringResource(R.string.about_section_title), icon = Icons.Default.Info)

    SettingsCard(modifier = Modifier.testTag("about_settings_card")) {
        AdaptiveOverflowPair(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 12.dp,
            verticalSpacing = 6.dp,
            stackEndAligned = true,
            minPrimaryWidth = 140.dp
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = Modifier.testTag("about_app_version_badge")
                )
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        AdaptiveOverflowPair(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 4.dp,
            stackEndAligned = true,
            minPrimaryWidth = 100.dp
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
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextMutedDark,
                    fontWeight = FontWeight.SemiBold
                ),
                modifier = Modifier.testTag("about_app_version_value")
            )
        }

        if (appUpdateAvailable != null) {
            ReleaseUpdateBanner(
                title = stringResource(
                    R.string.about_app_update_available,
                    appUpdateAvailable.versionName,
                    appUpdateAvailable.channel
                ),
                releaseNotes = appUpdateAvailable.releaseNotes,
                releaseUrl = ReleaseUrlResolver.resolveApkDownloadUrl(
                    rawUrl = appUpdateAvailable.url,
                    versionName = appUpdateAvailable.versionName,
                    allowHttp = false,
                    fallbackToDefaultWhenBlank = true
                ),
                bannerTestTag = "about_app_update_banner",
                buttonTestTag = "about_app_view_release_button"
            )
        }

        OutlinedButton(
            onClick = onCheckAppUpdate,
            enabled = !isCheckingAppUpdate,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("about_check_app_update_button")
        ) {
            if (isCheckingAppUpdate) {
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
                text = if (isCheckingAppUpdate) {
                    stringResource(R.string.about_checking_app_updates)
                } else {
                    stringResource(R.string.about_check_app_update)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }

        if (!lastAppUpdateCheckStatus.isNullOrBlank()) {
            Text(
                text = lastAppUpdateCheckStatus,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                ),
                modifier = Modifier.testTag("about_check_app_update_status")
            )
        } else if (lastAppUpdateCheckMs > 0L) {
            val relativeTime = DateUtils.getRelativeTimeSpanString(
                lastAppUpdateCheckMs,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            ).toString()
            Text(
                text = stringResource(R.string.about_app_last_checked, relativeTime),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                ),
                modifier = Modifier.testTag("about_check_app_update_status")
            )
        } else {
            Text(
                text = stringResource(R.string.about_check_app_update_hint),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextMutedDark,
                    fontSize = 11.sp
                ),
                modifier = Modifier.testTag("about_check_app_update_hint")
            )
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        val serverVer = companionServerVersion?.trim()?.takeIf { it.isNotEmpty() }
        val isVersionMismatch = isCompanionOnline &&
            serverVer != null &&
            !serverVer.equals(BuildConfig.VERSION_NAME, ignoreCase = true)

        val companionLabel = when {
            isCompanionOnline && serverVer != null -> {
                if (isSimulatedMode) {
                    stringResource(R.string.about_companion_version_demo, serverVer)
                } else {
                    stringResource(R.string.about_version_badge, serverVer)
                }
            }
            isCompanionOnline -> stringResource(R.string.about_companion_connected_unknown)
            else -> stringResource(R.string.about_companion_not_connected)
        }

        AdaptiveOverflowPair(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 4.dp,
            stackEndAligned = true,
            minPrimaryWidth = 110.dp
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
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = when {
                        isVersionMismatch -> PulseAmber
                        isCompanionOnline && serverVer != null -> PulseCyan
                        else -> TextMutedDark
                    },
                    fontWeight = FontWeight.SemiBold
                ),
                modifier = Modifier.testTag("about_companion_version_value")
            )
        }

        val availableUpdate = if (isCompanionOnline) companionUpdateAvailable else null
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
                releaseUrl = ReleaseUrlResolver.resolveApkDownloadUrl(
                    rawUrl = availableUpdate.url,
                    versionName = availableUpdate.version,
                    allowHttp = true,
                    fallbackToDefaultWhenBlank = false
                ),
                bannerTestTag = "about_companion_update_banner",
                buttonTestTag = "about_view_release_button"
            )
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

        val isAdmin = deviceRole.equals("admin", ignoreCase = true)
        val canCheckUpdate = !isCheckingCompanionUpdate &&
            isAdmin &&
            (isSimulatedMode || isCompanionOnline)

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
            if (isCheckingCompanionUpdate) {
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
                text = if (isCheckingCompanionUpdate) {
                    stringResource(R.string.about_checking_updates)
                } else {
                    stringResource(R.string.about_check_pc_update)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = if (canCheckUpdate) TextPrimaryDark else TextMutedDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }

        if (!lastCompanionUpdateCheckStatus.isNullOrBlank()) {
            Text(
                text = lastCompanionUpdateCheckStatus,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                ),
                modifier = Modifier.testTag("about_check_update_status")
            )
        } else if (!isAdmin || (!isSimulatedMode && !isCompanionOnline)) {
            Text(
                text = if (!isSimulatedMode && !isCompanionOnline) {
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

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        val diagnosticsLabel = stringResource(R.string.about_diagnostics_label)
        val diagnosticsCopiedMsg = stringResource(R.string.about_diagnostics_copied)
        val clipboardUnavailableMsg = stringResource(R.string.about_clipboard_unavailable)

        OutlinedButton(
            onClick = {
                val summary = buildDiagnosticsSummary(
                    profile = effectiveProfile,
                    companionServerVersion = companionServerVersion,
                    companionApiVersion = companionApiVersion,
                    isCompanionOnline = isCompanionOnline,
                    isVlcOnline = isVlcOnline,
                    appUpdateAvailable = appUpdateAvailable,
                    companionUpdateAvailable = companionUpdateAvailable
                )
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }
    }
}
