package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark

private val GUIDE_PRIVACY_BADGES = listOf(
    GuideBadgeSpec(R.string.guide_priv_badge1, GuideAccent.EMERALD, R.string.guide_priv_item1_title, R.string.guide_priv_item1_desc),
    GuideBadgeSpec(R.string.guide_priv_badge2, GuideAccent.CYAN, R.string.guide_priv_item2_title, R.string.guide_priv_item2_desc),
    GuideBadgeSpec(R.string.guide_priv_badge3, GuideAccent.AMBER, R.string.guide_priv_item3_title, R.string.guide_priv_item3_desc)
)

private val GUIDE_TROUBLE_BADGES = listOf(
    GuideBadgeSpec(R.string.guide_trouble_badge1, GuideAccent.AMBER, R.string.guide_trouble_item1_title, R.string.guide_trouble_item1_desc),
    GuideBadgeSpec(R.string.guide_trouble_badge2, GuideAccent.CYAN, R.string.guide_trouble_item2_title, R.string.guide_trouble_item2_desc),
    GuideBadgeSpec(R.string.guide_trouble_badge3, GuideAccent.EMERALD, R.string.guide_trouble_item3_title, R.string.guide_trouble_item3_desc)
)

internal fun LazyListScope.guideSecurityItems() {
    item {
        GuideSectionCard(
            tag = "security_overview_card",
            accentColor = PulseCyan,
            icon = Icons.Default.Shield,
            title = stringResource(R.string.guide_priv_title),
            subtitle = stringResource(R.string.guide_priv_subtitle)
        ) {
            GuideBadgeList(GUIDE_PRIVACY_BADGES)
        }
    }

    item {
        GuideSectionCard(
            tag = "admin_controls_guide_card",
            accentColor = PulseAmber,
            icon = Icons.Default.Lock,
            title = stringResource(R.string.guide_manage_title),
            subtitle = stringResource(R.string.guide_manage_subtitle)
        ) {
            Text(
                text = stringResource(R.string.guide_manage_body),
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
            title = stringResource(R.string.guide_trouble_title),
            subtitle = stringResource(R.string.guide_trouble_subtitle)
        ) {
            GuideBadgeList(GUIDE_TROUBLE_BADGES)
        }
    }
}
