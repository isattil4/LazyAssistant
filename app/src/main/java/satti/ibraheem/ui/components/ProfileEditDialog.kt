package satti.ibraheem.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.NetworkDiscoveryManager
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.CryptoUtil

@Composable
fun ProfileEditDialog(
    initialProfile: PcProfile? = null,
    autoStartScan: Boolean = false,
    onSave: (PcProfile) -> Unit,
    onDismiss: () -> Unit
) {
    if (initialProfile?.isGuest == true) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            onDismiss()
        }
        return
    }

    var name by remember { mutableStateOf(initialProfile?.name ?: "Desktop PC") }
    var host by remember { mutableStateOf(initialProfile?.host ?: "192.168.1.100") }
    var agentPort by remember { mutableStateOf((initialProfile?.agentPort ?: 5000).toString()) }
    var vlcPort by remember { mutableStateOf((initialProfile?.vlcPort ?: 8080).toString()) }
    var vlcPassword by remember { mutableStateOf(initialProfile?.vlcPassword ?: "") }
    var macAddress by remember { mutableStateOf(initialProfile?.macAddress ?: "") }
    var isWolEnabled by remember { mutableStateOf(initialProfile?.isWolEnabled ?: true) }
    var osType by remember { mutableStateOf(initialProfile?.osType ?: OsType.WINDOWS) }
    var isDefault by remember { mutableStateOf(initialProfile?.isDefault ?: false) }

    var authToken by remember { mutableStateOf(initialProfile?.authToken ?: "") }
    var showAuthToken by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }

    var hostError by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val discoveryRepo = remember { satti.ibraheem.data.PcDiscoveryRepository(context) }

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
            discoveryRepo.scanForPcs(
                timeoutMs = 3500L,
                onPcFound = { pc ->
                    discoveredPcs = (discoveredPcs + pc).distinctBy { it.ip }
                }
            )
            isScanning = false
            hasScanned = true
        }
    }

    LaunchedEffect(autoStartScan) {
        if (autoStartScan && initialProfile == null) {
            startScan()
        }
    }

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
                    text = if (initialProfile == null) "Add PC Profile" else "Edit PC Profile",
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
                // Local Network Auto-Discovery Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(
                                PulseCyan.copy(alpha = 0.5f),
                                PulseBorder
                            )
                        )
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(PulseCyan.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Sensors,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "LOCAL AUTO-DISCOVERY",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = PulseCyan,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp
                                        )
                                    )
                                    Text(
                                        text = "Scan Wi-Fi for PC companion",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = TextMutedDark,
                                            fontSize = 10.sp
                                        )
                                    )
                                }
                            }

                            Button(
                                onClick = { startScan() },
                                enabled = !isScanning,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isScanning) PulseCyan.copy(alpha = 0.3f) else PulseCyan,
                                    contentColor = Color.Black
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("scan_local_pcs_button")
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.Black
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Scanning...",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Radar,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = Color.Black
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (hasScanned) "Rescan" else "Scan for Local PCs",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Scanning status feedback
                        if (isScanning) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(PulseCyan.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 1.8.dp,
                                        color = PulseCyan
                                    )
                                    Text(
                                        text = "Listening for UDP beacon on port 5001...",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = PulseCyan,
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            }
                        }

                        // Auto-configured success banner
                        if (autoConfiguredBanner != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(PulseEmerald.copy(alpha = 0.15f))
                                    .border(
                                        0.8.dp,
                                        PulseEmerald.copy(alpha = 0.4f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = PulseEmerald,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Auto-configured: $autoConfiguredBanner",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = PulseEmerald,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            }
                        }

                        // Discovered PCs List
                        if (discoveredPcs.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "FOUND ON LOCAL NETWORK (TAP TO CONFIGURE)",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = PulseCyan,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                discoveredPcs.forEach { pc ->
                                    val isCurrentConfig = host == pc.ip
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                name = pc.hostname
                                                host = pc.ip
                                                agentPort = pc.port.toString()
                                                osType = pc.osType
                                                autoConfiguredBanner = "${pc.hostname} (${pc.ip})"
                                                hostError = false
                                            }
                                            .testTag("discovered_pc_${pc.ip.replace('.', '_')}"),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (isCurrentConfig) PulseCyan.copy(
                                                alpha = 0.18f
                                            ) else PulseCardBg
                                        ),
                                        border = CardDefaults.outlinedCardBorder().copy(
                                            brush = Brush.horizontalGradient(
                                                listOf(
                                                    if (isCurrentConfig) PulseCyan else PulseBorder,
                                                    if (isCurrentConfig) PulseCyan else PulseBorder
                                                )
                                            )
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            when (pc.osType) {
                                                                OsType.WINDOWS -> Color(0xFF0078D4).copy(
                                                                    alpha = 0.22f
                                                                )

                                                                OsType.LINUX -> PulseAmber.copy(
                                                                    alpha = 0.22f
                                                                )

                                                                OsType.MACOS -> Color(0xFFA855F7).copy(
                                                                    alpha = 0.22f
                                                                )
                                                            }
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Computer,
                                                        contentDescription = null,
                                                        tint = when (pc.osType) {
                                                            OsType.WINDOWS -> Color(0xFF60A5FA)
                                                            OsType.LINUX -> Color(0xFFFBBF24)
                                                            OsType.MACOS -> Color(0xFFC084FC)
                                                        },
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                Column(
                                                    modifier = Modifier.weight(1f, fill = false),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(
                                                            6.dp
                                                        )
                                                    ) {
                                                        Text(
                                                            text = pc.hostname,
                                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                                color = TextPrimaryDark,
                                                                fontWeight = FontWeight.Bold,
                                                                fontSize = 13.sp
                                                            ),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(
                                                                1f,
                                                                fill = false
                                                            )
                                                        )

                                                        val (osBg, osBorder, osText) = when (pc.osType) {
                                                            OsType.WINDOWS -> Triple(
                                                                Color(0xFF0078D4).copy(alpha = 0.22f),
                                                                Color(0xFF0078D4).copy(alpha = 0.55f),
                                                                Color(0xFF93C5FD)
                                                            )

                                                            OsType.LINUX -> Triple(
                                                                PulseAmber.copy(alpha = 0.22f),
                                                                PulseAmber.copy(alpha = 0.55f),
                                                                Color(0xFFFDE68A)
                                                            )

                                                            OsType.MACOS -> Triple(
                                                                Color(0xFFA855F7).copy(alpha = 0.22f),
                                                                Color(0xFFA855F7).copy(alpha = 0.55f),
                                                                Color(0xFFD8B4FE)
                                                            )
                                                        }

                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(osBg)
                                                                .border(
                                                                    0.8.dp,
                                                                    osBorder,
                                                                    RoundedCornerShape(4.dp)
                                                                )
                                                                .padding(
                                                                    horizontal = 6.dp,
                                                                    vertical = 2.dp
                                                                )
                                                        ) {
                                                            Text(
                                                                text = when (pc.osType) {
                                                                    OsType.WINDOWS -> "Windows"
                                                                    OsType.LINUX -> "Linux"
                                                                    OsType.MACOS -> "macOS"
                                                                },
                                                                fontSize = 10.sp,
                                                                color = osText,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(
                                                            6.dp
                                                        )
                                                    ) {
                                                        Text(
                                                            text = "${pc.ip}:${pc.port}",
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                color = PulseCyan,
                                                                fontSize = 11.sp
                                                            ),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (pc.isE2eeEnabled) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(3.dp))
                                                                    .background(
                                                                        PulseEmerald.copy(
                                                                            alpha = 0.2f
                                                                        )
                                                                    )
                                                                    .border(
                                                                        0.6.dp,
                                                                        PulseEmerald.copy(alpha = 0.4f),
                                                                        RoundedCornerShape(3.dp)
                                                                    )
                                                                    .padding(
                                                                        horizontal = 5.dp,
                                                                        vertical = 1.5.dp
                                                                    )
                                                            ) {
                                                                Text(
                                                                    text = "E2EE",
                                                                    fontSize = 8.sp,
                                                                    color = PulseEmerald,
                                                                    fontWeight = FontWeight.Bold,
                                                                    maxLines = 1,
                                                                    softWrap = false
                                                                )
                                                            }
                                                        } else if (pc.isAuthenticated) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(3.dp))
                                                                    .background(PulseCyan.copy(alpha = 0.2f))
                                                                    .border(
                                                                        0.6.dp,
                                                                        PulseCyan.copy(alpha = 0.4f),
                                                                        RoundedCornerShape(3.dp)
                                                                    )
                                                                    .padding(
                                                                        horizontal = 5.dp,
                                                                        vertical = 1.5.dp
                                                                    )
                                                            ) {
                                                                Text(
                                                                    text = "AUTH",
                                                                    fontSize = 8.sp,
                                                                    color = PulseCyan,
                                                                    fontWeight = FontWeight.Bold,
                                                                    maxLines = 1,
                                                                    softWrap = false
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    name = pc.hostname
                                                    host = pc.ip
                                                    agentPort = pc.port.toString()
                                                    osType = pc.osType
                                                    autoConfiguredBanner =
                                                        "${pc.hostname} (${pc.ip})"
                                                    hostError = false
                                                },
                                                shape = RoundedCornerShape(6.dp),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    containerColor = if (isCurrentConfig) PulseCyan.copy(
                                                        alpha = 0.2f
                                                    ) else Color.Transparent,
                                                    contentColor = PulseCyan
                                                ),
                                                contentPadding = PaddingValues(
                                                    horizontal = 8.dp,
                                                    vertical = 3.dp
                                                ),
                                                border = BorderStroke(
                                                    0.8.dp,
                                                    PulseCyan.copy(alpha = 0.6f)
                                                )
                                            ) {
                                                Text(
                                                    text = if (isCurrentConfig) "Configured" else "1-Tap Setup",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (hasScanned && !isScanning) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(PulseAmber.copy(alpha = 0.1f))
                                    .border(
                                        0.8.dp,
                                        PulseAmber.copy(alpha = 0.3f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(8.dp)
                            ) {
                                Text(
                                    text = "No companions detected. Ensure 'python lazy_assistant_server.py' is running on your PC and both devices are connected to the same Wi-Fi network.",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = TextSecondaryDark,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp
                                    )
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Computer Name") },
                    placeholder = { Text("e.g. Living Room Gaming PC") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_name_input"),
                    colors = textFieldColors()
                )

                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it.trim()
                        hostError = host.isBlank()
                    },
                    label = { Text("IP Address or Hostname") },
                    placeholder = { Text("192.168.1.xxx") },
                    isError = hostError,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_host_input"),
                    colors = textFieldColors()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = agentPort,
                        onValueChange = { agentPort = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Agent Port") },
                        placeholder = { Text("5000") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pc_agent_port_input"),
                        colors = textFieldColors()
                    )

                    OutlinedTextField(
                        value = vlcPort,
                        onValueChange = { vlcPort = it.filter { ch -> ch.isDigit() } },
                        label = { Text("VLC Port") },
                        placeholder = { Text("8080") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pc_vlc_port_input"),
                        colors = textFieldColors()
                    )
                }

                OutlinedTextField(
                    value = vlcPassword,
                    onValueChange = { vlcPassword = it },
                    label = { Text("VLC Web Password") },
                    placeholder = { Text("Password in VLC Preferences") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_vlc_password_input"),
                    colors = textFieldColors()
                )

                // Wake-on-LAN (WOL) Configuration Card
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
                                        text = "Wake-on-LAN (WOL)",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = if (isWolEnabled) "Enabled for this PC" else "Disabled (device does not support WOL)",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = if (isWolEnabled) PulseEmerald else TextMutedDark
                                        )
                                    )
                                }
                            }

                            Switch(
                                checked = isWolEnabled,
                                onCheckedChange = { isWolEnabled = it },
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
                                onValueChange = { macAddress = it.trim() },
                                label = { Text("Target MAC Address") },
                                placeholder = { Text("00:1A:2B:3C:4D:5E") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pc_mac_input"),
                                colors = textFieldColors()
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Required to broadcast magic packets over LAN to wake this machine.",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = TextMutedDark,
                                    fontSize = 11.sp
                                )
                            )
                        } else {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Wake-on-LAN action buttons will not be shown on the dashboard for this device.",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = TextMutedDark,
                                    fontSize = 11.sp
                                )
                            )
                        }
                    }
                }

                // OS Selector
                Text(
                    text = "OPERATING SYSTEM",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OsType.values().forEach { type ->
                        val isSelected = osType == type
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                                .clickable { osType = type }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (type) {
                                    OsType.WINDOWS -> "Windows"
                                    OsType.LINUX -> "Linux"
                                    OsType.MACOS -> "macOS"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = if (isSelected) PulseCyan else TextMutedDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                        }
                    }
                }

                // ==================== SECURITY & AUTHENTICATION ====================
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
                                    text = "CONNECTION SECURITY",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = PulseCyan,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Quick status badge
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
                                    text = "HTTPS + HMAC",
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
                            text = "All connections use TLS (HTTPS) by default with HMAC-SHA256 timestamped request authentication.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondaryDark,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        )

                        // API Auth Token Field
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = authToken,
                                onValueChange = { authToken = it.trim() },
                                label = { Text("API Auth Token (Bearer / HMAC)") },
                                placeholder = { Text("Enter token or tap Generate") },
                                singleLine = true,
                                visualTransformation = if (showAuthToken) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showAuthToken = !showAuthToken }) {
                                        Icon(
                                            imageVector = if (showAuthToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (showAuthToken) "Hide token" else "Show token",
                                            tint = TextMutedDark
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pc_auth_token_input"),
                                colors = textFieldColors()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "HMAC-SHA256 signatures verified",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = TextMutedDark,
                                        fontSize = 10.sp
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 6.dp)
                                )
                                OutlinedButton(
                                    onClick = { authToken = CryptoUtil.generateRandomToken() },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(
                                        horizontal = 10.dp,
                                        vertical = 4.dp
                                    ),
                                    modifier = Modifier.testTag("generate_auth_token_button")
                                ) {
                                    Icon(
                                        Icons.Default.AutoFixHigh,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = PulseCyan
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        "Generate",
                                        fontSize = 11.sp,
                                        color = PulseCyan,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                // Export Configured Server Script Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_configured_script_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(
                                PulseEmerald.copy(alpha = 0.5f),
                                PulseBorder
                            )
                        )
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(PulseEmerald.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Terminal,
                                        contentDescription = null,
                                        tint = PulseEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "COMPANION SCRIPT EXPORT",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = PulseEmerald,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp
                                        )
                                    )
                                    Text(
                                        text = "Pre-loaded with this PC's configuration",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = TextMutedDark,
                                            fontSize = 10.sp
                                        )
                                    )
                                }
                            }

                            // Persistent mode badge
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(PulseCyan.copy(alpha = 0.2f))
                                    .border(
                                        0.8.dp,
                                        PulseCyan.copy(alpha = 0.5f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "HTTPS + HMAC AUTH",
                                    fontSize = 9.sp,
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Text(
                            text = "Export or copy lazy_assistant_server.py pre-loaded with agent port $agentPort and your Auth Token to run directly on your PC.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondaryDark,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        )

                        Button(
                            onClick = { showExportDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PulseEmerald,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_configured_script_from_dialog_button")
                        ) {
                            Icon(
                                Icons.Default.Terminal,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Export Configured Server Script (.py)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                // Default Checkbox
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isDefault = !isDefault }
                        .padding(vertical = 4.dp)
                ) {
                    Checkbox(
                        checked = isDefault,
                        onCheckedChange = { isDefault = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = PulseCyan,
                            checkmarkColor = Color.Black
                        )
                    )
                    Text(
                        text = "Set as default target PC",
                        style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondaryDark)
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
                    val validVlcPort = vlcPort.toIntOrNull() ?: 8080

                    val profile = PcProfile(
                        id = initialProfile?.id ?: 0L,
                        name = name.ifBlank { "My PC" },
                        host = host,
                        agentPort = validAgentPort,
                        vlcPort = validVlcPort,
                        vlcPassword = vlcPassword,
                        macAddress = macAddress,
                        isWolEnabled = isWolEnabled,
                        osType = osType,
                        isDefault = isDefault,
                        authToken = authToken.trim(),
                        isE2eeEnabled = false,
                        encryptionKey = "",
                        useHttps = true
                    )
                    onSave(profile)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Text("Save Profile", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark)
            ) {
                Text("Cancel")
            }
        }
    )

    if (showExportDialog) {
        val validAgentPort = agentPort.toIntOrNull() ?: 5000
        val validVlcPort = vlcPort.toIntOrNull() ?: 8080

        val previewProfile = PcProfile(
            id = initialProfile?.id ?: 0L,
            name = name.ifBlank { "My PC" },
            host = host.ifBlank { "127.0.0.1" },
            agentPort = validAgentPort,
            vlcPort = validVlcPort,
            vlcPassword = vlcPassword,
            macAddress = macAddress,
            isWolEnabled = isWolEnabled,
            osType = osType,
            isDefault = isDefault,
            authToken = authToken.trim(),
            isE2eeEnabled = false,
            encryptionKey = "",
            useHttps = true
        )
        ExportConfiguredScriptDialog(
            profile = previewProfile,
            onDismiss = { showExportDialog = false }
        )
    }
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = PulseCyan,
    unfocusedBorderColor = PulseBorder,
    focusedLabelColor = PulseCyan,
    unfocusedLabelColor = TextMutedDark,
    focusedTextColor = TextPrimaryDark,
    unfocusedTextColor = TextPrimaryDark,
    cursorColor = PulseCyan
)
