package satti.ibraheem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveChipGrid
import satti.ibraheem.ui.screens.guide.GuideTab
import satti.ibraheem.ui.screens.guide.guideFeaturesItems
import satti.ibraheem.ui.screens.guide.guideSecurityItems
import satti.ibraheem.ui.screens.guide.guideServerItems
import satti.ibraheem.ui.screens.guide.guideVlcItems
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun GuideScreen(
    modifier: Modifier = Modifier,
    onOpenQrScan: (() -> Unit)? = null,
    onOpenDevices: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
    var selectedTab by rememberSaveable { mutableStateOf(GuideTab.START) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.guide_header_title),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                )
                Text(
                    text = stringResource(R.string.guide_header_subtitle),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                )
            }
        }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PulseCardBgElevated)
                    .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                    .padding(4.dp)
            ) {
                AdaptiveChipGrid(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 4.dp,
                    verticalSpacing = 4.dp
                ) {
                    GuideTab.entries.forEach { tab ->
                        val isSelected = selectedTab == tab
                        val tabTitle = stringResource(tab.titleRes)
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) PulseCyan.copy(alpha = 0.22f) else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (isSelected) PulseCyan.copy(alpha = 0.6f) else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .selectable(
                                    selected = isSelected,
                                    role = Role.Tab,
                                    onClick = { selectedTab = tab }
                                )
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                                .testTag("guide_tab_${tab.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    tint = if (isSelected) PulseCyan else TextMutedDark,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = tabTitle,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (isSelected) PulseCyan else TextSecondaryDark,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.sp,
                                        textAlign = TextAlign.Center
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        when (selectedTab) {
            GuideTab.START -> guideServerItems(
                onOpenQrScan = onOpenQrScan,
                onOpenDevices = onOpenDevices,
                onOpenSettings = onOpenSettings
            )
            GuideTab.VLC -> guideVlcItems()
            GuideTab.SHORTCUTS -> guideFeaturesItems()
            GuideTab.HELP -> guideSecurityItems()
        }
    }
}
