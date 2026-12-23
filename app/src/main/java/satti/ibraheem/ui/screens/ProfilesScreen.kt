package satti.ibraheem.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.actions.ProfileActions
import satti.ibraheem.ui.components.AdaptiveWeightedRow
import satti.ibraheem.ui.components.ProfileEditDialog
import satti.ibraheem.ui.components.ProfileExportImportDialog
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.QrShareDialog
import satti.ibraheem.ui.components.profile.EmptyProfilesCard
import satti.ibraheem.ui.components.profile.PcProfileItemCard
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.ui.theme.LocalLazyAssColors
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
fun ProfilesScreen(
    state: LazyAssUiState,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
    onOpenAddProfile: (() -> Unit)? = null,
    onOpenEditProfile: ((PcProfile) -> Unit)? = null,
    onOpenQrScan: (() -> Unit)? = null
) {
    var showEditDialog by rememberSaveable { mutableStateOf(false) }
    var showBackupRestoreDialog by rememberSaveable { mutableStateOf(false) }
    var showQrScanDialog by rememberSaveable { mutableStateOf(false) }
    var qrShareProfileId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingProfileId by rememberSaveable { mutableStateOf<Long?>(null) }

    val editingProfile = remember(editingProfileId, state.profiles) {
        editingProfileId?.let { id -> state.profiles.find { it.id == id } }
    }
    val qrShareProfile = remember(qrShareProfileId, state.profiles) {
        qrShareProfileId?.let { id -> state.profiles.find { it.id == id } }
    }
    val selectedIsNonAdmin = !state.deviceRole.equals("admin", ignoreCase = true)
    val canEditCurrentProfile = editingProfile == null ||
        (!editingProfile.isGuest && !(editingProfile.id == state.selectedProfile?.id && selectedIsNonAdmin))
    val canShareQrProfile = qrShareProfile != null &&
        !qrShareProfile.isGuest &&
        !(qrShareProfile.id == state.selectedProfile?.id && selectedIsNonAdmin)

    LaunchedEffect(canEditCurrentProfile, canShareQrProfile) {
        if (!canEditCurrentProfile) {
            editingProfileId = null
            showEditDialog = false
        }
        if (!canShareQrProfile) {
            qrShareProfileId = null
        }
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
                    text = stringResource(R.string.profiles_header),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                )
                Text(
                    text = stringResource(R.string.profiles_count, state.profiles.size),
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
                    contentDescription = stringResource(R.string.profiles_backup_cd),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (state.profiles.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))

            // Primary Action Bar: Scan QR (primary) and Manual Add
            AdaptiveWeightedRow(
                weights = listOf(1.25f, 1f),
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 8.dp,
                verticalSpacing = 8.dp
            ) {
                Button(
                    onClick = {
                        if (onOpenQrScan != null) {
                            onOpenQrScan()
                        } else {
                            showQrScanDialog = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = PulseOnCyan
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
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
                        text = stringResource(R.string.profiles_scan_qr),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (onOpenAddProfile != null) {
                            onOpenAddProfile()
                        } else {
                            editingProfileId = null
                            showEditDialog = true
                        }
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
                        contentDescription = stringResource(R.string.profiles_add_cd),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.profiles_empty_add_manual),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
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
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                EmptyProfilesCard(
                    isDark = isDark,
                    isSimulatedMode = state.isSimulatedMode,
                    onScanQr = {
                        if (onOpenQrScan != null) {
                            onOpenQrScan()
                        } else {
                            showQrScanDialog = true
                        }
                    },
                    onAddManually = {
                        if (onOpenAddProfile != null) {
                            onOpenAddProfile()
                        } else {
                            editingProfileId = null
                            showEditDialog = true
                        }
                    },
                    onTryDemo = actions.onTryDemo,
                    onExitDemo = actions.onExitDemo
                )
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val columns = if (maxWidth >= 680.dp) 2 else 1
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.profiles, key = { it.id }) { profile ->
                        val isSelected = state.selectedProfile?.id == profile.id
                        val isGuestProfile = profile.isGuest || (isSelected && selectedIsNonAdmin)

                        PcProfileItemCard(
                            profile = profile,
                            isSelected = isSelected,
                            isGuest = isGuestProfile,
                            onSelect = { actions.onSelectProfile(profile) },
                            onEdit = {
                                if (!isGuestProfile) {
                                    if (onOpenEditProfile != null) {
                                        onOpenEditProfile(profile)
                                    } else {
                                        editingProfileId = profile.id
                                        showEditDialog = true
                                    }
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

    if (showEditDialog && canEditCurrentProfile) {
        ProfileEditDialog(
            initialProfile = editingProfile,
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

    if (qrShareProfile != null && canShareQrProfile) {
        QrShareDialog(
            profile = qrShareProfile,
            onDismiss = { qrShareProfileId = null }
        )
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

