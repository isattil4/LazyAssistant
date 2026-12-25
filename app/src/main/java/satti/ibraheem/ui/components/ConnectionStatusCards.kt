package satti.ibraheem.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.PulseSurfaceHighlight
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.ui.theme.withMonoNumerals

@Composable
internal fun ServiceStatusRow(
    name: String,
    endpoint: String,
    isOnline: Boolean,
    latencyMs: Long?,
    icon: ImageVector,
    showLatency: Boolean = true,
    badgeTestTag: String? = null
) {
    val accent = if (isOnline) PulseEmerald else PulseRose
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseSurfaceHighlight, PulseBorder)))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(end = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = endpoint,
                        style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(color = TextMutedDark),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .let { base -> if (badgeTestTag != null) base.testTag(badgeTestTag) else base }
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.18f))
                    .border(
                        0.8.dp,
                        accent.copy(alpha = 0.4f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = when {
                        !isOnline -> stringResource(R.string.common_offline)
                        showLatency -> stringResource(R.string.conn_latency_ms, latencyMs ?: 8)
                        else -> stringResource(R.string.conn_online)
                    },
                    style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(
                        color = accent,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
internal fun ApiSecurityCard(
    isHttps: Boolean,
    isAuth: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.horizontalGradient(
                if (isHttps) listOf(PulseCyan.copy(alpha = 0.5f), PulseBorder)
                else listOf(PulseBorder, PulseBorder)
            )
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isAuth || isHttps) PulseEmerald.copy(alpha = 0.2f)
                                else PulseBorder.copy(alpha = 0.4f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = if (isAuth || isHttps) PulseEmerald else TextMutedDark,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.conn_api_security_title),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isHttps || isAuth) PulseCyan.copy(alpha = 0.2f)
                            else PulseEmerald.copy(alpha = 0.15f)
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = stringResource(
                            when {
                                isHttps -> R.string.conn_tier_https
                                isAuth -> R.string.conn_tier_token
                                else -> R.string.conn_tier_open
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (isHttps || isAuth) PulseCyan else PulseEmerald,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            val securityTierDetail = stringResource(
                if (isAuth) R.string.conn_tier_details_auth else R.string.conn_tier_details_open
            )
            val certTrustDetail = stringResource(
                if (isHttps) R.string.conn_cert_details_tls else R.string.conn_cert_details_plain
            )
            val transportDetail = stringResource(
                if (isHttps) R.string.conn_transport_https else R.string.conn_transport_http
            )
            Text(
                text = securityTierDetail + certTrustDetail + transportDetail,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            )
        }
    }
}

@Composable
internal fun ConnectionChecklistCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(PulseCardBgElevated)
            .padding(10.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = PulseAmber,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    stringResource(R.string.conn_checklist_title),
                    color = PulseAmber,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                Text(
                    stringResource(R.string.conn_checklist_1),
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                )
                Text(
                    stringResource(R.string.conn_checklist_2),
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                )
                Text(
                    stringResource(R.string.conn_checklist_3),
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                )
            }
        }
    }
}
