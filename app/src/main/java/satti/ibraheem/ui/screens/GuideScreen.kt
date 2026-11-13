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
import androidx.compose.material.icons.filled.AutoAwesome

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
                // Section: Security Overview Card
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
                                        text = "Unified HTTPS & HMAC Token Security",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Zero-friction pairing with end-to-end transport encryption",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "Lazy Assistant enforces strict security boundaries out of the box. All legacy non-secure modes and manual encryption tiers have been consolidated into unified HTTPS and HMAC Token Authentication:",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SecurityTierRow(
                                    badge = "HTTPS TLS 1.2+",
                                    badgeColor = PulseCyan,
                                    title = "Transport Encryption (Default)",
                                    desc = "Auto-generates self-signed TLS certificates on startup. All control calls, streams, and payloads are fully encrypted over the wire."
                                )
                                SecurityTierRow(
                                    badge = "HMAC-SHA256",
                                    badgeColor = PulseEmerald,
                                    title = "Cryptographic Request Signing",
                                    desc = "Signs every request timestamp and body. Rejects unauthorized, tampered, or delayed packets instantly."
                                )
                                SecurityTierRow(
                                    badge = "LOCALHOST ONLY",
                                    badgeColor = PulseAmber,
                                    title = "Local Management Guard",
                                    desc = "The embedded web dashboard at http://localhost:5000 is strictly locked to localhost; external network requests receive a styled 403 Forbidden page."
                                )
                            }
                        }
                    }
                }

                // Section: Scan & Go Visual QR Code Pairing
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("qr_pairing_guide_card"),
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
                                        Icons.Default.Key,
                                        contentDescription = null,
                                        tint = PulseEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Scan & Go Visual QR Pairing",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Instant 1-scan onboarding with dynamic security signatures",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseEmerald)
                                    )
                                }
                            }

                            Text(
                                text = """
• Embedded Vector QR Generator: When the server starts, it renders a large, crisp vector QR code on the embedded dashboard at http://localhost:5000 (Admin & Guest tabs).
• Automated Import: Scanning the QR code in Lazy Assistant imports host IP, port, HTTPS parameters, HMAC security tokens, and pairing signatures without typing.
• Smart QR Updates: The QR code stays steady while scanning and updates automatically on IP or network adapter shifts, token rotation, or when you click 'Refresh QR'.
• Guest vs Admin Roles: Scan the Guest QR for media-only remote control. Guest profiles cannot edit connection settings or share QR codes from the mobile app.
""".trimIndent(),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            GuideStepItem(
                                number = "1",
                                title = "Launch Server on PC",
                                description = "Open LazyAssistantServer.exe (or run 'python lazy_assistant_server.py'). Your browser opens http://localhost:5000 automatically."
                            )
                            GuideStepItem(
                                number = "2",
                                title = "Scan QR from Mobile App",
                                description = "In Lazy Assistant > Computers > tap 'Scan QR' and point your camera at the on-screen pairing QR code. Your PC profile connects immediately!"
                            )
                        }
                    }
                }

                // Section: Security & Admin Controls
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_controls_guide_card"),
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
                                        text = "Security & Admin Controls",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Token rotation, PIN management, and client access revocation",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseAmber)
                                    )
                                }
                            }

                            Text(
                                text = """
• Instant Token Rotation: Click 'Rotate Token' in the web dashboard at any time to generate a fresh 48-character cryptographic token. All existing connections will require the new token.
• 4-Digit Pairing PIN: Used for manual pairing and client role negotiation. Easily reveal, hide, or randomize the PIN from the dashboard.
• Device Revocation: View all active and paired client devices in real time with their IP, role, and last seen timestamp, with 1-click Revoke access.
""".trimIndent(),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            CodeSnippetBox(
                                title = "# Start server with explicit master token (optional):",
                                code = "python lazy_assistant_server.py --token my_secret_token",
                                onCopy = {
                                    copyToClipboard(
                                        "cli_token",
                                        "python lazy_assistant_server.py --token my_secret_token"
                                    )
                                },
                                isCopied = copiedItem == "cli_token"
                            )
                        }
                    }
                }
            }

            GuideTab.COMPANION -> {
                // Section: Decoupled Server Core & Web Dashboard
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
                                        text = "Decoupled Server Core & Web Dashboard",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Embedded Web Control Panel at http://localhost:5000",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "The companion server runs completely decoupled from the mobile app as a standalone executable (LazyAssistantServer.exe) or Python service. On launch, it starts a headless background server and opens http://localhost:5000 in your default browser. If an instance is already running, launching it again opens the dashboard and exits cleanly.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 20.sp
                                )
                            )

                            // Quick Install Box
                            CodeSnippetBox(
                                title = "# Step 1: Install PC companion dependencies (grouped):",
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
                                title = "# Step 2: Launch companion server:",
                                code = "python lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "py_run",
                                        "python lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "py_run"
                            )
                        }
                    }
                }

                // Section: Standalone EXE & Website Distribution
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("standalone_exe_card"),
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
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Completely Decoupled & EXE Ready",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Distributable as a standalone Windows .exe from a website",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseCyan)
                                    )
                                }
                            }

                            Text(
                                text = """
• Zero App Configuration Required: The companion server is 100% decoupled from the mobile app. It runs standalone and serves its own management dashboard at http://localhost:5000.
• One-Click Windows EXE: To build a standalone single-file Windows executable (.exe) for website distribution, install PyInstaller and run the build command below.
• Automatic Path Resolution: When run as an .exe, settings.json, clients.json, and TLS certificates automatically persist in the application executable directory across reboots.
                                """.trimIndent(),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            CodeSnippetBox(
                                title = "# Build Single-File Windows .exe with PyInstaller:",
                                code = "pip install pyinstaller\npyinstaller --onefile --noconsole --name \"LazyAssistantServer\" lazy_assistant_server.py",
                                onCopy = {
                                    copyToClipboard(
                                        "pyinstaller_cmd",
                                        "pip install pyinstaller && pyinstaller --onefile --noconsole --name \"LazyAssistantServer\" lazy_assistant_server.py"
                                    )
                                },
                                isCopied = copiedItem == "pyinstaller_cmd"
                            )
                        }
                    }
                }

                // Section: Network Interface Selection & Dynamic IP Detection
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("network_monitoring_guide_card"),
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
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = PulseEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Network Interface Selection & Dynamic IP",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Persistent adapter settings and real-time IP shift alerts",
                                        style = MaterialTheme.typography.labelSmall.copy(color = PulseEmerald)
                                    )
                                }
                            }

                            Text(
                                text = """
• Web Interface Dropdown: The web dashboard lists all host network adapters with their IPv4 addresses. Switch active adapters in 1 click.
• Persistent Settings: Selected adapter choices and preferences are saved to settings.json across PC reboots.
• Real-Time Dynamic IP Monitoring: Background daemon polls network state every 3 seconds. If your PC changes IP (e.g. Wi-Fi reconnection or DHCP lease renewal), the server displays an alert banner and updates the QR code automatically (or whenever you click 'Refresh QR').
""".trimIndent(),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )
                        }
                    }
                }

                // Section: CLI Flags Reference Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cli_flags_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.verticalGradient(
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
                                    tint = PulseCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Command-Line Arguments & Flags",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                            }
                            Text(
                                text = """
• -p, --port <PORT>: Server port (default: 5000).
• -t, --token <TOKEN>: Custom master authentication token.
• --pin <PIN>: 4-digit pairing PIN.
• -a, --adapter <NAME/IP>: Preferred network adapter.
• --vlc-port <PORT>: VLC media player HTTP port to proxy (default: 8080).
• --vlc-password <PASS>: VLC Lua HTTP password.
• --no-browser: Suppress automatic browser launch on startup.
""".trimIndent(),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            )
                        }
                    }
                }

                // Decoupled Companion Server Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("decoupled_server_card"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = Brush.horizontalGradient(
                                listOf(PulseCyan.copy(alpha = 0.5f), PulseBorder)
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(PulseCyan.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Terminal,
                                        contentDescription = null,
                                        tint = PulseCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Standalone Decoupled Server",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            color = TextPrimaryDark,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = "Served as independent executable from website",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextSecondaryDark,
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            }

                            Text(
                                text = "Run the companion server on your PC (LazyAssistantServer.exe). It automatically opens the central web dashboard at http://localhost:5000 in your browser, where you can configure VLC with 1-click and display the QR code for instant mobile onboarding.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            )
                        }
                    }
                }
            }

            GuideTab.VLC -> {
                // Section: Web-Driven VLC Setup Workflow Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vlc_web_setup_card"),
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
                                        text = "Web-Driven VLC Setup & Proxy",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                    Text(
                                        text = "Automatic installation detection and remote media proxying",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                    )
                                }
                            }

                            Text(
                                text = "The companion server proxies VLC remote media controls through its unified server port, ensuring guests and mobile clients can control playback without exposing internal ports.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    lineHeight = 19.sp
                                )
                            )

                            // Missing VLC Workflow Breakdown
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
                                        text = "Missing VLC Workflow (Web Dashboard Alerts):",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = PulseAmber,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = """
1. Auto-Detection: The server scans for local VLC installations on Windows, macOS, and Linux on startup.
2. Web Alert Actions: If VLC is not detected, the web dashboard displays explicit actions:
   • Direct Link: Click 'Download VLC' to visit the official VideoLAN download page.
   • Skip VLC Setup: Proceed without remote media playback controls.
   • Safely Shut Down: Terminate the companion server safely.
3. Connection Setup: Easily update the VLC HTTP port (default 8080) and Lua password directly in the web control panel.
""".trimIndent(),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextSecondaryDark,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        )
                                    )
                                }
                            }

                            // 1-Click Automatic VLC Setup Highlight
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PulseCyan.copy(alpha = 0.08f))
                                    .border(1.dp, PulseCyan.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .padding(12.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Recommended: 1-Click Automatic VLC Setup",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = PulseCyan,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = """
1. Open the server dashboard at http://localhost:5000.
2. In the 'VLC Remote Connection Setup' card, click 'Auto-Configure VLC (1-Click)'.
3. The server generates a secure random one-time password, automatically updates VLC's configuration (vlcrc), and enables the Lua HTTP web interface. Use 'Reveal' or 'Copy' if you want to inspect the password.
4. Restart VLC once if it was already open.
""".trimIndent(),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextSecondaryDark,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        )
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = "Manual VLC Setup (Optional Fallback):",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = PulseAmber,
                                    fontWeight = FontWeight.Bold
                                )
                            )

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
                                description = "Expand Main interfaces > click Lua. In the 'Lua HTTP' section, enter a password and click Save. Restart VLC!"
                            )
                            GuideStepItem(
                                number = "5",
                                title = "Save Custom Settings in Dashboard",
                                description = "Open http://localhost:5000, enter your Lua HTTP password under 'VLC Remote Connection Setup', and click 'Save Custom Settings'."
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
                                text = "LazyAss supports controlling the brightness of individual displays or all monitors simultaneously across Windows, macOS, and Linux:",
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
                                text = "• Monitor Selection Chips: When 2 or more monitors are detected, the Dashboard displays selector tabs ('All Displays', 'Display 1', 'Display 2') with current brightness readouts.\n• Hardware Support Check: If a desktop monitor lacks DDC/CI or external display drivers do not allow software adjustment, LazyAss automatically grays out the card and displays an informative banner instead of failing silently.",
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
                                text = "Never re-enter IP addresses, MAC addresses, or authentication tokens manually when switching phones or reinstalling the app (note: Guest profiles cannot be edited, exported, or shared):",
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

                // Feature 3: Quick Settings Tiles Card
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

                // Feature 4: Wake-on-LAN Card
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
