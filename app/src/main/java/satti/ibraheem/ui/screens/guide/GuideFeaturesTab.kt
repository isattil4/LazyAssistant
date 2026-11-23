package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextSecondaryDark

internal fun LazyListScope.guideFeaturesItems() {
    item {
        GuideSectionCard(
            tag = "qs_tiles_guide_card",
            accentColor = PulseCyan,
            icon = Icons.Default.Bolt,
            title = "Android Quick Settings Tiles",
            subtitle = "One-tap PC shortcuts in your phone's notification shade"
        ) {
            Text(
                text = "Swipe down from the top of your phone twice, tap the Pencil (Edit) button, and drag any of these Lazy Assistant buttons up into your quick tiles:",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
            GuideBadgeRow("SLEEP", PulseAmber, "Sleep PC", "Puts your default PC to sleep immediately.")
            GuideBadgeRow("MUTE", PulseEmerald, "Mute / Unmute", "Toggles your PC's sound and shows mute status on the tile.")
            GuideBadgeRow("LOCK", Color(0xFFA855F7), "Lock PC", "Locks your Windows screen right away when you walk away.")
            GuideBadgeRow("HIBERNATE", PulseCyan, "Hibernate PC", "Saves open apps and powers down.")
            GuideBadgeRow("RESTART", Color(0xFF3B82F6), "Restart PC", "Restarts cleanly (with an optional safety countdown in Settings).")
            GuideBadgeRow("SHUTDOWN", PulseRose, "Shut Down PC", "Turns off your PC safely (supports countdown delay & unlock lock in Settings).")

            GuideTipBox(
                title = "Prevent Accidental Taps",
                body = "In the app's Settings tab, turn on 'Require Device Unlock' so power tiles won't fire while your phone is locked, or add a 5s–60s safety delay before Restart or Shutdown."
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "sharing_roles_guide_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.People,
            title = "Sharing with Family (Admin vs. Guest)",
            subtitle = "Let others control the movie without touching power buttons"
        ) {
            GuideBadgeRow(
                badge = "ADMIN QR",
                badgeColor = PulseCyan,
                title = "Your Own Phone — Full Control",
                desc = "Scan the Admin QR code on the PC page for full access, including Sleep, Restart, Shutdown, Finish Timers, and removing paired phones."
            )
            GuideBadgeRow(
                badge = "GUEST QR",
                badgeColor = PulseEmerald,
                title = "Friends & Family — Safe Remote Only",
                desc = "Switch to the Guest QR tab on your PC so others can control volume, brightness, and VLC playback without being able to turn off your PC or view your Admin PIN."
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "comfort_features_card",
            accentColor = PulseAmber,
            icon = Icons.Default.AutoAwesome,
            title = "Handy Everyday Extras",
            subtitle = "Custom layout, multi-monitor, and switching phones"
        ) {
            Text(
                text = "• Customize Dashboard: Open Settings > Dashboard Layout to drag or move Audio, Brightness, VLC, and Power cards into the order you prefer.\n" +
                    "• Multi-Monitor Brightness: If your PC has two or more monitors, tap 'All Displays' or pick a specific screen right above the brightness slider.\n" +
                    "• Moving to a New Phone: Open Computers > Backup to copy or share your saved PCs and restore them on a new phone in one paste.\n" +
                    "• Try Without a PC (Demo Mode): Toggle Demo Mode in Settings anytime to preview how every button works.",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "wol_guide_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.PowerSettingsNew,
            title = "Wake Up Your PC (Wake-on-LAN)",
            subtitle = "Power on a sleeping desktop over your home network"
        ) {
            Text(
                text = "If your desktop motherboard/network card has 'Wake on LAN / Wake on Magic Packet' enabled in Windows Device Manager or BIOS, enter your PC's network MAC address in Computers > Edit PC to wake it up remotely from sleep.",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }
}
