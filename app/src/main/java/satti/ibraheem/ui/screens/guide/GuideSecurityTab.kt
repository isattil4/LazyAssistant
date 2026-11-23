package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark

internal fun LazyListScope.guideSecurityItems() {
    item {
        GuideSectionCard(
            tag = "security_overview_card",
            accentColor = PulseCyan,
            icon = Icons.Default.Shield,
            title = "Built-In Home Privacy",
            subtitle = "Automatic protection with zero security setup required"
        ) {
            GuideBadgeRow(
                badge = "LOCAL ONLY",
                badgeColor = PulseEmerald,
                title = "Stays Inside Your Home Wi-Fi",
                desc = "There are no accounts or cloud servers. Your phone talks directly to your PC over your local network."
            )
            GuideBadgeRow(
                badge = "ENCRYPTED",
                badgeColor = PulseCyan,
                title = "Encrypted & Device-Approved",
                desc = "Only phones you explicitly pair via QR code or your 4-digit PIN can control your PC, and every request is encrypted."
            )
            GuideBadgeRow(
                badge = "PC-ONLY SETTINGS",
                badgeColor = PulseAmber,
                title = "Setup Page Locked to Your PC",
                desc = "The settings and QR dashboard only opens on your computer screen itself—other devices on the Wi-Fi cannot view or change it."
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "admin_controls_guide_card",
            accentColor = PulseAmber,
            icon = Icons.Default.Lock,
            title = "Managing Paired Devices",
            subtitle = "Remove access in one click anytime"
        ) {
            Text(
                text = "• Remove a Phone Anytime: Open the PC setup page (right-click the tray icon > Open Dashboard) and click 'Revoke' next to any phone to block it immediately.\n" +
                    "• Reset Everything Quickly: Click 'Rotate Token' or 'Randomize PIN' on the PC page if you ever want to disconnect old sessions and start fresh.",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "troubleshooting_guide_card",
            accentColor = PulseCyan,
            icon = Icons.Default.Build,
            title = "Quick Troubleshooting",
            subtitle = "Fast fixes for the most common hiccups"
        ) {
            GuideBadgeRow(
                badge = "OFFLINE PC",
                badgeColor = PulseAmber,
                title = "Phone Can't Find or Reach PC?",
                desc = "Check that both devices are on the same home Wi-Fi (not mobile data or a guest Wi-Fi isolated network), and make sure Lazy Assistant is running in your Windows system tray."
            )
            GuideBadgeRow(
                badge = "OFFLINE VLC",
                badgeColor = PulseCyan,
                title = "VLC Shows Offline?",
                desc = "Tap 'Launch VLC' in the phone app. If it still says offline, open the PC setup page and click 'Auto-Configure VLC (1-Click)', then restart VLC once."
            )
            GuideBadgeRow(
                badge = "LOGS",
                badgeColor = PulseEmerald,
                title = "Automatic Log Cleanup",
                desc = "Your PC keeps diagnostic logs for only the last 30 days automatically, so they never pile up and waste disk space."
            )
        }
    }
}
