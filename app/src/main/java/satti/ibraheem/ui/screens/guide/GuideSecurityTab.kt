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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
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
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

internal fun LazyListScope.guideSecurityItems(
    copiedItem: String?,
    onCopy: (String, String) -> Unit
) {
    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("security_overview_card"),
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
                        desc = "Auto-generates self-signed TLS certificates on startup. All control calls, streams, and payloads are fully encrypted over the wire with Trust-On-First-Use (TOFU) pinning."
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

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("qr_pairing_guide_card"),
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

    item {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin_controls_guide_card"),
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
                        onCopy("cli_token", "python lazy_assistant_server.py --token my_secret_token")
                    },
                    isCopied = copiedItem == "cli_token"
                )
            }
        }
    }
}
