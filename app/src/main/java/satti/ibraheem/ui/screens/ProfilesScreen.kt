package satti.ibraheem.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.Backup
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.components.ExportConfiguredScriptDialog
import satti.ibraheem.ui.components.ProfileEditDialog
import satti.ibraheem.ui.components.ProfileExportImportDialog
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.QrShareDialog
import satti.ibraheem.util.QrConnectionPayload
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
fun ProfilesScreen(
    state: LazyAssUiState,
    onSelectProfile: (PcProfile) -> Unit,
    onSaveProfile: (PcProfile) -> Unit,
    onDeleteProfile: (PcProfile) -> Unit,
    onSetDefaultProfile: (PcProfile) -> Unit,
    onImportProfiles: (List<PcProfile>, Boolean) -> Unit = { _, _ -> },
    onScanQr: (QrConnectionPayload) -> Unit = {}
) {
    var showEditDialog by remember { mutableStateOf(false) }
    var showBackupRestoreDialog by remember { mutableStateOf(false) }
    var showQrScanDialog by remember { mutableStateOf(false) }
    var qrShareProfile by remember { mutableStateOf<PcProfile?>(null) }
    var editingProfile by remember { mutableStateOf<PcProfile?>(null) }
    var autoScanOnOpen by remember { mutableStateOf(false) }
    var exportingProfile by remember { mutableStateOf<PcProfile?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Target Computers Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "TARGET COMPUTERS",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                )
                Text(
                    text = "${state.profiles.size} saved computer profiles",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Primary Action Buttons (Backup/Restore, Scan QR, Scan LAN, Add PC)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showBackupRestoreDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                    border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("backup_restore_profiles_button")
                ) {
                    Icon(
                        Icons.Default.Backup,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Backup/Restore",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = { showQrScanDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseEmerald),
                    border = BorderStroke(1.dp, PulseEmerald.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_qr_button")
                ) {
                    Icon(
                        Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        tint = PulseEmerald,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Scan QR",
                        color = PulseEmerald,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        editingProfile = null
                        autoScanOnOpen = true
                        showEditDialog = true
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                    border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_lan_button")
                ) {
                    Icon(
                        Icons.Default.Radar,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Scan LAN",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = {
                        editingProfile = null
                        autoScanOnOpen = false
                        showEditDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_pc_button")
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Add PC",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (state.profiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("empty_profiles_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = BorderStroke(1.dp, PulseBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(PulseCyan.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Computer,
                                contentDescription = null,
                                tint = PulseCyan,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = "No Computers Configured",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = "All profiles have been removed. Scan a QR code or add a PC manually to reconnect.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondaryDark,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.profiles, key = { it.id }) { profile ->
                    val isSelected = state.selectedProfile?.id == profile.id
                    val isGuestProfile = profile.isGuest || (isSelected && state.deviceRole.equals("guest", ignoreCase = true))

                    PcProfileItemCard(
                        profile = profile,
                        isSelected = isSelected,
                        isGuest = isGuestProfile,
                        onSelect = { onSelectProfile(profile) },
                        onEdit = {
                            if (!isGuestProfile) {
                                editingProfile = profile
                                autoScanOnOpen = false
                                showEditDialog = true
                            }
                        },
                        onExport = {
                            if (!isGuestProfile) {
                                exportingProfile = profile
                            }
                        },
                        onShareQr = {
                            if (!isGuestProfile) {
                                qrShareProfile = profile
                            }
                        },
                        onDelete = { onDeleteProfile(profile) },
                        onSetDefault = { onSetDefaultProfile(profile) }
                    )
                }
            }
        }
    }

    if (showEditDialog) {
        ProfileEditDialog(
            initialProfile = editingProfile,
            autoStartScan = autoScanOnOpen,
            onSave = { savedProfile ->
                onSaveProfile(savedProfile)
                showEditDialog = false
            },
            onDismiss = { showEditDialog = false }
        )
    }

    if (exportingProfile != null) {
        ExportConfiguredScriptDialog(
            profile = exportingProfile!!,
            onDismiss = { exportingProfile = null }
        )
    }

    if (showBackupRestoreDialog) {
        ProfileExportImportDialog(
            profiles = state.profiles,
            onImportProfiles = { imported, replace ->
                onImportProfiles(imported, replace)
            },
            onDismiss = { showBackupRestoreDialog = false }
        )
    }

    if (showQrScanDialog) {
        QrScanDialog(
            onQrScanned = { payload ->
                onScanQr(payload)
                showQrScanDialog = false
            },
            onDismiss = { showQrScanDialog = false }
        )
    }

    if (qrShareProfile != null) {
        QrShareDialog(
            profile = qrShareProfile!!,
            onDismiss = { qrShareProfile = null }
        )
    }
}

@Composable
private fun PcProfileItemCard(
    profile: PcProfile,
    isSelected: Boolean,
    isGuest: Boolean = false,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onExport: () -> Unit,
    onShareQr: () -> Unit,
    onDelete: () -> Unit,
    onSetDefault: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .testTag("pc_profile_card_${profile.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = if (isSelected) PulseCardBgElevated else PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = if (isSelected) Brush.horizontalGradient(
                listOf(
                    PulseCyan,
                    PulseCyan.copy(alpha = 0.4f)
                )
            )
            else Brush.horizontalGradient(listOf(PulseBorder, PulseBorder))
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.2f) else PulseCardBgElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = if (isSelected) PulseCyan else TextSecondaryDark,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (profile.isDefault) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(PulseCyan.copy(alpha = 0.2f))
                                        .border(
                                            0.8.dp,
                                            PulseCyan.copy(alpha = 0.4f),
                                            RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "DEFAULT",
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
                        }

                        Text(
                            text = "${profile.host} (Agent: ${profile.agentPort} | VLC: ${profile.vlcPort})",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Selected Checkmark Pill
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(PulseCyan.copy(alpha = 0.15f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = PulseCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Active",
                                color = PulseCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // OS, MAC, and Security Info with persistent badges
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(PulseCardBg)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = profile.osType.name,
                            style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    if (profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseEmerald.copy(alpha = 0.2f))
                                .border(
                                    0.8.dp,
                                    PulseEmerald.copy(alpha = 0.4f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "E2EE AES-256",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseEmerald,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else if (profile.authToken.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseCyan.copy(alpha = 0.2f))
                                .border(
                                    0.8.dp,
                                    PulseCyan.copy(alpha = 0.4f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "AUTH",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseEmerald.copy(alpha = 0.12f))
                                .border(
                                    0.8.dp,
                                    PulseEmerald.copy(alpha = 0.3f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "OPEN LAN",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseEmerald,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (profile.isWolEnabled && profile.macAddress.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseEmerald.copy(alpha = 0.15f))
                                .border(
                                    0.8.dp,
                                    PulseEmerald.copy(alpha = 0.35f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "WOL",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseEmerald,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else if (!profile.isWolEnabled) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseCardBg)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "NO WOL",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (isGuest) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseAmber.copy(alpha = 0.2f))
                                .border(
                                    0.8.dp,
                                    PulseAmber.copy(alpha = 0.45f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "GUEST",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseAmber,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Action Buttons: Export Script, Default, Edit, Delete
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!isGuest) {
                        IconButton(
                            onClick = onExport,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("export_script_button_${profile.id}")
                        ) {
                            Icon(
                                Icons.Default.Terminal,
                                contentDescription = "Export Server Script",
                                tint = PulseEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        IconButton(
                            onClick = onShareQr,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("share_qr_button_${profile.id}")
                        ) {
                            Icon(
                                Icons.Default.QrCode2,
                                contentDescription = "Share via QR Code",
                                tint = PulseCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (!profile.isDefault) {
                        IconButton(
                            onClick = onSetDefault,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Default.StarOutline,
                                contentDescription = "Set Default",
                                tint = TextMutedDark,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (!isGuest) {
                        IconButton(
                            onClick = onEdit,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Edit Profile",
                                tint = PulseCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete Profile",
                            tint = PulseRose,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B132B)
@Composable
fun ProfilesScreenPreview() {
    LazyAssTheme(darkTheme = true) {
        ProfilesScreen(
            state = LazyAssUiState(
                profiles = listOf(
                    PcProfile(
                        id = 1L,
                        name = "Main Workstation",
                        host = "192.168.1.100",
                        isDefault = true
                    ),
                    PcProfile(
                        id = 2L,
                        name = "Gaming Rig",
                        host = "192.168.1.101"
                    )
                ),
                selectedProfile = PcProfile(
                    id = 1L,
                    name = "Main Workstation",
                    host = "192.168.1.100",
                    isDefault = true
                )
            ),
            onSelectProfile = {},
            onSaveProfile = {},
            onDeleteProfile = {},
            onSetDefaultProfile = {}
        )
    }
}

