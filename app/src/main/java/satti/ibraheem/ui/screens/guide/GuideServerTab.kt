package satti.ibraheem.ui.screens.guide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextPrimaryDark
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

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.guideServerItems(
    onOpenQrScan: (() -> Unit)? = null,
    onOpenDevices: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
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
            if (onOpenQrScan != null || onOpenDevices != null || onOpenSettings != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onOpenQrScan != null) {
                        FilledTonalButton(
                            onClick = onOpenQrScan,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = PulseCyan.copy(alpha = 0.16f),
                                contentColor = PulseCyan
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("guide_quick_scan_qr_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.guide_quick_scan_qr),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }

                    if (onOpenDevices != null) {
                        OutlinedButton(
                            onClick = onOpenDevices,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, PulseBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = TextPrimaryDark
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("guide_quick_devices_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Devices,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.guide_quick_open_devices),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }

                    if (onOpenSettings != null) {
                        OutlinedButton(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, PulseBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = TextSecondaryDark
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("guide_quick_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.guide_quick_open_settings),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }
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
