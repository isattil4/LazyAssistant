package satti.ibraheem.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun backupFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = PulseCardBgElevated,
    unfocusedContainerColor = PulseCardBgElevated,
    focusedBorderColor = PulseCyan,
    unfocusedBorderColor = PulseBorder,
    focusedTextColor = TextPrimaryDark,
    unfocusedTextColor = TextPrimaryDark
)

@Composable
internal fun PassphraseTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    testTag: String,
    onToggleVisibility: (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = onToggleVisibility?.let { toggle ->
            {
                IconButton(onClick = toggle) {
                    Icon(
                        imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = stringResource(R.string.backup_toggle_visibility_cd),
                        tint = TextMutedDark
                    )
                }
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        colors = backupFieldColors()
    )
}

@Composable
internal fun ExportBackupTab(
    profileCount: Int,
    encryptBackup: Boolean,
    exportPassphrase: String,
    confirmPassphrase: String,
    showPassphrase: Boolean,
    passphrasesMatch: Boolean,
    exportJsonText: String,
    canExport: Boolean,
    copiedToClipboard: Boolean,
    onSetEncryptBackup: (Boolean) -> Unit,
    onExportPassphraseChange: (String) -> Unit,
    onConfirmPassphraseChange: (String) -> Unit,
    onToggleShowPassphrase: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
        Text(
            text = stringResource(R.string.backup_ready_count, profileCount),
            style = MaterialTheme.typography.bodyMedium.copy(
                color = TextPrimaryDark,
                fontWeight = FontWeight.SemiBold
            )
        )
        Spacer(modifier = Modifier.height(8.dp))

        AdaptiveWeightedRow(
            weights = listOf(1f, 1f),
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp
        ) {
            OutlinedButton(
                onClick = { onSetEncryptBackup(true) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("export_mode_encrypted_button"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (encryptBackup) PulseCyan.copy(alpha = 0.16f) else Color.Transparent,
                    contentColor = if (encryptBackup) PulseCyan else TextSecondaryDark
                )
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.backup_mode_encrypted),
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = { onSetEncryptBackup(false) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("export_mode_redacted_button"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (!encryptBackup) PulseCyan.copy(alpha = 0.16f) else Color.Transparent,
                    contentColor = if (!encryptBackup) PulseCyan else TextSecondaryDark
                )
            ) {
                Text(
                    text = stringResource(R.string.backup_mode_redacted),
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(
                if (encryptBackup) R.string.backup_encrypted_hint else R.string.backup_redacted_hint
            ),
            style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
        )

        if (encryptBackup) {
            Spacer(modifier = Modifier.height(8.dp))
            PassphraseTextField(
                value = exportPassphrase,
                onValueChange = onExportPassphraseChange,
                label = stringResource(R.string.backup_passphrase_label),
                visible = showPassphrase,
                testTag = "export_passphrase_input",
                onToggleVisibility = onToggleShowPassphrase
            )
            Spacer(modifier = Modifier.height(6.dp))
            PassphraseTextField(
                value = confirmPassphrase,
                onValueChange = onConfirmPassphraseChange,
                label = stringResource(R.string.backup_passphrase_confirm_label),
                visible = showPassphrase,
                testTag = "export_passphrase_confirm_input"
            )
            if (confirmPassphrase.isNotEmpty() && !passphrasesMatch) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.backup_passphrase_mismatch),
                    style = MaterialTheme.typography.labelSmall.copy(color = PulseRose)
                )
            } else if (exportPassphrase.length < 6) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.backup_passphrase_short),
                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                )
            }
        }

        if (canExport) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 80.dp, max = 180.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PulseCardBgElevated)
                    .border(1.dp, PulseBorder, RoundedCornerShape(10.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = exportJsonText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = PulseCyan
                    )
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
    AdaptiveWeightedRow(
        weights = listOf(1f, 1f),
        modifier = Modifier.fillMaxWidth(),
        horizontalSpacing = 10.dp,
        verticalSpacing = 8.dp
    ) {
        OutlinedButton(
            onClick = onCopy,
            enabled = canExport,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("copy_backup_json_button"),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan)
        ) {
            Icon(
                imageVector = if (copiedToClipboard) Icons.Default.Check else Icons.Default.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(if (copiedToClipboard) R.string.backup_copied else R.string.backup_copy_json),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            onClick = onShare,
            enabled = canExport,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("share_backup_json_button"),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PulseCyan,
                contentColor = PulseOnCyan
            )
        ) {
            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.backup_share),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
}
