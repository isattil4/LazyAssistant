package satti.ibraheem.ui.components.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import satti.ibraheem.network.AppUpdateInfo
import satti.ibraheem.network.CompanionUpdateInfo
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppToast

@Composable
fun UpdateBannerCard(
    appUpdate: AppUpdateInfo?,
    companionUpdate: CompanionUpdateInfo?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (appUpdate == null && companionUpdate == null) return

    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openErrorMsg = stringResource(R.string.about_unable_open_release)

    val title = when {
        appUpdate != null && companionUpdate != null -> stringResource(
            R.string.dashboard_update_both_title,
            appUpdate.versionName,
            companionUpdate.version
        )
        appUpdate != null -> stringResource(R.string.dashboard_update_app_title, appUpdate.versionName)
        else -> stringResource(R.string.dashboard_update_pc_title, companionUpdate?.version.orEmpty())
    }

    val notes = (appUpdate?.releaseNotes?.takeIf { it.isNotBlank() }
        ?: companionUpdate?.releaseNotes?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.dashboard_update_default_notes))

    val targetUrl = satti.ibraheem.util.ReleaseUrlResolver.resolveApkDownloadUrl(
        rawUrl = appUpdate?.url?.takeIf { it.isNotBlank() } ?: companionUpdate?.url,
        versionName = appUpdate?.versionName?.takeIf { it.isNotBlank() } ?: companionUpdate?.version,
        allowHttp = appUpdate == null,
        fallbackToDefaultWhenBlank = true
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_update_banner_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = PulseEmerald.copy(alpha = 0.12f)),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(listOf(PulseEmerald, PulseCyan))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(PulseEmerald.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdateAlt,
                            contentDescription = null,
                            tint = PulseEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = PulseEmerald,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_update_banner_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.dashboard_update_dismiss_cd),
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = notes,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextPrimaryDark.copy(alpha = 0.9f),
                    lineHeight = 17.sp
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp)
            )

            val minBuild = companionUpdate?.minAndroidVersionCode
            if (minBuild != null && minBuild > BuildConfig.VERSION_CODE) {
                Text(
                    text = stringResource(R.string.about_requires_android_build, minBuild),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseAmber,
                        fontWeight = FontWeight.SemiBold
                    ),
                    modifier = Modifier.padding(end = 8.dp)
                )
            }

            if (targetUrl != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalButton(
                        onClick = {
                            runCatching { uriHandler.openUri(targetUrl) }.onFailure {
                                AppToast.show(context, openErrorMsg, isError = true)
                            }
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = PulseEmerald.copy(alpha = 0.22f),
                            contentColor = PulseEmerald
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("dashboard_update_view_release_button")
                    ) {
                        Text(
                            text = stringResource(R.string.about_view_release),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}
