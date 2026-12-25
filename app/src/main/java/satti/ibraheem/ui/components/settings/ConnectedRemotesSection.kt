package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark

@Composable
internal fun ConnectedRemotesSection(
    connectedClients: List<ConnectedClient>,
    currentDeviceId: String,
    isAdmin: Boolean,
    onRefreshClients: () -> Unit,
    onRevokeClient: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.pairing_connected_remotes, connectedClients.size),
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            style = MaterialTheme.typography.labelSmall.copy(
                color = PulseCyan,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        )
        IconButton(
            onClick = onRefreshClients,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("refresh_connected_clients_button")
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = stringResource(R.string.pairing_refresh_clients_cd),
                tint = PulseCyan,
                modifier = Modifier.size(16.dp)
            )
        }
    }

    if (connectedClients.isEmpty()) {
        Text(
            text = stringResource(R.string.pairing_no_clients),
            style = MaterialTheme.typography.bodySmall.copy(
                color = TextMutedDark,
                fontStyle = FontStyle.Italic
            )
        )
    } else {
        val remoteFallback = stringResource(R.string.pairing_remote_client_fallback)
        val activeLabel = stringResource(R.string.pairing_client_status_active)
        val idleLabel = stringResource(R.string.pairing_client_status_idle)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            connectedClients.forEach { client ->
                ConnectedClientRow(
                    client = client,
                    isCurrentDevice = client.deviceId == currentDeviceId,
                    canRevoke = isAdmin && client.deviceId != currentDeviceId,
                    remoteFallback = remoteFallback,
                    activeLabel = activeLabel,
                    idleLabel = idleLabel,
                    onRevoke = { onRevokeClient(client.deviceId) }
                )
            }
        }
    }
}

@Composable
private fun ConnectedClientRow(
    client: ConnectedClient,
    isCurrentDevice: Boolean,
    canRevoke: Boolean,
    remoteFallback: String,
    activeLabel: String,
    idleLabel: String,
    onRevoke: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(PulseCardBg)
            .border(
                1.dp,
                if (isCurrentDevice) PulseCyan.copy(alpha = 0.4f) else PulseBorder,
                RoundedCornerShape(8.dp)
            )
            .padding(10.dp)
    ) {
        AdaptiveOverflowPair(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 6.dp,
            stackEndAligned = true,
            minPrimaryWidth = 120.dp
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = client.name.ifBlank { remoteFallback },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    if (isCurrentDevice) {
                        Text(
                            text = stringResource(R.string.pairing_you_suffix),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        )
                    }
                }
                Text(
                    text = stringResource(
                        R.string.pairing_client_meta,
                        client.ip,
                        client.role.uppercase(),
                        if (client.isActive) activeLabel else idleLabel
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = TextMutedDark,
                        fontSize = 10.sp
                    )
                )
            }

            if (canRevoke) {
                OutlinedButton(
                    onClick = onRevoke,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseRose),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pairing_revoke),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
