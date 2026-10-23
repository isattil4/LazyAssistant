package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.example.ui.theme.PulseAmber
import com.example.ui.theme.PulseBorder
import com.example.ui.theme.PulseCardBg
import com.example.ui.theme.PulseCardBgElevated
import com.example.ui.theme.PulseCyan
import com.example.ui.theme.PulseEmerald
import com.example.ui.theme.TextMutedDark
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.viewmodel.DeskPulseViewModel

@Composable
fun GuideScreen() {
    val context = LocalContext.current
    var copiedScript by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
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
                    text = "Follow these quick steps to connect your computer and VLC media player",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                )
            }
        }

        // Section 1: 1-File Python PC Companion Server
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("companion_server_guide_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.4f), PulseBorder)))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                                text = "1. PC Companion Server",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = "Handles Shutdown, Hibernate, Sleep & Volume",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "DeskPulse communicates with a tiny 1-file Python script on your PC. It works seamlessly on Windows, macOS, and Linux without any bloat.",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 20.sp)
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Code snippet box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0A0F1A))
                            .border(1.dp, PulseBorder, RoundedCornerShape(8.dp))
                            .padding(12.dp)
                    ) {
                        Column {
                            Text(
                                text = "# Step 1: Install requirements (in terminal/cmd)",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark, fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                text = "pip install flask pycaw",
                                style = MaterialTheme.typography.bodySmall.copy(color = PulseCyan, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                text = "# (pycaw enables native Windows Core Audio volume)",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "# Step 2: Run server",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark, fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                text = "python deskpulse_server.py",
                                style = MaterialTheme.typography.bodySmall.copy(color = PulseEmerald, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("deskpulse_server.py", DeskPulseViewModel.PYTHON_COMPANION_SCRIPT)
                            clipboard.setPrimaryClip(clip)
                            copiedScript = true
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (copiedScript) PulseEmerald else PulseCyan,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("copy_server_script_button")
                    ) {
                        Icon(
                            imageVector = if (copiedScript) Icons.Default.Done else Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (copiedScript) "Server Script Copied to Clipboard!" else "Copy Python Server Script (40 lines)",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Section 2: VLC HTTP Web Interface Setup
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vlc_guide_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseAmber.copy(alpha = 0.4f), PulseBorder)))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                                text = "2. Enable VLC Web Interface",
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

                    Spacer(modifier = Modifier.height(14.dp))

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

        // Section 3: Wake-on-LAN & Finding IP
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                                text = "3. Wake-on-LAN & IP Finding",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = "Power on PC from sleep over Wi-Fi",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "• Finding PC IP: Open command prompt/terminal on your PC and run 'ipconfig' (Windows) or 'ip a' (Linux). Look for IPv4 Address (e.g. 192.168.1.100).",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 20.sp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "• Finding MAC Address: In 'ipconfig /all', check Physical Address (e.g. 00:1A:2B:3C:4D:5E). Enter this in DeskPulse's PC Profile to wake your PC remotely!",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 20.sp)
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideStepItem(number: String, title: String, description: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(PulseAmber.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseAmber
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
