package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark

internal fun LazyListScope.guideVlcItems() {
    item {
        GuideSectionCard(
            tag = "vlc_web_setup_card",
            accentColor = PulseAmber,
            icon = Icons.Default.OndemandVideo,
            title = "1-Click VLC Setup",
            subtitle = "Connect VLC Media Player without digging into menus"
        ) {
            GuideStepItem(
                number = "1",
                title = "Install VLC (If Needed)",
                description = "If VLC isn't on your PC yet, the PC setup page gives you a direct 'Download VLC' link (or click 'Skip VLC' if you don't use it)."
            )
            GuideStepItem(
                number = "2",
                title = "Click 'Auto-Configure VLC (1-Click)'",
                description = "On your PC setup page (http://localhost:5000), click 'Auto-Configure VLC (1-Click)'. It turns on VLC remote control and sets a password for you automatically."
            )
            GuideStepItem(
                number = "3",
                title = "Restart VLC Once (If Already Open)",
                description = "If VLC was already open before step 2, close VLC and open it once so the setting takes effect. Next time, you can tap 'Launch VLC' straight from your phone!"
            )
            GuideTipBox(
                title = "Don't Wait Until You're at the PC",
                body = "If VLC is closed when you open the phone app, tap the 'Launch VLC' button inside the VLC player card—your PC opens VLC and brings it to the front automatically.",
                accentColor = PulseAmber
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "vlc_browse_playlist_card",
            accentColor = PulseCyan,
            icon = Icons.Default.FolderOpen,
            title = "Picking Folders, Streams & Playlists",
            subtitle = "Start a movie or clean up your queue from the couch"
        ) {
            GuideBadgeRow(
                badge = "FOLDER PICKER",
                badgeColor = PulseCyan,
                title = "Share Only the Folders You Pick",
                desc = "On the PC setup page, click 'Select Folder...' to choose folders like Movies or TV Shows with a normal Windows folder picker. All other PC folders stay private."
            )
            GuideBadgeRow(
                badge = "BROWSE & STREAM",
                badgeColor = PulseEmerald,
                title = "Browse Files, Recent Items & Video Links",
                desc = "Tap 'Browse & Stream' on your phone to pick a video, replay one of your last 4 recent items (or remove ones you don't want), or paste a direct video/radio link."
            )
            GuideBadgeRow(
                badge = "PLAYLIST & TOOLS",
                badgeColor = PulseAmber,
                title = "Manage Queue, Subtitles, Aspect Ratio & Crop",
                desc = "Open the Playlist sheet to jump tracks, remove single items, or clear the full list. Use Tracks/Tools to change audio, subtitles, text size, aspect ratio, or crop—and reset back to Default anytime."
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "vlc_finish_timer_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.Timer,
            title = "Sleep or Shut Down When Movie Ends",
            subtitle = "Great for falling asleep to a film"
        ) {
            androidx.compose.material3.Text(
                text = "Tap 'Finish Timer' inside the VLC card, pick an action (Sleep, Lock, Hibernate, or Shut Down), and choose:\n" +
                    "• After This Video: Triggers right after the current movie or episode finishes.\n" +
                    "• After Playlist Ends: Waits until the whole queue finishes.\n\n" +
                    "Before your PC sleeps or shuts down, a 30-second countdown notification appears on both your phone and PC tray so you can cancel with one tap if you're still watching.",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }
}
