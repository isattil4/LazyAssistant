package satti.ibraheem.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.CompanionScriptConstants
import java.io.File

@Composable
fun ExportConfiguredScriptDialog(
    profile: PcProfile,
    onDismiss: () -> Unit
) {
    if (profile.isGuest) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            onDismiss()
        }
        return
    }

    val context = LocalContext.current
    var copiedLabel by remember { mutableStateOf<String?>(null) }
    val tailoredScript = remember(profile) {
        CompanionScriptConstants.generateConfiguredScript(profile)
    }

    val isStrictE2ee = profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()
    val isTokenAuth = !isStrictE2ee && profile.authToken.isNotBlank()

    fun copyText(label: String, text: String, toastMsg: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        copiedLabel = label
        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
    }

    fun shareScript() {
        try {
            val file = File(context.cacheDir, "lazy_assistant_server.py")
            file.writeText(tailoredScript)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/x-python"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    "Lazy Assistant Pre-Configured Server Script (${profile.name})"
                )
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Pre-configured Lazy Assistant companion server script for ${profile.name} (${profile.host}:${profile.agentPort}).\nSave as 'lazy_assistant_server.py' and run:\npython lazy_assistant_server.py"
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Export Server Script (.py)"))
        } catch (_: Exception) {
            copyText("script_full", tailoredScript, "Copied pre-configured script to clipboard")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("export_script_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PulseCyan.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column {
                    Text(
                        text = "Export Server Script",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = "Pre-loaded for ${profile.name}",
                        style = MaterialTheme.typography.bodySmall.copy(color = PulseCyan)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Persistent Configuration Badges
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isStrictE2ee) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseEmerald.copy(alpha = 0.2f))
                                .border(
                                    0.8.dp,
                                    PulseEmerald.copy(alpha = 0.5f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = PulseEmerald,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "E2EE PRE-LOADED",
                                    fontSize = 10.sp,
                                    color = PulseEmerald,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else if (isTokenAuth) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseCyan.copy(alpha = 0.2f))
                                .border(
                                    0.8.dp,
                                    PulseCyan.copy(alpha = 0.5f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.Key,
                                    contentDescription = null,
                                    tint = PulseCyan,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "TOKEN PRE-LOADED",
                                    fontSize = 10.sp,
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseEmerald.copy(alpha = 0.15f))
                                .border(
                                    0.8.dp,
                                    PulseEmerald.copy(alpha = 0.4f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.LockOpen,
                                    contentDescription = null,
                                    tint = PulseEmerald,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "OPEN LAN PRE-CONFIGURED",
                                    fontSize = 10.sp,
                                    color = PulseEmerald,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(PulseCardBgElevated)
                            .border(0.8.dp, PulseBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "PORT ${profile.agentPort}",
                            fontSize = 10.sp,
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(PulseCardBgElevated)
                            .border(0.8.dp, PulseBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "VLC ${profile.vlcPort}",
                            fontSize = 10.sp,
                            color = PulseAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (profile.vlcPassword.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseAmber.copy(alpha = 0.2f))
                                .border(
                                    0.8.dp,
                                    PulseAmber.copy(alpha = 0.5f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "VLC PASS PRE-LOADED",
                                fontSize = 10.sp,
                                color = PulseAmber,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(PulseCardBgElevated)
                            .border(0.8.dp, PulseBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = profile.osType.name,
                            fontSize = 10.sp,
                            color = TextMutedDark,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Text(
                    text = "This tailored script comes ready to run with your chosen port, VLC port (${profile.vlcPort}), auth tokens, encryption keys, and VLC credentials embedded. You won't need to pass command line arguments on your PC.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = TextSecondaryDark,
                        lineHeight = 17.sp
                    )
                )

                // Launch Command Box
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "RUN COMMAND ON PC",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        copyText(
                                            "launch_cmd",
                                            "python lazy_assistant_server.py",
                                            "Copied launch command"
                                        )
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (copiedLabel == "launch_cmd") Icons.Default.Done else Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        tint = if (copiedLabel == "launch_cmd") PulseEmerald else PulseCyan,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = if (copiedLabel == "launch_cmd") "Copied" else "Copy",
                                        fontSize = 10.sp,
                                        color = if (copiedLabel == "launch_cmd") PulseEmerald else PulseCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseCardBg)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "python lazy_assistant_server.py",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = PulseEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Script Configuration Preview Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "PRE-LOADED PARAMETERS",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseCyan,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(PulseCardBg)
                                .padding(8.dp)
                        ) {
                            val previewLines =
                                tailoredScript.lineSequence().take(12).joinToString("\n")
                            Text(
                                text = previewLines,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = TextMutedDark,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }

                // Action buttons: Export File & Copy Script
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { shareScript() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PulseCyan,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_script_file_button")
                    ) {
                        Icon(
                            Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export .py", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            copyText(
                                "script_full",
                                tailoredScript,
                                "Full tailored script copied to clipboard"
                            )
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            PulseCyan.copy(alpha = 0.6f)
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("copy_tailored_script_button")
                    ) {
                        Icon(
                            imageVector = if (copiedLabel == "script_full") Icons.Default.Done else Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (copiedLabel == "script_full") "Copied!" else "Copy Script",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCardBgElevated,
                    contentColor = TextPrimaryDark
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Close")
            }
        }
    )
}
