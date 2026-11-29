package satti.ibraheem.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import satti.ibraheem.R
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.data.PcDiscoveryRepository
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.components.profile.LanDiscoveryCard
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
    autoStartScan: Boolean = false,
    isSimulatedMode: Boolean = false,
    onSave: (PcProfile) -> Unit,
    onDismiss: () -> Unit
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
    var discoveredServerId by rememberSaveable(initialProfile?.id) { mutableStateOf(initialProfile?.serverId ?: "") }
    var showAuthToken by rememberSaveable(initialProfile?.id) { mutableStateOf(false) }
    var hostError by rememberSaveable(initialProfile?.id) { mutableStateOf(false) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val discoveryRepo = remember(context) { PcDiscoveryRepository(context) }

    var isScanning by remember { mutableStateOf(false) }
    var discoveredPcs by remember { mutableStateOf<List<DiscoveredPc>>(emptyList()) }
    var hasScanned by remember { mutableStateOf(false) }
    var autoConfiguredBanner by remember { mutableStateOf<String?>(null) }

    fun startScan() {
        if (isScanning) return
        isScanning = true
        hasScanned = false
        discoveredPcs = emptyList()
        autoConfiguredBanner = null
        coroutineScope.launch {
            if (isSimulatedMode) {
                discoveredPcs = listOf(DemoSimulationDefaults.defaultDiscoveredPc())
            } else {
                discoveryRepo.scanForPcs(
                    timeoutMs = 3500L,
                    onPcFound = { pc ->
                        discoveredPcs = (discoveredPcs + pc).distinctBy { it.ip }
                    }
                )
            }
            isScanning = false
            hasScanned = true
        }
    }

    LaunchedEffect(autoStartScan) {
        if (autoStartScan && initialProfile == null) {
            startScan()
        }
    }

    val fallbackPcName = stringResource(R.string.profile_edit_fallback_pc_name)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("profile_edit_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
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
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LanDiscoveryCard(
                    currentHost = host,
                    isScanning = isScanning,
                    hasScanned = hasScanned,
                    discoveredPcs = discoveredPcs,
                    autoConfiguredBanner = autoConfiguredBanner,
                    onStartScan = { startScan() },
                    onSelectPc = { pc ->
                        name = pc.hostname
                        host = pc.ip
                        agentPort = pc.port.toString()
                        subnetPrefixLength = pc.subnetPrefixLength.toString()
                        osType = pc.osType
                        if (pc.serverId.isNotBlank()) {
                            discoveredServerId = pc.serverId
                        }
                        autoConfiguredBanner = "${pc.hostname} (${pc.ip}/${pc.subnetPrefixLength})"
                        hostError = false
                    }
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.profile_edit_name_label)) },
                    placeholder = { Text(stringResource(R.string.profile_edit_name_placeholder)) },
                    singleLine = true,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_host_input"),
                    colors = profileTextFieldColors()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = agentPort,
                        onValueChange = { agentPort = it.filter { ch -> ch.isDigit() } },
                        label = { Text(stringResource(R.string.profile_edit_port_label)) },
                        placeholder = { Text("5000") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pc_agent_port_input"),
                        colors = profileTextFieldColors()
                    )

                    OutlinedTextField(
                        value = subnetPrefixLength,
                        onValueChange = { subnetPrefixLength = it.filter { ch -> ch.isDigit() }.take(2) },
                        label = { Text(stringResource(R.string.profile_edit_subnet_label)) },
                        placeholder = { Text("24") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.75f)
                            .testTag("pc_subnet_prefix_input"),
                        colors = profileTextFieldColors()
                    )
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
                        serverId = discoveredServerId
                    )
                    onSave(profile)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = PulseOnCyan
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_profile_button")
            ) {
                Text(stringResource(R.string.profile_edit_save), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
