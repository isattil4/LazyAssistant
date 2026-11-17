package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

internal fun LazyListScope.guideServerItems(
    copiedItem: String?,
    onCopy: (String, String) -> Unit
) {
    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("companion_server_guide_card"),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PulseCardBg),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.4f), PulseBorder))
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

                CodeSnippetBox(
                    title = "# Step 1: Install PC companion dependencies (grouped):",
                    code = "pip install flask pycaw cryptography screen_brightness_control",
                    onCopy = {
                        onCopy("pip_req", "pip install flask pycaw cryptography screen_brightness_control")
                    },
                    isCopied = copiedItem == "pip_req"
                )

                CodeSnippetBox(
                    title = "# Step 2: Launch companion server:",
                    code = "python lazy_assistant_server.py",
                    onCopy = {
                        onCopy("py_run", "python lazy_assistant_server.py")
                    },
                    isCopied = copiedItem == "py_run"
                )
            }
        }
    }

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("standalone_exe_card"),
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
                        onCopy(
                            "pyinstaller_cmd",
                            "pip install pyinstaller && pyinstaller --onefile --noconsole --name \"LazyAssistantServer\" lazy_assistant_server.py"
                        )
                    },
                    isCopied = copiedItem == "pyinstaller_cmd"
                )
            }
        }
    }

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("network_monitoring_guide_card"),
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

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cli_flags_card"),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PulseCardBg),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder))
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

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("decoupled_server_card"),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = Brush.horizontalGradient(listOf(PulseCyan.copy(alpha = 0.5f), PulseBorder))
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
