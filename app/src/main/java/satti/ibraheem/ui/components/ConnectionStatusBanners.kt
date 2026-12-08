package satti.ibraheem.ui.components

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.network.CompanionUpdateInfo
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.OverallConnectionStatus

private val BannerShape10 = RoundedCornerShape(10.dp)
private val BannerShape8 = RoundedCornerShape(8.dp)

private data class OverallStatusBannerInfo(
    val background: Color,
    val border: Color,
    val title: String,
    val subtitle: String
)

@Composable
internal fun ConnectionOverallStatusBanner(
    overallStatus: OverallConnectionStatus,
    isCompanionOnline: Boolean,
    targetHost: String
) {
    val banner = when (overallStatus) {
        OverallConnectionStatus.ONLINE -> OverallStatusBannerInfo(
            background = PulseEmerald.copy(alpha = 0.15f),
            border = PulseEmerald.copy(alpha = 0.4f),
            title = stringResource(R.string.conn_banner_all_title),
            subtitle = stringResource(R.string.conn_banner_all_sub)
        )

        OverallConnectionStatus.PARTIAL -> OverallStatusBannerInfo(
            background = PulseAmber.copy(alpha = 0.15f),
            border = PulseAmber.copy(alpha = 0.4f),
            title = stringResource(R.string.conn_banner_partial_title),
            subtitle = stringResource(
                if (isCompanionOnline) R.string.conn_banner_partial_companion else R.string.conn_banner_partial_vlc
            )
        )

        OverallConnectionStatus.OFFLINE -> OverallStatusBannerInfo(
            background = PulseRose.copy(alpha = 0.15f),
            border = PulseRose.copy(alpha = 0.4f),
            title = stringResource(R.string.conn_banner_offline_title),
            subtitle = stringResource(R.string.conn_banner_offline_sub, targetHost)
        )

        OverallConnectionStatus.SIMULATED -> OverallStatusBannerInfo(
            background = PulseCyan.copy(alpha = 0.15f),
            border = PulseCyan.copy(alpha = 0.4f),
            title = stringResource(R.string.conn_banner_sim_title),
            subtitle = stringResource(R.string.conn_banner_sim_sub)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(BannerShape10)
            .background(banner.background)
            .border(1.dp, banner.border, BannerShape10)
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(banner.border)
            )
            Column {
                Text(
                    text = banner.title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = banner.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
        }
    }
}

@Composable
internal fun ConnectionModeMismatchCard(
    warningMessage: String,
    onRetrustCert: () -> Unit
) {
    val rose = PulseRose
    val amber = PulseAmber
    val mismatchBorderBrush = remember(rose, amber) {
        Brush.horizontalGradient(listOf(rose, amber))
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dialog_mode_mismatch_warning"),
        shape = BannerShape10,
        colors = CardDefaults.cardColors(containerColor = rose.copy(alpha = 0.15f)),
        border = CardDefaults.outlinedCardBorder().copy(brush = mismatchBorderBrush)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = PulseRose,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.conn_security_rejection_title),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseRose,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                )
                Text(
                    text = warningMessage,
                    style = MaterialTheme.typography.bodySmall.copy(color = TextPrimaryDark)
                )
                if (warningMessage.contains("TLS certificate changed", ignoreCase = true)) {
                    OutlinedButton(
                        onClick = onRetrustCert,
                        shape = BannerShape8,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseAmber),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("retrust_tls_cert_button")
                    ) {
                        Text(
                            text = stringResource(R.string.conn_retrust_cert),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CompanionUpdateNoticeBox(update: CompanionUpdateInfo) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(BannerShape8)
            .background(PulseEmerald.copy(alpha = 0.12f))
            .border(0.8.dp, PulseEmerald.copy(alpha = 0.45f), BannerShape8)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("connection_dialog_update_notice")
    ) {
        Text(
            text = stringResource(
                R.string.conn_companion_update_notice,
                update.version,
                update.channel
            ),
            style = MaterialTheme.typography.labelSmall.copy(
                color = PulseEmerald,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 15.sp
            )
        )
    }
}
