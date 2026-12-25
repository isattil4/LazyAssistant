package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextSecondaryDark

private val GUIDE_VLC_STEPS = listOf(
    GuideStepSpec("1", R.string.guide_vlc_step1_title, R.string.guide_vlc_step1_desc),
    GuideStepSpec("2", R.string.guide_vlc_step2_title, R.string.guide_vlc_step2_desc),
    GuideStepSpec("3", R.string.guide_vlc_step3_title, R.string.guide_vlc_step3_desc)
)

private val GUIDE_VLC_MEDIA_BADGES = listOf(
    GuideBadgeSpec(R.string.guide_vlc_media_badge1, GuideAccent.CYAN, R.string.guide_vlc_media_item1_title, R.string.guide_vlc_media_item1_desc),
    GuideBadgeSpec(R.string.guide_vlc_media_badge2, GuideAccent.EMERALD, R.string.guide_vlc_media_item2_title, R.string.guide_vlc_media_item2_desc),
    GuideBadgeSpec(R.string.guide_vlc_media_badge3, GuideAccent.AMBER, R.string.guide_vlc_media_item3_title, R.string.guide_vlc_media_item3_desc),
    GuideBadgeSpec(R.string.guide_vlc_media_badge4, GuideAccent.CYAN, R.string.guide_vlc_media_item4_title, R.string.guide_vlc_media_item4_desc),
    GuideBadgeSpec(R.string.guide_vlc_media_badge5, GuideAccent.EMERALD, R.string.guide_vlc_media_item5_title, R.string.guide_vlc_media_item5_desc)
)

internal fun LazyListScope.guideVlcItems() {
    item {
        GuideSectionCard(
            tag = "vlc_web_setup_card",
            accentColor = PulseAmber,
            icon = Icons.Default.OndemandVideo,
            title = stringResource(R.string.guide_vlc_setup_title),
            subtitle = stringResource(R.string.guide_vlc_setup_subtitle)
        ) {
            GuideStepList(GUIDE_VLC_STEPS)
            GuideTipBox(
                title = stringResource(R.string.guide_vlc_tip_title),
                body = stringResource(R.string.guide_vlc_tip_body),
                accentColor = PulseAmber
            )
        }
    }

    item {
        GuideSectionCard(
            tag = "vlc_browse_playlist_card",
            accentColor = PulseCyan,
            icon = Icons.Default.FolderOpen,
            title = stringResource(R.string.guide_vlc_media_title),
            subtitle = stringResource(R.string.guide_vlc_media_subtitle)
        ) {
            GuideBadgeList(GUIDE_VLC_MEDIA_BADGES)
        }
    }

    item {
        GuideSectionCard(
            tag = "vlc_finish_timer_card",
            accentColor = PulseEmerald,
            icon = Icons.Default.Timer,
            title = stringResource(R.string.guide_vlc_timer_title),
            subtitle = stringResource(R.string.guide_vlc_timer_subtitle)
        ) {
            Text(
                text = stringResource(R.string.guide_vlc_timer_body),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    lineHeight = 19.sp
                )
            )
        }
    }
}
