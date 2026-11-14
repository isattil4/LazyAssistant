package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OndemandVideo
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
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

internal fun LazyListScope.guideVlcItems() {
    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vlc_web_setup_card"),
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
