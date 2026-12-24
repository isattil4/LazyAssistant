package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveWeightedRow
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun DevicePairingControls(
    pinInput: String,
    onPinChange: (String) -> Unit,
    isSimulatedMode: Boolean,
    isDeviceAdmin: Boolean,
    onPairWithPin: (String) -> Unit,
    onClearPin: () -> Unit,
    onShowQrShare: () -> Unit,
    onShowQrScan: () -> Unit
) {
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
        if (isSimulatedMode) {
            Text(
                text = stringResource(R.string.pairing_demo_pin_hint),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseAmber,
                    fontWeight = FontWeight.SemiBold
                ),
                modifier = Modifier.testTag("demo_pin_hint")
            )
        }

        val pairText = stringResource(R.string.pairing_pair_button)
        val pairTextStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val pairMinWidthDp = remember(pairText, pairTextStyle, density) {
            val textW = with(density) {
                textMeasurer.measure(pairText, style = pairTextStyle).size.width.toDp()
            }
            maxOf(90.dp, textW + 32.dp)
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val sideBySideFits = (maxWidth - 8.dp - pairMinWidthDp) >= 120.dp

            if (sideBySideFits) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PinPairingTextField(
                        pinInput = pinInput,
                        onPinChange = onPinChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pin_pairing_input")
                    )
                    PinPairingSubmitButton(
                        label = pairText,
                        labelStyle = pairTextStyle,
                        enabled = pinInput.length == 6,
                        onClick = {
                            if (pinInput.length == 6) {
                                onPairWithPin(pinInput.trim().uppercase())
                                onClearPin()
                            }
                        },
                        modifier = Modifier
                            .widthIn(min = 90.dp)
                            .heightIn(min = 54.dp)
                            .testTag("pair_pin_submit_button")
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PinPairingTextField(
                        pinInput = pinInput,
                        onPinChange = onPinChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pin_pairing_input")
                    )
                    PinPairingSubmitButton(
                        label = pairText,
                        labelStyle = pairTextStyle,
                        enabled = pinInput.length == 6,
                        onClick = {
                            if (pinInput.length == 6) {
                                onPairWithPin(pinInput.trim().uppercase())
                                onClearPin()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("pair_pin_submit_button")
                    )
                }
            }
        }

        AdaptiveWeightedRow(
            weights = if (isDeviceAdmin) listOf(1f, 1f) else listOf(1f),
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp
        ) {
            if (isDeviceAdmin) {
                Button(
                    onClick = onShowQrShare,
                    modifier = Modifier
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
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            Button(
                onClick = onShowQrScan,
                modifier = Modifier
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
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun PinPairingTextField(
    pinInput: String,
    onPinChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = pinInput,
        onValueChange = { raw ->
            onPinChange(raw.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6))
        },
        label = { Text(stringResource(R.string.pairing_pin_label), fontSize = 12.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            keyboardType = KeyboardType.Ascii
        ),
        modifier = modifier,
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
}

@Composable
private fun PinPairingSubmitButton(
    label: String,
    labelStyle: TextStyle,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = PulseCyan,
            contentColor = PulseOnCyan
        ),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = labelStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
