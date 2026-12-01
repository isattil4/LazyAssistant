package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark

private val GUIDE_START_STEPS = listOf(
    GuideStepSpec("1", R.string.guide_start_step1_title, R.string.guide_start_step1_desc),
    GuideStepSpec("2", R.string.guide_start_step2_title, R.string.guide_start_step2_desc),
    GuideStepSpec("3", R.string.guide_start_step3_title, R.string.guide_start_step3_desc)
)

private val GUIDE_TRAY_BADGES = listOf(
    GuideBadgeSpec(R.string.guide_tray_badge1, GuideAccent.CYAN, R.string.guide_tray_item1_title, R.string.guide_tray_item1_desc),
    GuideBadgeSpec(R.string.guide_tray_badge2, GuideAccent.EMERALD, R.string.guide_tray_item2_title, R.string.guide_tray_item2_desc),
    GuideBadgeSpec(R.string.guide_tray_badge3, GuideAccent.CYAN, R.string.guide_tray_item3_title, R.string.guide_tray_item3_desc)
)

internal fun LazyListScope.guideServerItems() {
    item {
        GuideSectionCard(
            tag = "quick_start_guide_card",
            accentColor = PulseCyan,
            icon = Icons.Default.QrCodeScanner,
            title = stringResource(R.string.guide_start_title),
            subtitle = stringResource(R.string.guide_start_subtitle)
        ) {
            GuideStepList(GUIDE_START_STEPS)
            GuideTipBox(
                title = stringResource(R.string.guide_start_tip_title),
                body = stringResource(R.string.guide_start_tip_body)
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "pc_tray_guide_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.Computer,
            title = stringResource(R.string.guide_tray_title),
            subtitle = stringResource(R.string.guide_tray_subtitle)
        ) {
            Text(
                text = stringResource(R.string.guide_tray_intro),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
            GuideBadgeList(GUIDE_TRAY_BADGES)
        }
    }

    item {
        GuideSectionCard(
            tag = "wifi_adapter_guide_card",
            accentColor = PulseCyan,
            icon = Icons.Default.Wifi,
            title = stringResource(R.string.guide_wifi_title),
            subtitle = stringResource(R.string.guide_wifi_subtitle)
        ) {
            Text(
                text = stringResource(R.string.guide_wifi_body),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }
}
