package satti.ibraheem.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

enum class GuideTab(val title: String, val icon: ImageVector) {
    SECURITY("Security & E2EE", Icons.Default.Security),
    COMPANION("PC Server", Icons.Default.Terminal),
    VLC("VLC Player", Icons.Default.OndemandVideo),
    WOL("Wake-on-LAN", Icons.Default.Bolt)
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
                putExtra(Intent.EXTRA_SUBJECT, "Lazy Assistant PC Companion Server (lazy_assistant_server.py)")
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
                            .padding(vertical = 8.dp)
                            .testTag("guide_tab_${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = if (isSelected) PulseCyan else TextMutedDark,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = tab.title,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isSelected) PulseCyan else TextSecondaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 10.sp
                                )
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
                        modifier = Modifier.fillMaxWidth().testTag("security_overview_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.4f), PulseBorder))
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    Icon(Icons.Default.Security, contentDescription = null, tint = PulseCyan, modifier = Modifier.size(20.dp))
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
                                text = "DeskPulse supports 3 distinct connection security tiers. You can switch between them at any time per PC in Profile Settings:",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 19.sp)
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
                        }
                    }
                }

                // MODE 1: Non-Secure Connection (Detailed Guide)
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("non_secure_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(listOf(PulseEmerald.copy(alpha = 0.4f), PulseBorder))
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    Icon(Icons.Default.LockOpen, contentDescription = null, tint = PulseEmerald, modifier = Modifier.size(20.dp))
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
                                text = "• How it works: Commands are sent as plain JSON over local HTTP. No authentication tokens, HMAC signatures, or encryption keys are required.\n• When to use: When your phone and PC are connected to your private, password-protected home Wi-Fi.\n• Android Cleartext Traffic: Already enabled in DeskPulse's manifest, so unencrypted local connections (e.g. http://192.168.1.xxx:5000) will never be blocked by Android OS.",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 19.sp)
                            )

                            // Command Snippet Box
                            CodeSnippetBox(
                                title = "# Run on PC in Non-Secure Mode:",
                                code = "python deskpulse_server.py",
                                onCopy = { copyToClipboard("non_secure_cmd", "python deskpulse_server.py") },
                                isCopied = copiedItem == "non_secure_cmd"
                            )

                            // App Setup Steps
                            GuideStepItem(
                                number = "✓",
                                title = "App Setup",
                                description = "In DeskPulse > Target PCs > Edit Profile > Select 'Non-Secure (Open LAN)' and tap Save. You're ready to control!"
                            )
                        }
                    }
                }

                // MODE 2: Token Authentication Guide
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("token_auth_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.4f), PulseBorder))
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    Icon(Icons.Default.Key, contentDescription = null, tint = PulseCyan, modifier = Modifier.size(20.dp))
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
                                text = "• Header Authentication: DeskPulse attaches 'Authorization: Bearer <token>' and 'X-DeskPulse-Token' with each request.\n• HMAC-SHA256 Request Signing: The app cryptographically signs every request timestamp and body. If any packet is tampered with or delayed, the PC companion instantly rejects it.\n• Zero Dependencies: Uses standard Python library (hmac, hashlib).",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 19.sp)
                            )

                            // Windows CMD
                            CodeSnippetBox(
                                title = "# Windows Command Prompt (CMD):",
                                code = "set DESKPULSE_AUTH_TOKEN=my_secret_token\npython deskpulse_server.py",
                                onCopy = { copyToClipboard("win_cmd_token", "set DESKPULSE_AUTH_TOKEN=my_secret_token && python deskpulse_server.py") },
                                isCopied = copiedItem == "win_cmd_token"
                            )

                            // Windows PowerShell
                            CodeSnippetBox(
                                title = "# Windows PowerShell:",
                                code = "\$env:DESKPULSE_AUTH_TOKEN=\"my_secret_token\"\npython deskpulse_server.py",
                                onCopy = { copyToClipboard("win_ps_token", "\$env:DESKPULSE_AUTH_TOKEN=\"my_secret_token\"; python deskpulse_server.py") },
                                isCopied = copiedItem == "win_ps_token"
                            )

                            // Linux / macOS
                            CodeSnippetBox(
                                title = "# Linux / macOS (Bash / Zsh):",
                                code = "export DESKPULSE_AUTH_TOKEN=\"my_secret_token\"\npython3 deskpulse_server.py",
                                onCopy = { copyToClipboard("linux_bash_token", "export DESKPULSE_AUTH_TOKEN=\"my_secret_token\" && python3 deskpulse_server.py") },
                                isCopied = copiedItem == "linux_bash_token"
                            )
                        }
                    }
                }

                // MODE 3: End-to-End Encryption (AES-256-GCM AEAD)
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("e2ee_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(listOf(PulseAmber.copy(alpha = 0.4f), PulseBorder))
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    Icon(Icons.Default.Lock, contentDescription = null, tint = PulseAmber, modifier = Modifier.size(20.dp))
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
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 19.sp)
                            )

                            // Step 1: Install cryptography
                            CodeSnippetBox(
                                title = "# Step 1: Install cryptography dependency on PC:",
                                code = "pip install cryptography",
                                onCopy = { copyToClipboard("pip_crypto", "pip install cryptography") },
                                isCopied = copiedItem == "pip_crypto"
                            )

                            // Step 2: Run with Auth & Key (Windows CMD)
                            CodeSnippetBox(
                                title = "# Step 2: Windows CMD (Auth + AES-256 Key):",
                                code = "set DESKPULSE_AUTH_TOKEN=my_secret_token\nset DESKPULSE_ENCRYPTION_KEY=my_aes_passphrase\npython deskpulse_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "win_cmd_e2ee",
                                        "set DESKPULSE_AUTH_TOKEN=my_secret_token && set DESKPULSE_ENCRYPTION_KEY=my_aes_passphrase && python deskpulse_server.py"
                                    )
                                },
                                isCopied = copiedItem == "win_cmd_e2ee"
                            )

                            // Step 2: Run with Auth & Key (Linux / macOS)
                            CodeSnippetBox(
                                title = "# Step 2: Linux / macOS Bash (Auth + AES-256 Key):",
                                code = "export DESKPULSE_AUTH_TOKEN=\"my_secret_token\"\nexport DESKPULSE_ENCRYPTION_KEY=\"my_aes_passphrase\"\npython3 deskpulse_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "linux_bash_e2ee",
                                        "export DESKPULSE_AUTH_TOKEN=\"my_secret_token\" && export DESKPULSE_ENCRYPTION_KEY=\"my_aes_passphrase\" && python3 deskpulse_server.py"
                                    )
                                },
                                isCopied = copiedItem == "linux_bash_e2ee"
                            )
                        }
                    }
                }

                // Ready-to-Use 1-Click Starter Scripts
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("starter_scripts_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "One-Click Starter Scripts (.bat / .sh)",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = "Save these script files in the same folder as deskpulse_server.py on your PC for double-click launching:",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )

                            // Windows .bat generator
                            val windowsBatScript = """@echo off
title DeskPulse PC Companion
echo ====================================================
echo Select DeskPulse Security Mode:
echo [1] Non-Secure (Open LAN - Quick Start)
echo [2] Token Authenticated (HMAC-SHA256)
echo [3] Full End-to-End Encrypted (AES-256-GCM)
echo ====================================================
set /p mode="Enter choice (1-3): "

if "%mode%"=="1" (
    echo Starting in Non-Secure Mode...
    python deskpulse_server.py
)
if "%mode%"=="2" (
    set /p token="Enter Auth Token: "
    set DESKPULSE_AUTH_TOKEN=%token%
    python deskpulse_server.py
)
if "%mode%"=="3" (
    set /p token="Enter Auth Token: "
    set /p key="Enter AES Encryption Key: "
    set DESKPULSE_AUTH_TOKEN=%token%
    set DESKPULSE_ENCRYPTION_KEY=%key%
    python deskpulse_server.py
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
                                modifier = Modifier.fillMaxWidth().testTag("copy_windows_bat_button")
                            ) {
                                Icon(if (copiedItem == "win_bat_script") Icons.Default.Done else Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (copiedItem == "win_bat_script") "Windows start_deskpulse.bat Copied!" else "Copy Windows Starter Script (start_deskpulse.bat)", fontWeight = FontWeight.Bold)
                            }

                            // Linux .sh generator
                            val linuxShScript = """#!/usr/bin/env bash
echo "===================================================="
echo "Select DeskPulse Security Mode:"
echo "[1] Non-Secure (Open LAN - Quick Start)"
echo "[2] Token Authenticated (HMAC-SHA256)"
echo "[3] Full End-to-End Encrypted (AES-256-GCM)"
echo "===================================================="
read -p "Enter choice (1-3): " mode

if [ "${'$'}mode" = "1" ]; then
    echo "Starting in Non-Secure Mode..."
    python3 deskpulse_server.py
elif [ "${'$'}mode" = "2" ]; then
    read -p "Enter Auth Token: " token
    export DESKPULSE_AUTH_TOKEN="${'$'}token"
    python3 deskpulse_server.py
elif [ "${'$'}mode" = "3" ]; then
    read -p "Enter Auth Token: " token
    read -p "Enter AES Encryption Key: " key
    export DESKPULSE_AUTH_TOKEN="${'$'}token"
    export DESKPULSE_ENCRYPTION_KEY="${'$'}key"
    python3 deskpulse_server.py
fi
"""
                            OutlinedButton(
                                onClick = { copyToClipboard("linux_sh_script", linuxShScript) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimaryDark),
                                modifier = Modifier.fillMaxWidth().testTag("copy_linux_sh_button")
                            ) {
                                Icon(if (copiedItem == "linux_sh_script") Icons.Default.Done else Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (copiedItem == "linux_sh_script") "Linux start_deskpulse.sh Copied!" else "Copy Linux / macOS Starter Script (start_deskpulse.sh)")
                            }
                        }
                    }
                }

                // Security Troubleshooting Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("troubleshooting_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = PulseAmber, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "Security Troubleshooting & FAQs",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                            }
                            TroubleshootItem(
                                title = "HTTP 401 Unauthorized",
                                solution = "The Auth Token on your phone does not match DESKPULSE_AUTH_TOKEN on your PC. Either update the token in PC Profile or select 'Non-Secure (Open LAN)' on both."
                            )
                            TroubleshootItem(
                                title = "HTTP 403 Forbidden (HMAC mismatch)",
                                solution = "HMAC timestamp drift. Ensure both PC and phone have automatic network time synchronization enabled."
                            )
                            TroubleshootItem(
                                title = "Decryption Failed (Bad MAC / Tag)",
                                solution = "The AES-256 Shared Secret on your phone does not match DESKPULSE_ENCRYPTION_KEY on the PC, or 'cryptography' library is not installed (pip install cryptography)."
                            )
                            TroubleshootItem(
                                title = "Cleartext HTTP Connection",
                                solution = "Android allows unencrypted HTTP connections by default in DeskPulse via 'android:usesCleartextTraffic=true'. No custom certificates or root certificates needed."
                            )
                        }
                    }
                }
            }

            GuideTab.COMPANION -> {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("companion_server_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.4f), PulseBorder)))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                    Icon(Icons.Default.Terminal, contentDescription = null, tint = PulseCyan, modifier = Modifier.size(22.dp))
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
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 20.sp)
                            )

                            CodeSnippetBox(
                                title = "# Step 1: Install requirements (terminal / cmd)",
                                code = "pip install flask pycaw cryptography screen_brightness_control",
                                onCopy = { copyToClipboard("pip_req", "pip install flask pycaw cryptography screen_brightness_control") },
                                isCopied = copiedItem == "pip_req"
                            )

                            CodeSnippetBox(
                                title = "# Step 2: Run server (open LAN mode)",
                                code = "python deskpulse_server.py",
                                onCopy = { copyToClipboard("py_run", "python deskpulse_server.py") },
                                isCopied = copiedItem == "py_run"
                            )

                            // Auto-discovery tip box
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PulseCyan.copy(alpha = 0.12f))
                                    .border(1.dp, PulseCyan.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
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
                                            text = "• Adapter Choice: When started, the script displays available network adapters so you can choose which one to broadcast on (or defaults to all).\n• Auto-Stop: Broadcasting stops immediately once an app connects.\n• 3-Hour Restart: If no connection occurs for >3 hours, broadcasting automatically restarts so you can reconnect anytime.\n• 1-Tap Setup: In the app, tap 'Scan for Local PCs' in the profile dialog to configure IP, hostname, and OS instantly!",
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
                                modifier = Modifier.fillMaxWidth().testTag("share_server_script_button")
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
                                onClick = { copyToClipboard("server_py", DeskPulseViewModel.PYTHON_COMPANION_SCRIPT) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = if (copiedItem == "server_py") PulseEmerald else PulseCyan
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().testTag("copy_server_script_button")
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
                        modifier = Modifier.fillMaxWidth().testTag("vlc_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseAmber.copy(alpha = 0.4f), PulseBorder)))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    Icon(Icons.Default.OndemandVideo, contentDescription = null, tint = PulseAmber, modifier = Modifier.size(22.dp))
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
                        }
                    }
                }
            }

            GuideTab.WOL -> {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("wol_guide_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseEmerald.copy(alpha = 0.4f), PulseBorder)))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    Icon(Icons.Default.Bolt, contentDescription = null, tint = PulseEmerald, modifier = Modifier.size(22.dp))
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
                                text = "• Finding PC IP Address: Open Command Prompt / Terminal on PC and type 'ipconfig' (Windows) or 'ip a' (Linux). Note your IPv4 Address (e.g. 192.168.1.100).\n• Finding MAC Address: In 'ipconfig /all', check Physical Address (e.g. 00:1A:2B:3C:4D:5E). Enter this into your PC profile in DeskPulse.\n• BIOS / UEFI Setting: Enable 'Wake on Magic Packet' and 'PCIe Wake' in motherboard BIOS power management.",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 20.sp)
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
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, color = TextPrimaryDark))
            Text(desc, style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, fontSize = 11.sp))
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
                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isCopied) PulseEmerald.copy(alpha = 0.2f) else PulseCyan.copy(alpha = 0.15f))
                        .clickable(onClick = onCopy)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
