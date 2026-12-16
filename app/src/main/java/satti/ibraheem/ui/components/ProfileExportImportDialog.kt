package satti.ibraheem.ui.components

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.util.ClipboardUtil
import satti.ibraheem.util.ProfileBackupUtil

@Composable
fun ProfileExportImportDialog(
    profiles: List<PcProfile>,
    onImportProfiles: (List<PcProfile>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var copiedToClipboard by remember { mutableStateOf(false) }

    var encryptBackup by remember { mutableStateOf(true) }
    var exportPassphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showExportPassphrase by remember { mutableStateOf(false) }

    val passphrasesMatch = exportPassphrase == confirmPassphrase
    val encryptedResult = remember(profiles, encryptBackup, exportPassphrase, confirmPassphrase) {
        if (!encryptBackup || exportPassphrase.length < 6 || !passphrasesMatch) null
        else ProfileBackupUtil.exportEncrypted(profiles, exportPassphrase)
    }
    val redactedJsonText = remember(profiles) {
        ProfileBackupUtil.exportToJson(profiles, includeSecrets = false)
    }
    val exportJsonText = if (encryptBackup) encryptedResult?.getOrNull().orEmpty() else redactedJsonText
    val canExport = exportJsonText.isNotBlank()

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
        ClipboardUtil.readText(context)?.let { importInputText = it }
    }

    fun shareExportJson() {
        if (!canExport) return
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "LazyAss PC Profiles Backup")
            putExtra(Intent.EXTRA_TEXT, exportJsonText)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share PC Profiles Backup"))
        }
    }

    val enterState = remember {
        MutableTransitionState(false).apply { targetState = true }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val isNarrow = maxWidth < 380.dp
            val outerPadding = if (isNarrow) 10.dp else 16.dp
            val cardPadding = if (isNarrow) 16.dp else 20.dp

            AnimatedVisibility(
                visibleState = enterState,
                modifier = Modifier.padding(outerPadding),
                enter = fadeIn(tween(200)) + scaleIn(
                    initialScale = 0.94f,
                    animationSpec = tween(220, easing = FastOutSlowInEasing)
                )
            ) {
                Card(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .heightIn(max = (maxHeight * 0.92f).coerceAtMost(640.dp))
                        .animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                        .testTag("profile_backup_dialog"),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                    border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(PulseBorder))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(cardPadding)
                    ) {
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
                                    Text(
                                        text = stringResource(R.string.backup_tab_export),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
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
                                    Text(
                                        text = stringResource(R.string.backup_tab_import),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    AnimatedContent(
                        targetState = selectedTab,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        transitionSpec = {
                            val toRight = targetState > initialState
                            (fadeIn(tween(200)) + slideInHorizontally(
                                tween(220, easing = FastOutSlowInEasing)
                            ) { if (toRight) it / 8 else -it / 8 }) togetherWith
                                (fadeOut(tween(150, easing = FastOutLinearInEasing)) + slideOutHorizontally(
                                    tween(160)
                                ) { if (toRight) -it / 10 else it / 10 }) using
                                SizeTransform(clip = false)
                        },
                        label = "profile_backup_tab_transition"
                    ) { tab ->
                        if (tab == 0) {
                            ExportBackupTab(
                                profileCount = profiles.size,
                                encryptBackup = encryptBackup,
                                exportPassphrase = exportPassphrase,
                                confirmPassphrase = confirmPassphrase,
                                showPassphrase = showExportPassphrase,
                                passphrasesMatch = passphrasesMatch,
                                exportJsonText = exportJsonText,
                                canExport = canExport,
                                copiedToClipboard = copiedToClipboard,
                                onSetEncryptBackup = {
                                    encryptBackup = it
                                    copiedToClipboard = false
                                },
                                onExportPassphraseChange = {
                                    exportPassphrase = it
                                    copiedToClipboard = false
                                },
                                onConfirmPassphraseChange = {
                                    confirmPassphrase = it
                                    copiedToClipboard = false
                                },
                                onToggleShowPassphrase = { showExportPassphrase = !showExportPassphrase },
                                onCopy = ::copyExportJson,
                                onShare = ::shareExportJson
                            )
                        } else {
                            ImportBackupTab(
                                importInputText = importInputText,
                                importPassphrase = importPassphrase,
                                showImportPassphrase = showImportPassphrase,
                                isEncryptedInput = isEncryptedInput,
                                parseResult = parseResult,
                                replaceAllExisting = replaceAllExisting,
                                onImportInputChange = { importInputText = it },
                                onImportPassphraseChange = { importPassphrase = it },
                                onToggleShowImportPassphrase = { showImportPassphrase = !showImportPassphrase },
                                onPasteFromClipboard = ::pasteFromClipboard,
                                onSelectReplaceAll = { replaceAllExisting = it },
                                onConfirmImport = { list ->
                                    onImportProfiles(list, replaceAllExisting)
                                    onDismiss()
                                }
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}
