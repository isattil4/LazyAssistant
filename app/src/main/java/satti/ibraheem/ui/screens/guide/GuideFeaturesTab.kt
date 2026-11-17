package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

internal fun LazyListScope.guideFeaturesItems() {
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
                            text = "pip install flask pycaw cryptography screen_brightness_control",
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

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("qs_tiles_guide_card"),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PulseCardBg),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.5f), PulseBorder))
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
                    SecurityTierRow("SLEEP PC", PulseAmber, "1-Tap Sleep", "Puts your default PC to sleep immediately with a single tap from your notification shade.")
                    SecurityTierRow("MUTE PC", PulseEmerald, "1-Tap Audio Mute / Unmute", "Toggles PC master volume mute state and updates tile state dynamically.")
                    SecurityTierRow("HIBERNATE", PulseCyan, "1-Tap Hibernate", "Saves your session to disk and powers down your PC remotely.")
                    SecurityTierRow("LOCK PC", Color(0xFFA855F7), "1-Tap Lock PC", "Instantly locks the active desktop user session when stepping away.")
                    SecurityTierRow("RESTART PC", Color(0xFF3B82F6), "1-Tap Restart", "Reboots your PC safely with configurable countdown delay from app Settings.")
                    SecurityTierRow("SHUTDOWN", PulseRose, "1-Tap Shutdown", "Initiates a clean, safe system power down on your remote computer with configurable delay.")
                }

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

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wol_guide_card"),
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
