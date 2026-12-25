package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark

private val GUIDE_QS_BADGES = listOf(
    GuideBadgeSpec(R.string.guide_qs_badge_sleep, GuideAccent.AMBER, R.string.tile_sleep_label, R.string.guide_qs_sleep_desc),
    GuideBadgeSpec(R.string.guide_qs_badge_mute, GuideAccent.EMERALD, R.string.guide_qs_mute_title, R.string.guide_qs_mute_desc),
    GuideBadgeSpec(R.string.guide_qs_badge_lock, GuideAccent.PURPLE, R.string.tile_lock_label, R.string.guide_qs_lock_desc),
    GuideBadgeSpec(R.string.guide_qs_badge_hibernate, GuideAccent.CYAN, R.string.tile_hibernate_label, R.string.guide_qs_hibernate_desc),
    GuideBadgeSpec(R.string.guide_qs_badge_restart, GuideAccent.BLUE, R.string.tile_restart_label, R.string.guide_qs_restart_desc),
    GuideBadgeSpec(R.string.guide_qs_badge_shutdown, GuideAccent.ROSE, R.string.guide_qs_shutdown_title, R.string.guide_qs_shutdown_desc)
)

private val GUIDE_ROLE_BADGES = listOf(
    GuideBadgeSpec(R.string.guide_roles_badge_admin, GuideAccent.CYAN, R.string.guide_roles_admin_title, R.string.guide_roles_admin_desc),
    GuideBadgeSpec(R.string.guide_roles_badge_guest, GuideAccent.EMERALD, R.string.guide_roles_guest_title, R.string.guide_roles_guest_desc)
)

internal fun LazyListScope.guideFeaturesItems() {
    item {
        GuideSectionCard(
            tag = "qs_tiles_guide_card",
            accentColor = PulseCyan,
            icon = Icons.Default.Bolt,
            title = stringResource(R.string.guide_qs_title),
            subtitle = stringResource(R.string.guide_qs_subtitle)
        ) {
            Text(
                text = stringResource(R.string.guide_qs_intro),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
            GuideBadgeList(GUIDE_QS_BADGES)

            GuideTipBox(
                title = stringResource(R.string.guide_qs_tip_title),
                body = stringResource(R.string.guide_qs_tip_body)
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "sharing_roles_guide_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.People,
            title = stringResource(R.string.guide_roles_title),
            subtitle = stringResource(R.string.guide_roles_subtitle)
        ) {
            GuideBadgeList(GUIDE_ROLE_BADGES)
        }
    }

    item {
        GuideSectionCard(
            tag = "comfort_features_card",
            accentColor = PulseAmber,
            icon = Icons.Default.AutoAwesome,
            title = stringResource(R.string.guide_extras_title),
            subtitle = stringResource(R.string.guide_extras_subtitle)
        ) {
            Text(
                text = stringResource(R.string.guide_extras_body),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
            GuideTipBox(
                title = stringResource(R.string.guide_extras_updates_title),
                body = stringResource(R.string.guide_extras_updates_body),
                accentColor = PulseAmber
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "wol_guide_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.PowerSettingsNew,
            title = stringResource(R.string.guide_wol_title),
            subtitle = stringResource(R.string.guide_wol_subtitle)
        ) {
            Text(
                text = stringResource(R.string.guide_wol_body),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }
}
