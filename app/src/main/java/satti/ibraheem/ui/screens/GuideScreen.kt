package satti.ibraheem.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.DeskPulseViewModel
import androidx.compose.material.icons.filled.AutoAwesome
import java.io.File

enum class GuideTab(val title: String, val icon: ImageVector) {
    SECURITY("Security", Icons.Default.Security),
    COMPANION("PC Server", Icons.Default.Terminal),
    VLC("VLC Player", Icons.Default.OndemandVideo),
    FEATURES("Features", Icons.Default.AutoAwesome)
}

@Composable
fun GuideScreen() {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(GuideTab.SECURITY) }
    var copiedItem by remember { mutableStateOf<String?>(null) }

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        copiedItem = label
    }

    fun shareScriptFile() {
        try {
            val scriptFile = File(context.cacheDir, "lazy_assistant_server.py")
            scriptFile.writeText(DeskPulseViewModel.PYTHON_COMPANION_SCRIPT)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                scriptFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/x-python"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    "Lazy Assistant PC Companion Server (lazy_assistant_server.py)"
                )
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Here is the PC companion server script for Lazy Assistant. Run it on your PC with:\npython lazy_assistant_server.py"
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Python Server Script"))
        } catch (_: Exception) {
            copyToClipboard("server_py", DeskPulseViewModel.PYTHON_COMPANION_SCRIPT)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "SETUP & COMPANION GUIDE",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                )
                Text(
                    text = "Complete guide for connection modes, encryption, and PC integration",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                )
            }
        }

        // Tab Selector Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PulseCardBgElevated)
                    .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                GuideTab.values().forEach { tab ->
                    val isSelected = selectedTab == tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.22f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (isSelected) PulseCyan.copy(alpha = 0.6f) else Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { selectedTab = tab }
                            .padding(vertical = 8.dp, horizontal = 2.dp)
                            .testTag("guide_tab_${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = if (isSelected) PulseCyan else TextMutedDark,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = tab.title,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isSelected) PulseCyan else TextSecondaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // TAB CONTENT
        when (selectedTab) {
            GuideTab.SECURITY -> {
                // Section: Connection Security Overview
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("security_overview_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseCyan.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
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
                                        Icons.Default.Security,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Connection Security Modes",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Choose the right balance of speed and security",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "Lazy Assistant supports 3 distinct connection security tiers. You can switch between them at any time per PC in Profile Settings:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // 3-Tiers Comparison Box
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SecurityTierRow(
                                    badge = "NON-SECURE",
                                    badgeColor = PulseEmerald,
                                    title = "Open Local LAN (Default)",
                                    desc = "Plain HTTP JSON, zero credentials needed. Zero setup, fastest execution (<5ms)."
                                )
                                SecurityTierRow(
                                    badge = "TOKEN AUTH",
                                    badgeColor = PulseCyan,
                                    title = "Bearer Token & HMAC-SHA256",
                                    desc = "Authenticates requests and signs payloads to reject unauthorized control calls."
                                )
                                SecurityTierRow(
                                    badge = "E2EE AES-256",
                                    badgeColor = PulseAmber,
                                    title = "End-to-End Encrypted",
                                    desc = "AES-256-GCM AEAD encryption. Zero plaintext commands on the network."
                                )
                            }

                            // Mode Mismatch Notification Note
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(PulseAmber.copy(alpha = 0.12f))
                                    .border(
                                        1.dp,
                                        PulseAmber.copy(alpha = 0.35f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = PulseAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Automatic Mismatch Detection: If the app and PC use different modes (e.g. PC in E2EE mode, app in Open LAN), the server immediately rejects requests and Lazy Assistant shows an alert banner with a 1-tap 'Edit PC Profile' button.",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextSecondaryDark,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // MODE 1: Non-Secure Connection (Detailed Guide)
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("non_secure_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseEmerald.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(PulseEmerald.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.LockOpen,
                                        contentDescription = null,
                                        tint = PulseEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Mode 1: Non-Secure Connection (Open LAN)",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Quickest setup for trusted home Wi-Fi networks",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseEmerald)
                                    )
                                }
                            }

                            Text(
                                text = "• How it works: Commands are sent as plain JSON over local HTTP. No authentication tokens, HMAC signatures, or encryption keys are required.\n• When to use: When your phone and PC are connected to your private, password-protected home Wi-Fi.\n• Android Cleartext Traffic: Already enabled in Lazy Assistant's manifest, so unencrypted local connections (e.g. http://192.168.1.xxx:5000) will never be blocked by Android OS.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // Command Snippet Box
                            CodeSnippetBox(
                                title = "# Run on PC in Non-Secure Mode:",
                                code = "python lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "non_secure_cmd",
                                        "python lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "non_secure_cmd"
                            )

                            // App Setup Steps
                            GuideStepItem(
                                number = "✓",
                                title = "App Setup",
                                description = "In Lazy Assistant > Target PCs > Edit Profile > Select 'Non-Secure (Open LAN)' and tap Save. You're ready to control!"
                            )
                        }
                    }
                }

                // MODE 2: Token Authentication Guide
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("token_auth_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseCyan.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(PulseCyan.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Key,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Mode 2: Token Authentication & HMAC",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Prevents unauthorized control and replay attacks",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseCyan)
                                    )
                                }
                            }

                            Text(
                                text = "• Header Authentication: Lazy Assistant attaches 'Authorization: Bearer <token>' and 'X-LazyAssistant-Token' with each request.\n• HMAC-SHA256 Request Signing: The app cryptographically signs every request timestamp and body. If any packet is tampered with or delayed, the PC companion instantly rejects it.\n• Zero Dependencies: Uses standard Python library (hmac, hashlib).",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // CLI Flag (One-Liner - Easiest)
                            CodeSnippetBox(
                                title = "# Step 1: One-Liner CLI Flag (Windows / Linux / macOS):",
                                code = "python lazy_assistant_server.py --token my_secret_token",
                                onCopy = {
                                    copyToClipboard(
                                        "cli_token",
                                        "python lazy_assistant_server.py --token my_secret_token"
                                    )
                                },
                                isCopied = copiedItem == "cli_token"
                            )

                            // Windows CMD
                            CodeSnippetBox(
                                title = "# Alternative: Windows Command Prompt (CMD):",
                                code = "set LAZY_ASSISTANT_AUTH_TOKEN=my_secret_token\npython lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "win_cmd_token",
                                        "set LAZY_ASSISTANT_AUTH_TOKEN=my_secret_token && python lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "win_cmd_token"
                            )

                            // Windows PowerShell
                            CodeSnippetBox(
                                title = "# Alternative: Windows PowerShell:",
                                code = "\$env:LAZY_ASSISTANT_AUTH_TOKEN=\"my_secret_token\"\npython lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "win_ps_token",
                                        "\$env:LAZY_ASSISTANT_AUTH_TOKEN=\"my_secret_token\"; python lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "win_ps_token"
                            )

                            // Linux / macOS
                            CodeSnippetBox(
                                title = "# Alternative: Linux / macOS (Bash / Zsh):",
                                code = "export LAZY_ASSISTANT_AUTH_TOKEN=\"my_secret_token\"\npython3 lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "linux_bash_token",
                                        "export LAZY_ASSISTANT_AUTH_TOKEN=\"my_secret_token\" && python3 lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "linux_bash_token"
                            )
                        }
                    }
                }

                // MODE 3: End-to-End Encryption (AES-256-GCM AEAD)
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("e2ee_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseAmber.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(PulseAmber.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = PulseAmber,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Mode 3: End-to-End Encryption (AES-256)",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Galois/Counter Mode (GCM) with 128-bit AEAD tag",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseAmber)
                                    )
                                }
                            }

                            Text(
                                text = "• Full Payload Confidentiality: JSON command bodies and PC status responses are encrypted. Packet sniffers on Wi-Fi only see encrypted ciphertext.\n• Fresh 96-Bit Random IV: Every single request generates a cryptographically secure 12-byte initialization vector to prevent pattern analysis.\n• AEAD Integrity Verification: Tampering with any byte causes decryption to fail before command execution.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // Step 1: Install requirements (Grouped command)
                            CodeSnippetBox(
                                title = "# Step 1: Install PC server requirements (grouped):",
                                code = "pip install flask pycaw cryptography screen_brightness_control pyOpenSSL",
                                onCopy = {
                                    copyToClipboard(
                                        "pip_req",
                                        "pip install flask pycaw cryptography screen_brightness_control pyOpenSSL"
                                    )
                                },
                                isCopied = copiedItem == "pip_req"
                            )

                            // Step 2: Strict E2EE CLI Flag (Cross-Platform - Easiest & Safest)
                            CodeSnippetBox(
                                title = "# Step 2: Run in Strict E2EE Mode (Rejects unencrypted commands):",
                                code = "python lazy_assistant_server.py --only-e2ee --key my_aes_passphrase\n# Or run without exposing key in terminal history (prompts interactively):\npython lazy_assistant_server.py --only-e2ee",
                                onCopy = {
                                    copyToClipboard(
                                        "cli_e2ee",
                                        "python lazy_assistant_server.py --only-e2ee --key my_aes_passphrase"
                                    )
                                },
                                isCopied = copiedItem == "cli_e2ee"
                            )

                            // Step 3: Standard E2EE via CLI
                            CodeSnippetBox(
                                title = "# Standard E2EE via CLI flag:",
                                code = "python lazy_assistant_server.py --key my_aes_passphrase",
                                onCopy = {
                                    copyToClipboard(
                                        "cli_std_e2ee",
                                        "python lazy_assistant_server.py --key my_aes_passphrase"
                                    )
                                },
                                isCopied = copiedItem == "cli_std_e2ee"
                            )

                            // Step 4: Or via Environment Variables (Windows CMD)
                            CodeSnippetBox(
                                title = "# Alternative: Windows CMD via Environment Variables:",
                                code = "set LAZY_ASSISTANT_ENCRYPTION_KEY=my_aes_passphrase\nset LAZY_ASSISTANT_ONLY_E2EE=true\npython lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "win_cmd_e2ee",
                                        "set LAZY_ASSISTANT_ENCRYPTION_KEY=my_aes_passphrase && set LAZY_ASSISTANT_ONLY_E2EE=true && python lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "win_cmd_e2ee"
                            )

                            // Alternative: Linux / macOS
                            CodeSnippetBox(
                                title = "# Alternative: Linux / macOS Bash via Environment Variables:",
                                code = "export LAZY_ASSISTANT_ENCRYPTION_KEY=\"my_aes_passphrase\"\nexport LAZY_ASSISTANT_ONLY_E2EE=\"true\"\npython3 lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "linux_bash_e2ee",
                                        "export LAZY_ASSISTANT_ENCRYPTION_KEY=\"my_aes_passphrase\" && export LAZY_ASSISTANT_ONLY_E2EE=\"true\" && python3 lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "linux_bash_e2ee"
                            )
                        }
                    }
                }

                // NEW CARD: Connection Mode Mismatch & Rejection Notifications Guide
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mismatch_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseRose.copy(alpha = 0.5f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(PulseRose.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = PulseRose,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Connection Mode Mismatch & Alerts",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Automatic rejection handling and 1-tap resolution",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseRose)
                                    )
                                }
                            }

                            Text(
                                text = "Lazy Assistant enforces strict security boundary protection between the Android app and PC server. When modes do not match, the server protects your PC by rejecting mismatched traffic:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // Explanatory breakdown items
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TroubleshootItem(
                                    title = "Server in E2EE Mode vs App in Open LAN",
                                    solution = "Server returns HTTP 403: 'Connection Mode Mismatch: PC server is running in End-to-End Encrypted (E2EE) mode, but the Android app sent an unencrypted request.' Unencrypted packets are immediately dropped."
                                )
                                TroubleshootItem(
                                    title = "Server in Open LAN vs App in E2EE Mode",
                                    solution = "Server returns HTTP 403: 'Connection Mode Mismatch: App is sending encrypted requests, but the PC server is running in unencrypted (Open LAN) mode.' Prevents payload misinterpretation."
                                )
                                TroubleshootItem(
                                    title = "Proactive Detection & 1-Tap 'Edit PC Profile'",
                                    solution = "The app continuously queries /status to detect mode conflicts before you even tap a control button. When a mismatch is found, a high-visibility alert banner appears on the dashboard with a direct 'Edit PC Profile' button to sync settings in 1 tap."
                                )
                            }
                        }
                    }
                }

                // Ready-to-Use 1-Click Starter Scripts
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("starter_scripts_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    PulseBorder,
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "One-Click Starter Scripts (.bat / .sh)",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = "Save these script files in the same folder as lazy_assistant_server.py on your PC for double-click launching with interactive mode selection:",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )

                            // Windows .bat generator
                            val windowsBatScript = """@echo off
title Lazy Assistant PC Companion
echo ====================================================
echo Select Lazy Assistant Security Mode:
echo [1] Non-Secure (Open LAN - Quick Start)
echo [2] Token Authenticated (HMAC-SHA256)
echo [3] Full End-to-End Encrypted (AES-256-GCM)
echo [4] Strict E2EE Only (Rejects all unencrypted traffic)
echo ====================================================
set /p mode="Enter choice (1-4): "

if "%mode%"=="1" (
    echo Starting in Non-Secure Mode...
    python lazy_assistant_server.py
)
if "%mode%"=="2" (
    set /p token="Enter Auth Token: "
    python lazy_assistant_server.py --token %token%
)
if "%mode%"=="3" (
    set /p key="Enter AES Encryption Key: "
    python lazy_assistant_server.py --key %key%
)
if "%mode%"=="4" (
    set /p key="Enter AES Encryption Key: "
    python lazy_assistant_server.py --only-e2ee --key %key%
)
pause
"""
                            Button(
                                onClick = { copyToClipboard("win_bat_script", windowsBatScript) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (copiedItem == "win_bat_script") PulseEmerald else PulseCyan,
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("copy_windows_bat_button")
                            ) {
                                Icon(
                                    if (copiedItem == "win_bat_script") Icons.Default.Done else Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (copiedItem == "win_bat_script") "Windows start_lazy_assistant.bat Copied!" else "Copy Windows Starter Script (start_lazy_assistant.bat)",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Linux .sh generator
                            val linuxShScript = """#!/usr/bin/env bash
echo "===================================================="
echo "Select Lazy Assistant Security Mode:"
echo "[1] Non-Secure (Open LAN - Quick Start)"
echo "[2] Token Authenticated (HMAC-SHA256)"
echo "[3] Full End-to-End Encrypted (AES-256-GCM)"
echo "[4] Strict E2EE Only (Rejects all unencrypted traffic)"
echo "===================================================="
read -p "Enter choice (1-4): " mode

if [ "${'$'}mode" = "1" ]; then
    echo "Starting in Non-Secure Mode..."
    python3 lazy_assistant_server.py
elif [ "${'$'}mode" = "2" ]; then
    read -p "Enter Auth Token: " token
    python3 lazy_assistant_server.py --token "${'$'}token"
elif [ "${'$'}mode" = "3" ]; then
    read -p "Enter AES Encryption Key: " key
    python3 lazy_assistant_server.py --key "${'$'}key"
elif [ "${'$'}mode" = "4" ]; then
    read -p "Enter AES Encryption Key: " key
    python3 lazy_assistant_server.py --only-e2ee --key "${'$'}key"
fi
"""
                            OutlinedButton(
                                onClick = { copyToClipboard("linux_sh_script", linuxShScript) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimaryDark),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("copy_linux_sh_button")
                            ) {
                                Icon(
                                    if (copiedItem == "linux_sh_script") Icons.Default.Done else Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (copiedItem == "linux_sh_script") "Linux start_lazy_assistant.sh Copied!" else "Copy Linux / macOS Starter Script (start_lazy_assistant.sh)")
                            }
                        }
                    }
                }

                // Security Troubleshooting Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("troubleshooting_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    PulseBorder,
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = null,
                                    tint = PulseAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Security Troubleshooting & FAQs",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                            }
                            TroubleshootItem(
                                title = "HTTP 403 Forbidden: Connection Mode Mismatch",
                                solution = "The PC companion server is running in a different mode than the active app profile (e.g. server with --only-e2ee while app profile has E2EE disabled, or vice-versa). Tap 'Edit PC Profile' on the alert banner to match modes."
                            )
                            TroubleshootItem(
                                title = "HTTP 403 Forbidden: Decryption Failed (Bad Key / Tag)",
                                solution = "The AES-256 Shared Secret in your app profile does not match the PC server's key, or the 'cryptography' library is missing. Re-check the passphrase in your PC Profile (run: pip install flask pycaw cryptography screen_brightness_control pyOpenSSL)."
                            )
                            TroubleshootItem(
                                title = "HTTP 401 Unauthorized: Authentication Mismatch",
                                solution = "The PC server is configured with an Auth Token (--token), but the app profile is missing it or has a typo. Enter the matching token in Target PCs > Edit Profile."
                            )
                            TroubleshootItem(
                                title = "HTTP 403 Forbidden: HMAC Timestamp Drift",
                                solution = "The clock on your PC and phone differ by more than 5 minutes. Ensure automatic network time synchronization is enabled on both devices."
                            )
                            TroubleshootItem(
                                title = "UDP Auto-Discovery Not Finding PC",
                                solution = "Ensure PC and phone are on the same Wi-Fi subnet. On server startup, pick your active Wi-Fi/Ethernet adapter from the prompt, or pass '--adapter' with your interface name. Verify UDP port 5001 is allowed through your PC firewall."
                            )
                            TroubleshootItem(
                                title = "Cleartext HTTP Connection",
                                solution = "Android allows unencrypted HTTP connections by default in Lazy Assistant via 'android:usesCleartextTraffic=true'. No custom certificates or root certificates needed."
                            )
                        }
                    }
                }

                // HTTPS Server Setup Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("https_setup_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseCyan.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(PulseCyan.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Server-Side HTTPS Setup",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "TLS/SSL configuration options for lazy_assistant_server.py",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseCyan)
                                    )
                                }
                            }

                            Text(
                                text = "To enable HTTPS on your Python companion server, you have 3 options:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // Method 1: Self-Signed OpenSSL Cert
                            CodeSnippetBox(
                                title = "# Method 1: Generate Self-Signed Cert with OpenSSL:",
                                code = "openssl req -x509 -newkey rsa:4096 -nodes -out cert.pem -keyout key.pem -days 365\n# In lazy_assistant_server.py line 911, pass:\n# app.run(host='0.0.0.0', port=server_port, ssl_context=('cert.pem', 'key.pem'))",
                                onCopy = {
                                    copyToClipboard(
                                        "openssl_cmd",
                                        "openssl req -x509 -newkey rsa:4096 -nodes -out cert.pem -keyout key.pem -days 365"
                                    )
                                },
                                isCopied = copiedItem == "openssl_cmd"
                            )

                            // Method 2: On-the-Fly pyOpenSSL (included in grouped install)
                            CodeSnippetBox(
                                title = "# Method 2: Ad-Hoc Testing via pyOpenSSL (Included in grouped install):",
                                code = "pip install flask pycaw cryptography screen_brightness_control pyOpenSSL\n# In lazy_assistant_server.py: app.run(..., ssl_context='adhoc')",
                                onCopy = {
                                    copyToClipboard(
                                        "pip_req",
                                        "pip install flask pycaw cryptography screen_brightness_control pyOpenSSL"
                                    )
                                },
                                isCopied = copiedItem == "pip_req"
                            )

                            // Method 3: Reverse Proxy
                            Text(
                                text = "• Method 3: Reverse Proxy (Caddy / Nginx): Run Caddy or Nginx in front of port 5000 with automatic TLS.\n• Android TLS Note: Android OS requires self-signed CA certificates to be installed under phone Settings > Security > Install from storage > CA Certificate.\n• Recommendation: For home LAN, Lazy Assistant's built-in AES-256-GCM E2EE mode is strongly recommended over HTTPS because it provides authenticated 256-bit encryption without requiring CA certificate installation or domain names!",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )
                        }
                    }
                }
            }

            GuideTab.COMPANION -> {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("companion_server_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseCyan.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PulseCyan.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Terminal,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                Column {
                                    Text(
                                        text = "Python PC Companion Server",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Handles Power, Volume & Display Brightness",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "Lazy Assistant communicates with a tiny 1-file Python script on your PC. It controls PC power, master volume, and display brightness on Windows, macOS, and Linux without bloat.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 20.sp
                                )
                            )

                            // Notice: Pre-configured export available from PC Configurations
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PulseCyan.copy(alpha = 0.12f))
                                    .border(
                                        1.dp,
                                        PulseCyan.copy(alpha = 0.4f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(14.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(PulseCyan)
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "PRE-CONFIGURED SCRIPT EXPORT",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    color = Color.Black,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 10.sp
                                                )
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(PulseEmerald.copy(alpha = 0.2f))
                                                .border(
                                                    0.8.dp,
                                                    PulseEmerald,
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "RECOMMENDED",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    color = PulseEmerald,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.sp
                                                )
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Did you know? You can configure and export this script directly from the Target PCs screen! Go to Target PCs > Tap the terminal icon on your PC card (or inside Edit PC Profile) to export a companion script already loaded with your AES encryption key, HMAC auth token, port, and chosen security mode.",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextPrimaryDark,
                                            lineHeight = 18.sp,
                                            fontSize = 12.sp
                                        )
                                    )
                                }
                            }

                            CodeSnippetBox(
                                title = "# Step 1: Install all requirements (single grouped command)",
                                code = "pip install flask pycaw cryptography screen_brightness_control pyOpenSSL",
                                onCopy = {
                                    copyToClipboard(
                                        "pip_req",
                                        "pip install flask pycaw cryptography screen_brightness_control pyOpenSSL"
                                    )
                                },
                                isCopied = copiedItem == "pip_req"
                            )

                            CodeSnippetBox(
                                title = "# Step 2: Run server (open LAN mode)",
                                code = "python lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "py_run",
                                        "python lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "py_run"
                            )

                            CodeSnippetBox(
                                title = "# Step 3: Run in Strict E2EE Mode (Blocks unencrypted access)",
                                code = "python lazy_assistant_server.py --only-e2ee --key my_aes_passphrase\n# Or omit --key to enter passphrase interactively:\npython lazy_assistant_server.py --only-e2ee",
                                onCopy = {
                                    copyToClipboard(
                                        "py_run_e2ee",
                                        "python lazy_assistant_server.py --only-e2ee --key my_aes_passphrase"
                                    )
                                },
                                isCopied = copiedItem == "py_run_e2ee"
                            )

                            // CLI Flags Reference Card
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PulseCardBgElevated)
                                    .border(1.dp, PulseBorder, RoundedCornerShape(10.dp))
                                    .padding(12.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Command-Line Arguments & Flags",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            color = PulseCyan,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = "• --only-e2ee / --e2ee: Starts strictly in End-to-End Encrypted mode. Rejects all unencrypted traffic with HTTP 403.\n• -k, --key <KEY>: AES-256 secret key for E2EE (prompts hidden input if omitted with --only-e2ee).\n• -t, --token <TOKEN>: Authentication token for HMAC-SHA256 request signing.\n• -p, --port <PORT>: HTTP server port (default: 5000).\n• -a, --adapter <NAME/IP/INDEX>: Network adapter for UDP discovery beacon (bypasses prompt).\n• --vlc-port <PORT>: VLC media player HTTP port to proxy (default: 8080).\n• --vlc-password, --vlc-pass <PASSWORD>: VLC media player Lua HTTP web password (pre-configured when exported from Computers screen).",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextSecondaryDark,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    )
                                }
                            }

                            // Auto-discovery tip box
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PulseCyan.copy(alpha = 0.12f))
                                    .border(
                                        1.dp,
                                        PulseCyan.copy(alpha = 0.3f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .padding(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "Automatic Network Discovery",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                color = PulseCyan,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                        Text(
                                            text = "• Adapter Choice: When started, the script displays available network adapters so you can choose which one to broadcast on (or use -a / --adapter to set it automatically).\n• Auto-Stop: Broadcasting stops immediately once an app connects to save network resources.\n• 3-Hour Restart: If no connection occurs for >3 hours, broadcasting automatically restarts so you can reconnect anytime.\n• 1-Tap Setup: In the app, tap 'Scan for Local PCs' in the profile dialog to configure IP, hostname, and OS instantly!",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = TextSecondaryDark,
                                                fontSize = 11.sp,
                                                lineHeight = 16.sp
                                            )
                                        )
                                    }
                                }
                            }

                            // Action 1: Share script as file (Sends directly to PC via WhatsApp, Drive, Bluetooth, Email, etc.)
                            Button(
                                onClick = { shareScriptFile() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PulseCyan,
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("share_server_script_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Share Python Script as File (.py)",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Action 2: Copy code to clipboard (Preserved as requested)
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(
                                        "server_py",
                                        DeskPulseViewModel.PYTHON_COMPANION_SCRIPT
                                    )
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = if (copiedItem == "server_py") PulseEmerald else PulseCyan
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("copy_server_script_button")
                            ) {
                                Icon(
                                    imageVector = if (copiedItem == "server_py") Icons.Default.Done else Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (copiedItem == "server_py") "Server Script Copied to Clipboard!" else "Copy Python Server Code to Clipboard",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            GuideTab.VLC -> {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vlc_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseAmber.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PulseAmber.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.OndemandVideo,
                                        contentDescription = null,
                                        tint = PulseAmber,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                Column {
                                    Text(
                                        text = "Enable VLC Web Interface",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Built into VLC — no third-party plugins needed",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            GuideStepItem(
                                number = "1",
                                title = "Open Preferences in VLC",
                                description = "Launch VLC on your PC and press Ctrl+P (or Tools > Preferences)."
                            )
                            GuideStepItem(
                                number = "2",
                                title = "Show All Settings",
                                description = "At the bottom left under 'Show settings', select the 'All' radio button."
                            )
                            GuideStepItem(
                                number = "3",
                                title = "Enable Web Interface",
                                description = "In the left panel, click Interface > Main interfaces, then check the 'Web' checkbox."
                            )
                            GuideStepItem(
                                number = "4",
                                title = "Set Lua HTTP Password",
                                description = "Expand Main interfaces > click Lua. In the 'Lua HTTP' section, enter a password (e.g. 'admin') and click Save. Restart VLC!"
                            )
                            GuideStepItem(
                                number = "5",
                                title = "Server Credentials (CLI vs Pre-Configured)",
                                description = "If running the standalone script from this guide, pass your VLC credentials via CLI arguments: 'python lazy_assistant_server.py --vlc-password <password>' (and '--vlc-port <port>' if customized). Alternatively, configure your computer in the Computers screen and export the tailored script where VLC port and password are pre-loaded automatically!"
                            )
                        }
                    }
                }
            }

            GuideTab.FEATURES -> {
                // Feature 1: Multi-Monitor Display Brightness
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("multi_monitor_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(listOf(PulseAmber.copy(alpha = 0.4f), PulseBorder))
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PulseAmber.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = PulseAmber,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Multi-Monitor Brightness Control",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Individual display tuning and hardware compatibility",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "DeskPulse supports controlling the brightness of individual displays or all monitors simultaneously across Windows, macOS, and Linux:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // Step 1: Python library recommendation
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(PulseCardBgElevated)
                                    .border(1.dp, PulseBorder, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Grouped Server Requirements (Includes screen_brightness_control):",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = PulseAmber,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = "pip install flask pycaw cryptography screen_brightness_control pyOpenSSL",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            color = TextPrimaryDark,
                                            fontSize = 12.sp
                                        )
                                    )
                                    Text(
                                        text = "On macOS, the server leverages 'brightness -l' (install via 'brew install brightness').",
                                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                                    )
                                }
                            }

                            // Step 2: Individual Display Selection
                            Text(
                                text = "• Monitor Selection Chips: When 2 or more monitors are detected, the Dashboard displays selector tabs ('All Displays', 'Display 1', 'Display 2') with current brightness readouts.\n• Hardware Support Check: If a desktop monitor lacks DDC/CI or external display drivers do not allow software adjustment, DeskPulse automatically grays out the card and displays an informative banner instead of failing silently.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )
                        }
                    }
                }

                // Feature 2: Profile Export & Import (JSON Backup)
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_backup_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.4f), PulseBorder))
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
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
                                        Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Profile JSON Backup & Restore",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Migrate computer configurations between devices",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "Never re-enter IP addresses, MAC addresses, or encryption keys manually when switching phones or reinstalling the app:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            Text(
                                text = "1. Export: Open the 'Computers' tab and tap 'Backup'. You can view formatted JSON, copy it to your clipboard, or share it via email, messaging, or cloud drive.\n2. Import with Live Validation: Switch to the 'Import Backup' tab, paste your JSON, and watch the live schema validator instantly confirm profile names and IP addresses.\n3. Merge or Replace: Choose whether to merge imported profiles with your existing computers or replace all entries for a pristine restore.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )
                        }
                    }
                }

                // Feature 3: Controlled Exponential Backoff
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reconnection_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(listOf(PulseEmerald.copy(alpha = 0.4f), PulseBorder))
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PulseEmerald.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = PulseEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Exponential Backoff Reconnection",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Smart, bounded automatic network recovery",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "When your PC goes to sleep, restarts, or experiences a Wi-Fi hiccup, DeskPulse does not aggressively hammer the network or drain your phone's battery:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            Text(
                                text = "• Bounded Retries: The app attempts up to 3 automatic reconnects with gentle delays (2s -> 5s -> 10s).\n• Real-Time Countdown: The VLC player displays a live countdown badge ('Reconnecting in Xs...').\n• Safe Exhaustion: If the PC remains unreachable after 3 attempts, retries pause and a manual 'Refresh' action is presented so you are always in control.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )
                        }
                    }
                }

                // Feature 4: Quick Settings Tiles Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("qs_tiles_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseCyan.copy(alpha = 0.5f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PulseCyan.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Quick Settings Notification Tiles",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "One-tap control from Android notification shade",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "Lazy Assistant integrates directly into Android's Quick Settings shade with 6 dedicated tiles. Control your PC instantly with configurable countdown delays and device lock security:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 20.sp
                                )
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SecurityTierRow(
                                    badge = "SLEEP PC",
                                    badgeColor = PulseAmber,
                                    title = "1-Tap Sleep",
                                    desc = "Puts your default PC to sleep immediately with a single tap from your notification shade."
                                )
                                SecurityTierRow(
                                    badge = "MUTE PC",
                                    badgeColor = PulseEmerald,
                                    title = "1-Tap Audio Mute / Unmute",
                                    desc = "Toggles PC master volume mute state and updates tile state dynamically."
                                )
                                SecurityTierRow(
                                    badge = "HIBERNATE",
                                    badgeColor = PulseCyan,
                                    title = "1-Tap Hibernate",
                                    desc = "Saves your session to disk and powers down your PC remotely."
                                )
                                SecurityTierRow(
                                    badge = "LOCK PC",
                                    badgeColor = Color(0xFFA855F7),
                                    title = "1-Tap Lock PC",
                                    desc = "Instantly locks the active desktop user session when stepping away."
                                )
                                SecurityTierRow(
                                    badge = "RESTART PC",
                                    badgeColor = Color(0xFF3B82F6),
                                    title = "1-Tap Restart",
                                    desc = "Reboots your PC safely with configurable countdown delay from app Settings."
                                )
                                SecurityTierRow(
                                    badge = "SHUTDOWN",
                                    badgeColor = PulseRose,
                                    title = "1-Tap Shutdown",
                                    desc = "Initiates a clean, safe system power down on your remote computer with configurable delay."
                                )
                            }

                            // Quick Tile Settings & Security Card
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PulseCardBgElevated)
                                    .border(1.dp, PulseBorder, RoundedCornerShape(10.dp))
                                    .padding(12.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(PulseCyan)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "CONFIGURABLE",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    color = Color.Black,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.sp
                                                )
                                            )
                                        }
                                        Text(
                                            text = "Tile Delays & Lock Screen Protection",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                color = PulseCyan,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                    }
                                    Text(
                                        text = "• Configurable Delays: In app Settings, you can customize safety countdown delays (0s, 5s, 10s, 30s, 60s) for Shutdown and Restart tiles to prevent abrupt interruptions.\n• Device Lock Protection: Enable 'Require Device Unlock' in Settings to prevent quick tiles from triggering when the phone screen is locked.",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextSecondaryDark,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    )
                                }
                            }

                            GuideStepItem(
                                number = "1",
                                title = "Swipe Down Twice",
                                description = "Swipe down from the top edge of your Android screen to open the full Quick Settings panel."
                            )
                            GuideStepItem(
                                number = "2",
                                title = "Tap the Pencil / Edit Icon",
                                description = "Tap the edit icon to customize your available Quick Settings tiles."
                            )
                            GuideStepItem(
                                number = "3",
                                title = "Drag Lazy Assistant Tiles Up",
                                description = "Scroll down to find 'Sleep PC', 'Mute PC', 'Hibernate PC', 'Lock PC', 'Restart PC', and 'Shutdown PC', then hold and drag them into your active tiles section."
                            )
                        }
                    }
                }

                // Feature 5: Wake-on-LAN Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wol_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
                                listOf(
                                    PulseEmerald.copy(alpha = 0.4f),
                                    PulseBorder
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PulseEmerald.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = PulseEmerald,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                Column {
                                    Text(
                                        text = "Wake-on-LAN & Network Setup",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Power on PC remotely from standby or sleep",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "• Finding PC IP Address: Open Command Prompt / Terminal on PC and type 'ipconfig' (Windows) or 'ip a' (Linux). Note your IPv4 Address (e.g. 192.168.1.100).\n• Finding MAC Address: In 'ipconfig /all', check Physical Address (e.g. 00:1A:2B:3C:4D:5E). Enter this into your PC profile in Lazy Assistant.\n• BIOS / UEFI Setting: Enable 'Wake on Magic Packet' and 'PCIe Wake' in motherboard BIOS power management.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 20.sp
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityTierRow(badge: String, badgeColor: Color, title: String, desc: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(PulseCardBgElevated)
            .border(1.dp, PulseBorder, RoundedCornerShape(8.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(badgeColor.copy(alpha = 0.2f))
                .border(0.8.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 4.dp)
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = badgeColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp
                ),
                maxLines = 1,
                softWrap = false
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                )
            )
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                )
            )
        }
    }
}

@Composable
private fun CodeSnippetBox(
    title: String,
    code: String,
    onCopy: () -> Unit,
    isCopied: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0A0F1A))
            .border(1.dp, PulseBorder, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextMutedDark,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (isCopied) PulseEmerald.copy(alpha = 0.2f) else PulseCyan.copy(
                                alpha = 0.15f
                            )
                        )
                        .clickable(onClick = onCopy)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isCopied) Icons.Default.Done else Icons.Default.ContentCopy,
                            contentDescription = null,
                            tint = if (isCopied) PulseEmerald else PulseCyan,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = if (isCopied) "Copied" else "Copy",
                            color = if (isCopied) PulseEmerald else PulseCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            Text(
                text = code,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = PulseCyan,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            )
        }
    }
}

@Composable
private fun TroubleshootItem(title: String, solution: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0F1524))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "• $title",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Bold,
                color = PulseAmber
            )
        )
        Text(
            text = solution,
            style = MaterialTheme.typography.bodySmall.copy(
                color = TextSecondaryDark,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        )
    }
}

@Composable
private fun GuideStepItem(number: String, title: String, description: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(PulseCyan.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseCyan
                )
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 18.sp
                )
            )
        }
    }
}
