package satti.ibraheem.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.components.profile.ProfileOsSelectorRow
import satti.ibraheem.ui.components.profile.ProfileSecurityAuthCard
import satti.ibraheem.ui.components.profile.ProfileWolConfigCard
import satti.ibraheem.ui.components.profile.profileTextFieldColors
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.CryptoUtil

@Composable
fun ProfileEditDialog(
    initialProfile: PcProfile? = null,
    onSave: (PcProfile) -> Unit,
    onDismiss: () -> Unit,
    cardModifier: Modifier = Modifier,
    drawScrim: Boolean = true
) {
    if (initialProfile?.isGuest == true) {
        LaunchedEffect(Unit) {
            onDismiss()
        }
        return
    }

    var name by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.name ?: "Desktop PC") }
    var host by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.host ?: "192.168.1.100") }
    var agentPort by rememberSaveable(initialProfile?.id) { mutableStateOf((initialProfile?.agentPort ?: 5000).toString()) }
    var subnetPrefixLength by rememberSaveable(initialProfile?.id) { mutableStateOf((initialProfile?.subnetPrefixLength ?: 24).toString()) }
    var macAddress by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.macAddress ?: "") }
    var isWolEnabled by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.isWolEnabled ?: true) }
    var osType by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.osType ?: OsType.WINDOWS) }
    var isDefault by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.isDefault ?: false) }

    var authToken by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.authToken ?: "") }
    val preservedServerId = initialProfile?.serverId ?: ""
    val preservedDiscoveryKey = initialProfile?.discoveryKey ?: ""
    var showAuthToken by rememberSaveable(initialProfile?.id) { mutableStateOf(false) }
    var hostError by rememberSaveable(initialProfile?.id) { mutableStateOf(false) }

    val fallbackPcName = stringResource(R.string.profile_edit_fallback_pc_name)

    LazyAssInWindowOverlayShell(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("profile_edit_dialog"),
        cardModifier = cardModifier,
        drawScrim = drawScrim,
        expandInCompactHeight = true,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PulseCyan.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = stringResource(
                        if (initialProfile == null) {
                            R.string.profile_edit_add_title
                        } else {
                            R.string.profile_edit_edit_title
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (host.isBlank()) {
                        hostError = true
                        return@Button
                    }
                    val validAgentPort = agentPort.toIntOrNull() ?: 5000
                    val validPrefix = subnetPrefixLength.toIntOrNull()?.coerceIn(1, 32) ?: 24

                    val profile = PcProfile(
                        id = initialProfile?.id ?: 0L,
                        name = name.ifBlank { fallbackPcName },
                        host = host,
                        agentPort = validAgentPort,
                        vlcPort = initialProfile?.vlcPort ?: 8080,
                        vlcPassword = initialProfile?.vlcPassword ?: "",
                        macAddress = macAddress,
                        isWolEnabled = isWolEnabled,
                        osType = osType,
                        isDefault = isDefault,
                        authToken = authToken.trim(),
                        useHttps = true,
                        role = initialProfile?.role ?: "admin",
                        subnetPrefixLength = validPrefix,
                        serverId = preservedServerId,
                        discoveryKey = preservedDiscoveryKey
                    )
                    onSave(profile)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = PulseOnCyan
                ),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_profile_button")
            ) {
                Text(
                    text = stringResource(R.string.profile_edit_save),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cancel_profile_button")
            ) {
                Text(
                    text = stringResource(R.string.common_cancel),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) { isCompactHeight, _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 8.dp else 10.dp)
        ) {

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.profile_edit_name_label)) },
                    placeholder = { Text(stringResource(R.string.profile_edit_name_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_name_input"),
                    colors = profileTextFieldColors()
                )

                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it.trim()
                        hostError = host.isBlank()
                    },
                    label = { Text(stringResource(R.string.profile_edit_host_label)) },
                    placeholder = { Text(stringResource(R.string.profile_edit_host_placeholder)) },
                    isError = hostError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_host_input"),
                    colors = profileTextFieldColors()
                )

                val portLabel = stringResource(R.string.profile_edit_port_label)
                val subnetLabel = stringResource(R.string.profile_edit_subnet_label)
                val textMeasurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val labelStyle = MaterialTheme.typography.bodySmall
                val (portNeeded, subnetNeeded) = remember(portLabel, subnetLabel, labelStyle, density) {
                    val portW = with(density) {
                        textMeasurer.measure(portLabel, style = labelStyle).size.width.toDp()
                    } + 40.dp
                    val subnetW = with(density) {
                        textMeasurer.measure(subnetLabel, style = labelStyle).size.width.toDp()
                    } + 40.dp
                    portW to subnetW
                }

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val availableForSlots = (maxWidth - 8.dp).coerceAtLeast(0.dp)
                    val portSlot = availableForSlots * (1f / 1.75f)
                    val subnetSlot = availableForSlots * (0.75f / 1.75f)
                    val fitsSideBySide = portSlot >= portNeeded && subnetSlot >= subnetNeeded

                    if (fitsSideBySide) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = agentPort,
                                onValueChange = { agentPort = it.filter { ch -> ch.isDigit() } },
                                label = { Text(portLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                placeholder = { Text("5000") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pc_agent_port_input"),
                                colors = profileTextFieldColors()
                            )

                            OutlinedTextField(
                                value = subnetPrefixLength,
                                onValueChange = { subnetPrefixLength = it.filter { ch -> ch.isDigit() }.take(2) },
                                label = { Text(subnetLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                placeholder = { Text("24") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier
                                    .weight(0.75f)
                                    .testTag("pc_subnet_prefix_input"),
                                colors = profileTextFieldColors()
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = agentPort,
                                onValueChange = { agentPort = it.filter { ch -> ch.isDigit() } },
                                label = { Text(portLabel) },
                                placeholder = { Text("5000") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pc_agent_port_input"),
                                colors = profileTextFieldColors()
                            )

                            OutlinedTextField(
                                value = subnetPrefixLength,
                                onValueChange = { subnetPrefixLength = it.filter { ch -> ch.isDigit() }.take(2) },
                                label = { Text(subnetLabel) },
                                placeholder = { Text("24") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pc_subnet_prefix_input"),
                                colors = profileTextFieldColors()
                            )
                        }
                    }
                }

                ProfileWolConfigCard(
                    isWolEnabled = isWolEnabled,
                    macAddress = macAddress,
                    onWolEnabledChange = { isWolEnabled = it },
                    onMacAddressChange = { macAddress = it.trim() }
                )

                ProfileOsSelectorRow(
                    selectedOs = osType,
                    onSelectOs = { osType = it }
                )

                ProfileSecurityAuthCard(
                    authToken = authToken,
                    showAuthToken = showAuthToken,
                    onAuthTokenChange = { authToken = it.trim() },
                    onToggleShowToken = { showAuthToken = !showAuthToken },
                    onGenerateToken = { authToken = CryptoUtil.generateRandomToken() }
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .toggleable(
                            value = isDefault,
                            role = Role.Checkbox,
                            onValueChange = { isDefault = it }
                        )
                        .padding(vertical = 4.dp)
                ) {
                    Checkbox(
                        checked = isDefault,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = PulseCyan,
                            checkmarkColor = PulseOnCyan
                        )
                    )
                    Text(
                        text = stringResource(R.string.profile_edit_set_default),
                        style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondaryDark),
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
    }
}
