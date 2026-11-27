package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark

internal fun LazyListScope.guideServerItems() {
    item {
        GuideSectionCard(
            tag = "quick_start_guide_card",
            accentColor = PulseCyan,
            icon = Icons.Default.QrCodeScanner,
            title = "Set Up in 3 Simple Steps",
            subtitle = "Get connected to your PC in about a minute"
        ) {
            GuideStepItem(
                number = "1",
                title = "Run the PC Installer",
                description = "Download and run the Lazy Assistant setup file on your Windows PC. Click Next through the installer—keep 'Launch at Windows sign-in' and 'Allow through Windows Firewall (Private)' checked."
            )
            GuideStepItem(
                number = "2",
                title = "Scan the QR Code on Your PC Screen",
                description = "When the installer finishes, your browser opens the Lazy Assistant setup page automatically. Make sure your phone and PC are on the same home Wi-Fi, then open Computers > Scan QR on your phone."
            )
            GuideStepItem(
                number = "3",
                title = "Control Your PC from the Couch",
                description = "Once paired, head back to the Dashboard tab to control volume, screen brightness, VLC movies, or PC sleep/shutdown."
            )
            GuideTipBox(
                title = "Prefer Typing Instead of Camera?",
                body = "Your phone can find nearby PCs on the same Wi-Fi automatically. Pick your PC from the list and type the 4-digit PIN shown at the top of the PC setup page."
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "pc_tray_guide_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.Computer,
            title = "Using the PC Setup Page & Tray Icon",
            subtitle = "Always tucked quietly near your Windows clock"
        ) {
            Text(
                text = "After installation, Lazy Assistant runs quietly in the background with no messy terminal windows:",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
            GuideBadgeRow(
                badge = "SYSTEM TRAY",
                badgeColor = PulseCyan,
                title = "Find the Lazy Assistant Icon Near the Clock",
                desc = "Click the small '^' arrow near your Windows clock if you don't see it. Right-click the icon anytime to reopen the QR code & settings page."
            )
            GuideBadgeRow(
                badge = "START MENU",
                badgeColor = PulseEmerald,
                title = "Already Running?",
                desc = "Opening Lazy Assistant again from your Desktop or Start Menu simply pops up your PC settings page—it never starts a duplicate copy."
            )
            GuideBadgeRow(
                badge = "AUTO START",
                badgeColor = PulseCyan,
                title = "Launch When Windows Starts",
                desc = "Turn 'Start with Windows' on or off anytime from either the tray menu or the PC setup page so your remote works as soon as your PC turns on."
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "wifi_adapter_guide_card",
            accentColor = PulseCyan,
            icon = Icons.Default.Wifi,
            title = "Home Wi-Fi & IP Changes",
            subtitle = "Zero manual network settings needed"
        ) {
            Text(
                text = "• Same Wi-Fi Recommended: Connect your phone and PC to the same home router (Wi-Fi or Ethernet on the same router both work).\n" +
                    "• Automatic Wi-Fi Pick: If your PC also has a VPN or virtual adapter, Lazy Assistant automatically picks your real home Wi-Fi or Ethernet connection.\n" +
                    "• Automatic QR Refresh: If your home router changes your PC's address later, the PC setup page shows an alert and refreshes the QR code automatically.",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }
}
