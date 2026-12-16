package satti.ibraheem.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun ImportBackupTab(
    importInputText: String,
    importPassphrase: String,
    showImportPassphrase: Boolean,
    isEncryptedInput: Boolean,
    parseResult: Result<List<PcProfile>>?,
    replaceAllExisting: Boolean,
    onImportInputChange: (String) -> Unit,
    onImportPassphraseChange: (String) -> Unit,
    onToggleShowImportPassphrase: () -> Unit,
    onPasteFromClipboard: () -> Unit,
    onSelectReplaceAll: (Boolean) -> Unit,
    onConfirmImport: (List<PcProfile>) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
        AdaptiveOverflowPair(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 6.dp,
            stackEndAligned = true
        ) {
            Text(
                text = stringResource(R.string.backup_paste_label),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = TextSecondaryDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
            OutlinedButton(
                onClick = onPasteFromClipboard,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan)
            ) {
                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.backup_paste_button), fontSize = 11.sp, softWrap = false)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = importInputText,
            onValueChange = onImportInputChange,
            placeholder = {
                Text(
                    "{\n  \"app\": \"LazyAss\",\n  \"profiles\": [...]\n}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = TextMutedDark
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 100.dp, max = 150.dp)
                .testTag("import_backup_textfield"),
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = TextPrimaryDark
            ),
            shape = RoundedCornerShape(10.dp),
            colors = backupFieldColors()
        )

        Spacer(modifier = Modifier.height(10.dp))
        if (isEncryptedInput) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = PulseCyan, modifier = Modifier.size(15.dp))
                Text(
                    text = stringResource(R.string.backup_import_encrypted_detected),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            PassphraseTextField(
                value = importPassphrase,
                onValueChange = onImportPassphraseChange,
                label = stringResource(R.string.backup_import_passphrase_label),
                visible = showImportPassphrase,
                testTag = "import_passphrase_input",
                onToggleVisibility = onToggleShowImportPassphrase
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        parseResult?.onSuccess { parsedProfiles ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(PulseEmerald.copy(alpha = 0.15f))
                    .padding(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PulseEmerald, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.backup_valid_found, parsedProfiles.size),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = PulseEmerald
                            )
                        )
                    }
                    Text(
                        text = parsedProfiles.joinToString(", ") { "${it.name} (${it.host})" },
                        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                    )
                }
            }
        }?.onFailure { err ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(PulseRose.copy(alpha = 0.15f))
                    .padding(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = PulseRose, modifier = Modifier.size(16.dp))
                    Text(
                        text = err.localizedMessage ?: stringResource(R.string.backup_invalid_json),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = PulseRose
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.backup_import_mode),
            style = MaterialTheme.typography.labelSmall.copy(
                color = TextMutedDark,
                fontWeight = FontWeight.Bold
            )
        )
        Spacer(modifier = Modifier.height(4.dp))

        ImportModeRadioRow(
            selected = !replaceAllExisting,
            accent = PulseCyan,
            title = stringResource(R.string.backup_merge_title),
            desc = stringResource(R.string.backup_merge_desc),
            onClick = { onSelectReplaceAll(false) }
        )
        ImportModeRadioRow(
            selected = replaceAllExisting,
            accent = PulseRose,
            title = stringResource(R.string.backup_replace_title),
            desc = stringResource(R.string.backup_replace_desc),
            onClick = { onSelectReplaceAll(true) }
        )
    }

    Spacer(modifier = Modifier.height(14.dp))
    val isValid = parseResult?.isSuccess == true
    Button(
        onClick = { parseResult?.getOrNull()?.let(onConfirmImport) },
        enabled = isValid,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("confirm_import_profiles_button"),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (replaceAllExisting) PulseRose else PulseCyan,
            contentColor = if (replaceAllExisting) MaterialTheme.colorScheme.onError else PulseOnCyan,
            disabledContainerColor = PulseCardBgElevated,
            disabledContentColor = TextMutedDark
        )
    ) {
        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isValid) {
                    stringResource(R.string.backup_restore_count, parseResult.getOrNull()?.size ?: 0)
                } else {
                    stringResource(R.string.backup_paste_to_restore)
                },
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ImportModeRadioRow(
    selected: Boolean,
    accent: Color,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(selectedColor = accent)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
            )
        }
    }
}
