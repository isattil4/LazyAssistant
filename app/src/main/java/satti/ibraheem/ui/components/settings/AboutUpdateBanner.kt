package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.AppUpdateInfo
import satti.ibraheem.network.CompanionUpdateInfo
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppToast

internal fun buildDiagnosticsSummary(
    profile: PcProfile?,
    companionServerVersion: String?,
    companionApiVersion: Int?,
    isCompanionOnline: Boolean,
    isVlcOnline: Boolean,
    appUpdateAvailable: AppUpdateInfo?,
    companionUpdateAvailable: CompanionUpdateInfo?
): String {
    val serverVer = companionServerVersion?.trim()?.takeIf { it.isNotEmpty() }
    val pcLine = when {
        isCompanionOnline && serverVer != null -> "v$serverVer"
        isCompanionOnline -> "Connected (version unknown)"
        else -> "Not connected"
    }
    return buildString {
        appendLine("Lazy Assistant Diagnostics")
        appendLine("App Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
        appendLine("Target PC: ${profile?.let { "${it.name} (${it.host}:${it.agentPort})" } ?: "None"}")
        appendLine("PC Companion: $pcLine")
        companionApiVersion?.let { appendLine("API Version: v$it") }
        appendLine("VLC Status: ${if (isVlcOnline) "Connected" else "Offline"}")
        appUpdateAvailable?.let { upd ->
            appendLine("App Update Available: v${upd.versionName} (${upd.channel})")
        }
        companionUpdateAvailable?.let { upd ->
            appendLine("PC Update Available: v${upd.version} (${upd.channel})")
        }
    }.trim()
}

@Composable
internal fun ReleaseUpdateBanner(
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
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
