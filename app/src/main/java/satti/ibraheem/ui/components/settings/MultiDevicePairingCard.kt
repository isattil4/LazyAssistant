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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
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
    var pinInput by remember { mutableStateOf("") }

    SectionHeaderLabel(
        title = stringResource(R.string.pairing_section_title),
        icon = Icons.Default.Devices
    )

    SettingsCard(
        modifier = Modifier.testTag("multi_device_pairing_card"),
        verticalSpacing = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(R.string.pairing_this_device),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = stringResource(R.string.pairing_device_meta, state.deviceName, state.deviceId.take(8)),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }

            val isAdmin = state.deviceRole.equals("admin", ignoreCase = true)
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
                    .background(if (state.isSseConnected) PulseEmerald else PulseAmber)
            )
            Text(
                text = if (state.isSseConnected) {
                    stringResource(R.string.pairing_sse_connected, state.stateVersion)
                } else {
                    stringResource(R.string.pairing_sse_idle)
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = if (state.isSseConnected) PulseEmerald else TextSecondaryDark,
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

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.pairing_pair_header),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseCyan,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            )
            Text(
                text = stringResource(R.string.pairing_pair_desc),
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 16.sp)
            )
            if (state.isSimulatedMode) {
                Text(
                    text = stringResource(R.string.pairing_demo_pin_hint),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseAmber,
                        fontWeight = FontWeight.SemiBold
                    ),
                    modifier = Modifier.testTag("demo_pin_hint")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 6) pinInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.pairing_pin_label), fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pin_pairing_input"),
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PulseCyan,
                        unfocusedBorderColor = PulseBorder,
                        focusedLabelColor = PulseCyan,
                        unfocusedLabelColor = TextSecondaryDark,
                        cursorColor = PulseCyan,
                        focusedTextColor = TextPrimaryDark,
                        unfocusedTextColor = TextPrimaryDark
                    )
                )

                Button(
                    onClick = {
                        if (pinInput.isNotBlank()) {
                            onPairWithPin(pinInput.trim())
                            pinInput = ""
                        }
                    },
                    enabled = pinInput.length >= 4,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = PulseOnCyan
                    ),
                    modifier = Modifier
                        .size(height = 54.dp, width = 90.dp)
                        .testTag("pair_pin_submit_button")
                ) {
                    Text(stringResource(R.string.pairing_pair_button), fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isDeviceAdmin = state.deviceRole.equals("admin", ignoreCase = true) && state.effectiveProfile?.isGuest != true
                if (isDeviceAdmin) {
                    Button(
                        onClick = onShowQrShare,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("settings_share_qr_button"),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PulseCyan.copy(alpha = 0.2f),
                            contentColor = PulseCyan
                        ),
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp), tint = PulseCyan)
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = stringResource(R.string.pairing_invite_qr),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }

                Button(
                    onClick = onShowQrScan,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_scan_qr_button"),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan.copy(alpha = 0.2f),
                        contentColor = PulseCyan
                    ),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 10.dp)
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp), tint = PulseCyan)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.pairing_scan_qr),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.pairing_connected_remotes, state.connectedClients.size),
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

        if (state.connectedClients.isEmpty()) {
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
                state.connectedClients.forEach { client ->
                    val isCurrentDevice = client.deviceId == state.deviceId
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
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

                            if (state.deviceRole.equals("admin", ignoreCase = true) && !isCurrentDevice) {
                                OutlinedButton(
                                    onClick = { onRevokeClient(client.deviceId) },
                                    shape = RoundedCornerShape(6.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseRose),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.pairing_revoke),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
