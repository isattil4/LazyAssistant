package satti.ibraheem.ui.components.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.OsType
import satti.ibraheem.ui.components.AdaptiveChipGrid
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun ProfileWolConfigCard(
    isWolEnabled: Boolean,
    macAddress: String,
    onWolEnabledChange: (Boolean) -> Unit,
    onMacAddressChange: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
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
                            .background(if (isWolEnabled) PulseEmerald.copy(alpha = 0.2f) else PulseCardBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            tint = if (isWolEnabled) PulseEmerald else TextMutedDark,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.profile_edit_wol_title),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = stringResource(
                                if (isWolEnabled) {
                                    R.string.profile_edit_wol_enabled
                                } else {
                                    R.string.profile_edit_wol_disabled
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = if (isWolEnabled) PulseEmerald else TextMutedDark
                            )
                        )
                    }
                }

                Switch(
                    checked = isWolEnabled,
                    onCheckedChange = onWolEnabledChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = PulseEmerald,
                        checkedTrackColor = PulseEmerald.copy(alpha = 0.35f),
                        uncheckedThumbColor = TextMutedDark,
                        uncheckedTrackColor = PulseCardBg
                    ),
                    modifier = Modifier.testTag("pc_wol_toggle")
                )
            }

            if (isWolEnabled) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = macAddress,
                    onValueChange = onMacAddressChange,
                    label = { Text(stringResource(R.string.profile_edit_mac_label)) },
                    placeholder = { Text(stringResource(R.string.profile_edit_mac_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_mac_input"),
                    colors = profileTextFieldColors()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.profile_edit_wol_enabled_hint),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextMutedDark,
                        fontSize = 11.sp
                    )
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.profile_edit_wol_disabled_hint),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextMutedDark,
                        fontSize = 11.sp
                    )
                )
            }
        }
    }
}

@Composable
internal fun ProfileOsSelectorRow(
    selectedOs: OsType,
    onSelectOs: (OsType) -> Unit
) {
    Text(
        text = stringResource(R.string.profile_edit_os_header),
        style = MaterialTheme.typography.labelSmall.copy(
            color = PulseCyan,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
    )

    AdaptiveChipGrid(
        modifier = Modifier.fillMaxWidth(),
        horizontalSpacing = 8.dp,
        verticalSpacing = 8.dp
    ) {
        OsType.entries.forEach { type ->
            val isSelected = selectedOs == type
            val label = when (type) {
                OsType.WINDOWS -> stringResource(R.string.conn_os_windows)
                OsType.LINUX -> stringResource(R.string.conn_os_linux)
                OsType.MACOS -> stringResource(R.string.conn_os_macos)
            }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelectOs(type) }
                    )
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = if (isSelected) PulseCyan else TextMutedDark,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ProfileSecurityAuthCard(
    authToken: String,
    showAuthToken: Boolean,
    onAuthTokenChange: (String) -> Unit,
    onToggleShowToken: () -> Unit,
    onGenerateToken: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PulseCardBgElevated)
            .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.profile_edit_sec_header),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(PulseCyan.copy(alpha = 0.18f))
                        .border(
                            0.8.dp,
                            PulseCyan.copy(alpha = 0.4f),
                            RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.profile_edit_sec_badge),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Text(
                text = stringResource(R.string.profile_edit_sec_desc),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = authToken,
                    onValueChange = onAuthTokenChange,
                    label = { Text(stringResource(R.string.profile_edit_token_label)) },
                    placeholder = { Text(stringResource(R.string.profile_edit_token_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    visualTransformation = if (showAuthToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = onToggleShowToken,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showAuthToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = stringResource(
                                    if (showAuthToken) {
                                        R.string.profile_edit_token_hide_cd
                                    } else {
                                        R.string.profile_edit_token_show_cd
                                    }
                                ),
                                tint = TextMutedDark
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_auth_token_input"),
                    colors = profileTextFieldColors()
                )

                AdaptiveOverflowPair(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 8.dp,
                    verticalSpacing = 6.dp,
                    stackEndAligned = true,
                    minPrimaryWidth = 110.dp
                ) {
                    Text(
                        text = stringResource(R.string.profile_edit_token_hint),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = TextMutedDark,
                            fontSize = 10.sp
                        )
                    )
                    OutlinedButton(
                        onClick = onGenerateToken,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(
                            horizontal = 12.dp,
                            vertical = 8.dp
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("generate_auth_token_button")
                    ) {
                        Icon(
                            Icons.Default.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = PulseCyan
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.profile_edit_generate),
                            fontSize = 11.sp,
                            color = PulseCyan,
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
}

@Composable
internal fun profileTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = PulseCyan,
    unfocusedBorderColor = PulseBorder,
    focusedLabelColor = PulseCyan,
    unfocusedLabelColor = TextMutedDark,
    focusedTextColor = TextPrimaryDark,
    unfocusedTextColor = TextPrimaryDark,
    cursorColor = PulseCyan
)
