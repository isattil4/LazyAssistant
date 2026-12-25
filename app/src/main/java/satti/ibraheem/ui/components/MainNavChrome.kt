package satti.ibraheem.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
private fun NavTabIconWithBadge(
    tab: LazyAssNavTab,
    isSelected: Boolean,
    showDevicesBadge: Boolean
) {
    val showDot = tab == LazyAssNavTab.PROFILES && showDevicesBadge
    CornerDotIcon(
        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
        contentDescription = stringResource(tab.titleRes),
        dotColor = if (showDot) PulseCyan else null,
        dotSize = 7.dp,
        dotTestTag = if (showDot) "nav_tab_devices_badge" else null
    )
}

@Composable
private fun NavTabLabel(
    tab: LazyAssNavTab,
    isSelected: Boolean,
    isLargeFontScale: Boolean
) {
    Text(
        text = stringResource(tab.titleRes),
        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
        fontSize = 11.sp,
        maxLines = if (isLargeFontScale) 2 else 1,
        softWrap = isLargeFontScale,
        textAlign = TextAlign.Center,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun LazyAssNavRail(
    currentTab: LazyAssNavTab,
    showDevicesBadge: Boolean,
    onSelectTab: (LazyAssNavTab) -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale > 1.15f
    val itemColors = NavigationRailItemDefaults.colors(
        selectedIconColor = PulseCyan,
        selectedTextColor = PulseCyan,
        indicatorColor = PulseCyan.copy(alpha = 0.16f),
        unselectedIconColor = TextSecondaryDark,
        unselectedTextColor = TextMutedDark
    )
    Row(modifier = Modifier.fillMaxHeight()) {
        NavigationRail(
            containerColor = PulseCardBg,
            contentColor = TextPrimaryDark,
            windowInsets = NavigationRailDefaults.windowInsets,
            modifier = Modifier
                .fillMaxHeight()
                .testTag("lazyass_navigation_rail")
        ) {
            Spacer(modifier = Modifier.weight(1f))
            LazyAssNavTab.entries.forEach { tab ->
                val isSelected = currentTab == tab
                NavigationRailItem(
                    selected = isSelected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        NavTabIconWithBadge(
                            tab = tab,
                            isSelected = isSelected,
                            showDevicesBadge = showDevicesBadge
                        )
                    },
                    label = {
                        NavTabLabel(
                            tab = tab,
                            isSelected = isSelected,
                            isLargeFontScale = isLargeFontScale
                        )
                    },
                    colors = itemColors,
                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                )
            }
            Spacer(modifier = Modifier.weight(1f))
        }
        VerticalDivider(color = PulseBorder, thickness = 1.dp)
    }
}

@Composable
fun LazyAssBottomNav(
    currentTab: LazyAssNavTab,
    showDevicesBadge: Boolean,
    onSelectTab: (LazyAssNavTab) -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale > 1.15f
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = PulseCyan,
        selectedTextColor = PulseCyan,
        indicatorColor = PulseCyan.copy(alpha = 0.16f),
        unselectedIconColor = TextSecondaryDark,
        unselectedTextColor = TextMutedDark
    )
    Column {
        HorizontalDivider(color = PulseBorder, thickness = 1.dp)
        NavigationBar(
            containerColor = PulseCardBg,
            contentColor = TextPrimaryDark,
            tonalElevation = 0.dp,
            modifier = Modifier.testTag("lazyass_bottom_navigation")
        ) {
            LazyAssNavTab.entries.forEach { tab ->
                val isSelected = currentTab == tab
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        NavTabIconWithBadge(
                            tab = tab,
                            isSelected = isSelected,
                            showDevicesBadge = showDevicesBadge
                        )
                    },
                    label = {
                        NavTabLabel(
                            tab = tab,
                            isSelected = isSelected,
                            isLargeFontScale = isLargeFontScale
                        )
                    },
                    colors = itemColors,
                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                )
            }
        }
    }
}
