package satti.ibraheem.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode

@Stable
internal class RootOverlayState(
    showConnectionDialogState: MutableState<Boolean>,
    showSettingsDialogState: MutableState<Boolean>,
    showProfileEditOverlayState: MutableState<Boolean>,
    editingProfileIdState: MutableState<Long?>,
    showBackupRestoreOverlayState: MutableState<Boolean>,
    qrShareProfileIdState: MutableState<Long?>,
    showQrScanOverlayState: MutableState<Boolean>,
    pendingPowerActionState: MutableState<PowerAction?>,
    pendingConflictPowerActionState: MutableState<PowerAction?>,
    pendingConflictPowerDelayState: MutableIntState,
    pendingConflictEndActionState: MutableState<PowerAction?>,
    pendingConflictEndModeState: MutableState<VlcEndActionMode?>
) {
    var showConnectionDialog by showConnectionDialogState
        private set
    var showSettingsDialog by showSettingsDialogState
        private set
    var showProfileEditOverlay by showProfileEditOverlayState
        private set
    var editingProfileId by editingProfileIdState
        private set
    var showBackupRestoreOverlay by showBackupRestoreOverlayState
        private set
    var qrShareProfileId by qrShareProfileIdState
        private set
    var showQrScanOverlay by showQrScanOverlayState
        private set
    var pendingPowerAction by pendingPowerActionState
        private set
    var pendingConflictPowerAction by pendingConflictPowerActionState
        private set
    var pendingConflictPowerDelay by pendingConflictPowerDelayState
        private set
    var pendingConflictEndAction by pendingConflictEndActionState
        private set
    var pendingConflictEndMode by pendingConflictEndModeState
        private set

    val hasAnyOverlayOpen: Boolean
        get() = showConnectionDialog ||
            showSettingsDialog ||
            showProfileEditOverlay ||
            showBackupRestoreOverlay ||
            qrShareProfileId != null ||
            showQrScanOverlay ||
            pendingPowerAction != null ||
            pendingConflictPowerAction != null ||
            (pendingConflictEndAction != null && pendingConflictEndMode != null)

    fun openConnectionDialog() {
        showConnectionDialog = true
    }

    fun dismissConnectionDialog() {
        showConnectionDialog = false
    }

    fun openSettingsDialog() {
        showSettingsDialog = true
    }

    fun dismissSettingsDialog() {
        showSettingsDialog = false
    }

    fun openAddProfile() {
        editingProfileId = null
        showProfileEditOverlay = true
    }

    fun openEditProfile(profileId: Long) {
        editingProfileId = profileId
        showProfileEditOverlay = true
    }

    fun dismissProfileEdit() {
        showProfileEditOverlay = false
        editingProfileId = null
    }

    fun openBackupRestore() {
        showBackupRestoreOverlay = true
    }

    fun dismissBackupRestore() {
        showBackupRestoreOverlay = false
    }

    fun openQrShare(profileId: Long) {
        qrShareProfileId = profileId
    }

    fun dismissQrShare() {
        qrShareProfileId = null
    }

    fun openQrScan() {
        showQrScanOverlay = true
    }

    fun dismissQrScan() {
        showQrScanOverlay = false
    }

    fun requestPowerAction(action: PowerAction) {
        pendingPowerAction = action
    }

    fun dismissPowerAction() {
        pendingPowerAction = null
    }

    fun requestPowerConflict(action: PowerAction, delayMinutes: Int) {
        pendingConflictPowerAction = action
        pendingConflictPowerDelay = delayMinutes
    }

    fun dismissPowerConflict() {
        pendingConflictPowerAction = null
        pendingConflictPowerDelay = 0
    }

    fun requestVlcEndActionConflict(action: PowerAction, mode: VlcEndActionMode) {
        pendingConflictEndAction = action
        pendingConflictEndMode = mode
    }

    fun dismissVlcEndActionConflict() {
        pendingConflictEndAction = null
        pendingConflictEndMode = null
    }

    fun clearPowerOverlays() {
        pendingPowerAction = null
        pendingConflictPowerAction = null
        pendingConflictPowerDelay = 0
        pendingConflictEndAction = null
        pendingConflictEndMode = null
    }
}

@Composable
internal fun rememberRootOverlayState(): RootOverlayState {
    val showConnectionDialog = rememberSaveable { mutableStateOf(false) }
    val showSettingsDialog = rememberSaveable { mutableStateOf(false) }
    val showProfileEditOverlay = rememberSaveable { mutableStateOf(false) }
    val editingProfileId = rememberSaveable { mutableStateOf<Long?>(null) }
    val showBackupRestoreOverlay = rememberSaveable { mutableStateOf(false) }
    val qrShareProfileId = rememberSaveable { mutableStateOf<Long?>(null) }
    val showQrScanOverlay = rememberSaveable { mutableStateOf(false) }
    val pendingPowerAction = rememberSaveable { mutableStateOf<PowerAction?>(null) }
    val pendingConflictPowerAction = rememberSaveable { mutableStateOf<PowerAction?>(null) }
    val pendingConflictPowerDelay = rememberSaveable { mutableIntStateOf(0) }
    val pendingConflictEndAction = rememberSaveable { mutableStateOf<PowerAction?>(null) }
    val pendingConflictEndMode = rememberSaveable { mutableStateOf<VlcEndActionMode?>(null) }

    return remember(
        showConnectionDialog,
        showSettingsDialog,
        showProfileEditOverlay,
        editingProfileId,
        showBackupRestoreOverlay,
        qrShareProfileId,
        showQrScanOverlay,
        pendingPowerAction,
        pendingConflictPowerAction,
        pendingConflictPowerDelay,
        pendingConflictEndAction,
        pendingConflictEndMode
    ) {
        RootOverlayState(
            showConnectionDialogState = showConnectionDialog,
            showSettingsDialogState = showSettingsDialog,
            showProfileEditOverlayState = showProfileEditOverlay,
            editingProfileIdState = editingProfileId,
            showBackupRestoreOverlayState = showBackupRestoreOverlay,
            qrShareProfileIdState = qrShareProfileId,
            showQrScanOverlayState = showQrScanOverlay,
            pendingPowerActionState = pendingPowerAction,
            pendingConflictPowerActionState = pendingConflictPowerAction,
            pendingConflictPowerDelayState = pendingConflictPowerDelay,
            pendingConflictEndActionState = pendingConflictEndAction,
            pendingConflictEndModeState = pendingConflictEndMode
        )
    }
}
