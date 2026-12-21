package satti.ibraheem.ui.components.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import satti.ibraheem.R
import satti.ibraheem.model.LogLevel
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.actions.SettingsActions
import satti.ibraheem.ui.components.DialogSizing
import satti.ibraheem.ui.components.LoggingDialog
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.QrShareDialog
import satti.ibraheem.ui.components.standardDialogWidth
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppLogger

@Composable
internal fun SettingsModalHosts(
    effectiveProfile: PcProfile?,
    deviceRole: String,
    logLevel: LogLevel,
    actions: SettingsActions,
    showEditNameDialog: Boolean,
    editedDeviceName: String,
    onEditedDeviceNameChange: (String) -> Unit,
    onDismissEditNameDialog: () -> Unit,
    showQrShareDialog: Boolean,
    onDismissQrShareDialog: () -> Unit,
    showQrScanDialog: Boolean,
    onDismissQrScanDialog: () -> Unit,
    showLoggingDialog: Boolean,
    onDismissLoggingDialog: () -> Unit
) {
    if (showEditNameDialog) {
        AlertDialog(
            onDismissRequest = onDismissEditNameDialog,
            properties = DialogSizing.UnconstrainedWidthProperties,
            modifier = Modifier
                .standardDialogWidth()
                .testTag("edit_device_name_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.settings_edit_device_name_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
            },
            text = {
                OutlinedTextField(
                    value = editedDeviceName,
                    onValueChange = onEditedDeviceNameChange,
                    label = { Text(stringResource(R.string.settings_device_friendly_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_device_name_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PulseCyan,
                        unfocusedBorderColor = PulseBorder,
                        focusedTextColor = TextPrimaryDark,
                        unfocusedTextColor = TextPrimaryDark
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editedDeviceName.isNotBlank()) {
                            actions.onUpdateDeviceName(editedDeviceName.trim())
                        }
                        onDismissEditNameDialog()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = PulseOnCyan
                    )
                ) {
                    Text(stringResource(R.string.common_save), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onDismissEditNameDialog) {
                    Text(stringResource(R.string.common_cancel), color = TextSecondaryDark)
                }
            }
        )
    }

    if (showQrShareDialog &&
        effectiveProfile != null &&
        !effectiveProfile.isGuest &&
        deviceRole.equals("admin", ignoreCase = true)
    ) {
        QrShareDialog(
            profile = effectiveProfile,
            onDismiss = onDismissQrShareDialog
        )
    }

    if (showQrScanDialog) {
        QrScanDialog(
            onQrScanned = { payload ->
                onDismissQrScanDialog()
                actions.onScanQr(payload)
            },
            onDismiss = onDismissQrScanDialog
        )
    }

    AnimatedVisibility(
        visible = showLoggingDialog,
        enter = fadeIn(tween(200)) + slideInVertically(
            animationSpec = tween(250, easing = FastOutSlowInEasing)
        ) { it / 10 },
        exit = fadeOut(tween(170)) + slideOutVertically(
            animationSpec = tween(190, easing = FastOutLinearInEasing)
        ) { it / 10 }
    ) {
        val appLogs by AppLogger.logs.collectAsStateWithLifecycle()
        LoggingDialog(
            logs = appLogs,
            currentLogLevel = logLevel,
            onClearLogs = actions.onClearLogs,
            onDismiss = onDismissLoggingDialog
        )
    }
}
