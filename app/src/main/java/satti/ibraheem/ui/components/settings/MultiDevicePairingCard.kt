package satti.ibraheem.ui.components.settings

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun MultiDevicePairingSection(
    state: LazyAssUiState,
    onEditDeviceName: () -> Unit,
    onPairWithPin: (String) -> Unit,
    onShowQrShare: () -> Unit,
    onShowQrScan: () -> Unit,
    onRefreshClients: () -> Unit,
    onRevokeClient: (String) -> Unit
) {
    MultiDevicePairingSection(
        deviceName = state.deviceName,
        deviceId = state.deviceId,
        deviceRole = state.deviceRole,
        isGuestProfile = state.effectiveProfile?.isGuest == true,
        isSseConnected = state.isSseConnected,
        stateVersion = state.stateVersion,
        isSimulatedMode = state.isSimulatedMode,
        connectedClients = state.connectedClients,
        onEditDeviceName = onEditDeviceName,
        onPairWithPin = onPairWithPin,
        onShowQrShare = onShowQrShare,
        onShowQrScan = onShowQrScan,
        onRefreshClients = onRefreshClients,
        onRevokeClient = onRevokeClient
    )
}

@Composable
internal fun MultiDevicePairingSection(
    deviceName: String,
    deviceId: String,
    deviceRole: String,
    isGuestProfile: Boolean,
    isSseConnected: Boolean,
    stateVersion: Long,
    isSimulatedMode: Boolean,
    connectedClients: List<ConnectedClient>,
    onEditDeviceName: () -> Unit,
    onPairWithPin: (String) -> Unit,
    onShowQrShare: () -> Unit,
    onShowQrScan: () -> Unit,
    onRefreshClients: () -> Unit,
    onRevokeClient: (String) -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    val isAdmin = deviceRole.equals("admin", ignoreCase = true)

    SectionHeaderLabel(
        title = stringResource(R.string.pairing_section_title),
        icon = Icons.Default.Devices
    )

    SettingsCard(
        modifier = Modifier.testTag("multi_device_pairing_card"),
        verticalSpacing = 14.dp
    ) {
        AdaptiveOverflowPair(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 6.dp,
            stackEndAligned = true,
            minPrimaryWidth = 120.dp
        ) {
            Column {
                Text(
                    text = stringResource(R.string.pairing_this_device),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = stringResource(R.string.pairing_device_meta, deviceName, deviceId.take(8)),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isAdmin) PulseEmerald.copy(alpha = 0.2f) else PulseAmber.copy(alpha = 0.2f))
                    .border(
                        1.dp,
                        if (isAdmin) PulseEmerald else PulseAmber,
                        RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isAdmin) Icons.Default.Security else Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (isAdmin) PulseEmerald else PulseAmber,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = stringResource(if (isAdmin) R.string.common_admin_badge else R.string.common_guest_badge),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (isAdmin) PulseEmerald else PulseAmber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isSseConnected) PulseEmerald else PulseAmber)
            )
            Text(
                text = if (isSseConnected) {
                    stringResource(R.string.pairing_sse_connected, stateVersion)
                } else {
                    stringResource(R.string.pairing_sse_idle)
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = if (isSseConnected) PulseEmerald else TextSecondaryDark,
                    fontWeight = FontWeight.Medium
                )
            )
        }

        OutlinedButton(
            onClick = onEditDeviceName,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("edit_device_name_button"),
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp)
        ) {
            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.pairing_change_name),
                color = PulseCyan,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
            )
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        DevicePairingControls(
            pinInput = pinInput,
            onPinChange = { pinInput = it },
            isSimulatedMode = isSimulatedMode,
            isDeviceAdmin = isAdmin && !isGuestProfile,
            onPairWithPin = onPairWithPin,
            onClearPin = { pinInput = "" },
            onShowQrShare = onShowQrShare,
            onShowQrScan = onShowQrScan
        )

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        ConnectedRemotesSection(
            connectedClients = connectedClients,
            currentDeviceId = deviceId,
            isAdmin = isAdmin,
            onRefreshClients = onRefreshClients,
            onRevokeClient = onRevokeClient
        )
    }
}
