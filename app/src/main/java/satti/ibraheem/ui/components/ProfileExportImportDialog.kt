package satti.ibraheem.ui.components

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import satti.ibraheem.R
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.ClipboardUtil
import satti.ibraheem.util.ProfileBackupUtil

@Composable
fun ProfileExportImportDialog(
    profiles: List<PcProfile>,
    onImportProfiles: (List<PcProfile>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Export, 1 = Import
    var copiedToClipboard by remember { mutableStateOf(false) }

    // Export security state: encrypted with passphrase OR secret-redacted (never cleartext secrets)
    var encryptBackup by remember { mutableStateOf(true) }
    var exportPassphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showExportPassphrase by remember { mutableStateOf(false) }

    val passphrasesMatch = exportPassphrase == confirmPassphrase
    val encryptedResult = remember(profiles, encryptBackup, exportPassphrase, confirmPassphrase) {
        if (!encryptBackup) null
        else if (exportPassphrase.length < 6 || !passphrasesMatch) null
        else ProfileBackupUtil.exportEncrypted(profiles, exportPassphrase)
    }

    val redactedJsonText = remember(profiles) {
        ProfileBackupUtil.exportToJson(profiles, includeSecrets = false)
    }

    val exportJsonText = if (encryptBackup) {
        encryptedResult?.getOrNull() ?: ""
    } else {
        redactedJsonText
    }
    val canExport = exportJsonText.isNotBlank()

    // Import State
    var importInputText by remember { mutableStateOf("") }
    var importPassphrase by remember { mutableStateOf("") }
    var showImportPassphrase by remember { mutableStateOf(false) }
    var replaceAllExisting by remember { mutableStateOf(false) }

    val isEncryptedInput = remember(importInputText) {
        ProfileBackupUtil.isEncryptedBackup(importInputText)
    }

    val parseResult = remember(importInputText, importPassphrase) {
        if (importInputText.trim().isEmpty()) null
        else ProfileBackupUtil.parseFromJson(importInputText, importPassphrase.ifEmpty { null })
    }

    fun copyExportJson() {
        if (!canExport) return
        ClipboardUtil.copyText(context, "LazyAss Profiles Backup", exportJsonText)
        copiedToClipboard = true
    }

    fun pasteFromClipboard() {
        ClipboardUtil.readText(context)?.let {
            importInputText = it
        }
    }

    fun shareExportJson() {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "LazyAss PC Profiles Backup")
            putExtra(Intent.EXTRA_TEXT, exportJsonText)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share PC Profiles Backup"))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .heightIn(max = (maxHeight * 0.92f).coerceAtMost(640.dp))
                    .testTag("profile_backup_dialog"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(PulseBorder))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    // Header Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.backup_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = PulseCyan,
                                    letterSpacing = 1.sp
                                )
                            )
                            Text(
                                text = stringResource(R.string.backup_subtitle),
                                style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.backup_close_cd),
                                tint = TextMutedDark
                            )
                        }
                    }

                Spacer(modifier = Modifier.height(14.dp))

                // Tabs: Export / Import
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = PulseCardBgElevated,
                    contentColor = PulseCyan,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = PulseCyan
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(stringResource(R.string.backup_tab_export), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(stringResource(R.string.backup_tab_import), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // TAB 0: EXPORT
                if (selectedTab == 0) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = stringResource(R.string.backup_ready_count, profiles.size),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    encryptBackup = true
                                    copiedToClipboard = false
                                },
                                modifier = Modifier
                                    .weight(1f)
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
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    encryptBackup = false
                                    copiedToClipboard = false
                                },
                                modifier = Modifier
                                    .weight(1f)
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
                            val vis = if (showExportPassphrase) VisualTransformation.None else PasswordVisualTransformation()
                            OutlinedTextField(
                                value = exportPassphrase,
                                onValueChange = {
                                    exportPassphrase = it
                                    copiedToClipboard = false
                                },
                                label = { Text(stringResource(R.string.backup_passphrase_label), fontSize = 12.sp) },
                                singleLine = true,
                                visualTransformation = vis,
                                trailingIcon = {
                                    IconButton(onClick = { showExportPassphrase = !showExportPassphrase }) {
                                        Icon(
                                            imageVector = if (showExportPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = stringResource(R.string.backup_toggle_visibility_cd),
                                            tint = TextMutedDark
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("export_passphrase_input"),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = PulseCardBgElevated,
                                    unfocusedContainerColor = PulseCardBgElevated,
                                    focusedBorderColor = PulseCyan,
                                    unfocusedBorderColor = PulseBorder,
                                    focusedTextColor = TextPrimaryDark,
                                    unfocusedTextColor = TextPrimaryDark
                                )
                            )

                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = confirmPassphrase,
                                onValueChange = {
                                    confirmPassphrase = it
                                    copiedToClipboard = false
                                },
                                label = { Text(stringResource(R.string.backup_passphrase_confirm_label), fontSize = 12.sp) },
                                singleLine = true,
                                visualTransformation = vis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("export_passphrase_confirm_input"),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = PulseCardBgElevated,
                                    unfocusedContainerColor = PulseCardBgElevated,
                                    focusedBorderColor = PulseCyan,
                                    unfocusedBorderColor = PulseBorder,
                                    focusedTextColor = TextPrimaryDark,
                                    unfocusedTextColor = TextPrimaryDark
                                )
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
                            // Monospaced JSON Preview Box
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { copyExportJson() },
                            enabled = canExport,
                            modifier = Modifier
                                .weight(1f)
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
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = { shareExportJson() },
                            enabled = canExport,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("share_backup_json_button"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PulseCyan,
                                contentColor = PulseOnCyan
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.backup_share),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // TAB 1: IMPORT
                if (selectedTab == 1) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.backup_paste_label),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = TextSecondaryDark,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                            OutlinedButton(
                                onClick = { pasteFromClipboard() },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan)
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.backup_paste_button), fontSize = 11.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        OutlinedTextField(
                            value = importInputText,
                            onValueChange = { importInputText = it },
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
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = PulseCardBgElevated,
                                unfocusedContainerColor = PulseCardBgElevated,
                                focusedBorderColor = PulseCyan,
                                unfocusedBorderColor = PulseBorder
                            )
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
                            OutlinedTextField(
                                value = importPassphrase,
                                onValueChange = { importPassphrase = it },
                                label = { Text(stringResource(R.string.backup_import_passphrase_label), fontSize = 12.sp) },
                                singleLine = true,
                                visualTransformation = if (showImportPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showImportPassphrase = !showImportPassphrase }) {
                                        Icon(
                                            imageVector = if (showImportPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = stringResource(R.string.backup_toggle_visibility_cd),
                                            tint = TextMutedDark
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("import_passphrase_input"),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = PulseCardBgElevated,
                                    unfocusedContainerColor = PulseCardBgElevated,
                                    focusedBorderColor = PulseCyan,
                                    unfocusedBorderColor = PulseBorder,
                                    focusedTextColor = TextPrimaryDark,
                                    unfocusedTextColor = TextPrimaryDark
                                )
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        // Live Validation Feedback
                        if (parseResult != null) {
                            parseResult.onSuccess { parsedProfiles ->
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
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = PulseEmerald,
                                                modifier = Modifier.size(16.dp)
                                            )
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
                            }.onFailure { err ->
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
                                        Icon(
                                            Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = PulseRose,
                                            modifier = Modifier.size(16.dp)
                                        )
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
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Import Mode Selection
                        Text(
                            text = stringResource(R.string.backup_import_mode),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = TextMutedDark,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .selectable(
                                    selected = !replaceAllExisting,
                                    role = Role.RadioButton,
                                    onClick = { replaceAllExisting = false }
                                )
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = !replaceAllExisting,
                                onClick = { replaceAllExisting = false },
                                colors = RadioButtonDefaults.colors(selectedColor = PulseCyan)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.backup_merge_title),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = stringResource(R.string.backup_merge_desc),
                                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .selectable(
                                    selected = replaceAllExisting,
                                    role = Role.RadioButton,
                                    onClick = { replaceAllExisting = true }
                                )
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = replaceAllExisting,
                                onClick = { replaceAllExisting = true },
                                colors = RadioButtonDefaults.colors(selectedColor = PulseRose)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.backup_replace_title),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = stringResource(R.string.backup_replace_desc),
                                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val isValid = parseResult?.isSuccess == true
                    Button(
                        onClick = {
                            val list = parseResult?.getOrNull() ?: return@Button
                            onImportProfiles(list, replaceAllExisting)
                            onDismiss()
                        },
                        enabled = isValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("confirm_import_profiles_button"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (replaceAllExisting) PulseRose else PulseCyan,
                            contentColor = if (replaceAllExisting) Color.White else PulseOnCyan,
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
        }
        }
    }
}
