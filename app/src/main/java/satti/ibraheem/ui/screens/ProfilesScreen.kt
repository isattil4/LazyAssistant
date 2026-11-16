package satti.ibraheem.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import satti.ibraheem.ui.theme.LocalLazyAssColors
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.actions.ProfileActions
import satti.ibraheem.ui.components.ProfileEditDialog
import satti.ibraheem.ui.components.ProfileExportImportDialog
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.QrShareDialog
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
    actions: ProfileActions,
    modifier: Modifier = Modifier
) {
    var showEditDialog by rememberSaveable { mutableStateOf(false) }
    var showBackupRestoreDialog by rememberSaveable { mutableStateOf(false) }
    var showQrScanDialog by rememberSaveable { mutableStateOf(false) }
    var qrShareProfileId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingProfileId by rememberSaveable { mutableStateOf<Long?>(null) }
    var autoScanOnOpen by rememberSaveable { mutableStateOf(false) }

    val editingProfile = remember(editingProfileId, state.profiles) {
        editingProfileId?.let { id -> state.profiles.find { it.id == id } }
    }
    val qrShareProfile = remember(qrShareProfileId, state.profiles) {
        qrShareProfileId?.let { id -> state.profiles.find { it.id == id } }
    }

    val isDark = LocalLazyAssColors.current.isDark

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Target Computers Section Header with Backup/Restore icon action
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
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

            FilledTonalIconButton(
                onClick = { showBackupRestoreDialog = true },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = PulseCardBgElevated,
                    contentColor = PulseCyan
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("backup_restore_profiles_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Backup,
                    contentDescription = "Backup or Restore Profiles",
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (state.profiles.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))

            // Primary Action Bar: Scan QR (primary), Scan LAN, and Manual Add
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { showQrScanDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = if (isDark) Color.Black else Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .heightIn(min = 48.dp)
                        .testTag("scan_qr_button")
                ) {
                    Icon(
                        Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Scan QR",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = {
                        editingProfileId = null
                        autoScanOnOpen = true
                        showEditDialog = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                    border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("scan_lan_button")
                ) {
                    Icon(
                        Icons.Default.Radar,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Scan LAN",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = {
                        editingProfileId = null
                        autoScanOnOpen = false
                        showEditDialog = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimaryDark),
                    border = BorderStroke(1.dp, PulseBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("add_pc_button")
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "Add PC Manually",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Add",
                        fontWeight = FontWeight.SemiBold,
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
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("empty_profiles_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = BorderStroke(1.dp, PulseBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(PulseCyan.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Computer,
                                contentDescription = null,
                                tint = PulseCyan,
                                modifier = Modifier.size(28.dp)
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
                            text = "Pair a PC quickly by scanning its Server QR code, discovering it on your LAN, or entering its address manually.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondaryDark,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Button(
                            onClick = { showQrScanDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PulseCyan,
                                contentColor = if (isDark) Color.Black else Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("scan_qr_button")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan Server QR", fontWeight = FontWeight.Bold)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    editingProfileId = null
                                    autoScanOnOpen = true
                                    showEditDialog = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                                border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("scan_lan_button")
                            ) {
                                Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Scan LAN", fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    editingProfileId = null
                                    autoScanOnOpen = false
                                    showEditDialog = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimaryDark),
                                border = BorderStroke(1.dp, PulseBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("add_pc_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Manually", fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columns = if (maxWidth >= 680.dp) 2 else 1
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.profiles, key = { it.id }) { profile ->
                        val isSelected = state.selectedProfile?.id == profile.id
                        val isGuestProfile = profile.isGuest || (isSelected && state.deviceRole.equals("guest", ignoreCase = true))

                        PcProfileItemCard(
                            profile = profile,
                            isSelected = isSelected,
                            isGuest = isGuestProfile,
                            onSelect = { actions.onSelectProfile(profile) },
                            onEdit = {
                                if (!isGuestProfile) {
                                    editingProfileId = profile.id
                                    autoScanOnOpen = false
                                    showEditDialog = true
                                }
                            },
                            onShareQr = {
                                if (!isGuestProfile) {
                                    qrShareProfileId = profile.id
                                }
                            },
                            onDelete = { actions.onDeleteProfile(profile) },
                            onSetDefault = { actions.onSetDefaultProfile(profile) }
                        )
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        ProfileEditDialog(
            initialProfile = editingProfile,
            autoStartScan = autoScanOnOpen,
            onSave = { savedProfile ->
                actions.onSaveProfile(savedProfile)
                showEditDialog = false
            },
            onDismiss = { showEditDialog = false }
        )
    }

    if (showBackupRestoreDialog) {
        ProfileExportImportDialog(
            profiles = state.profiles,
            onImportProfiles = { imported, replace ->
                actions.onImportProfiles(imported, replace)
            },
            onDismiss = { showBackupRestoreDialog = false }
        )
    }

    if (showQrScanDialog) {
        QrScanDialog(
            onQrScanned = { payload ->
                actions.onScanQr(payload)
                showQrScanDialog = false
            },
            onDismiss = { showQrScanDialog = false }
        )
    }

    if (qrShareProfile != null) {
        QrShareDialog(
            profile = qrShareProfile,
            onDismiss = { qrShareProfileId = null }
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
                            text = "${profile.host}:${profile.agentPort}",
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

                // Action Buttons: Share QR, Default, Edit, Delete (48dp touch targets)
                Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    if (!isGuest) {
                        IconButton(
                            onClick = onShareQr,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("share_qr_button_${profile.id}")
                        ) {
                            Icon(
                                Icons.Default.QrCode2,
                                contentDescription = "Share via QR Code",
                                tint = PulseCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (!profile.isDefault) {
                        IconButton(
                            onClick = onSetDefault,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                Icons.Default.StarOutline,
                                contentDescription = "Set Default",
                                tint = TextMutedDark,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (!isGuest) {
                        IconButton(
                            onClick = onEdit,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Edit Profile",
                                tint = PulseCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete Profile",
                            tint = PulseRose,
                            modifier = Modifier.size(20.dp)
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
            actions = ProfileActions(
                onSelectProfile = {},
                onSaveProfile = {},
                onDeleteProfile = {},
                onSetDefaultProfile = {}
            )
        )
    }
}

