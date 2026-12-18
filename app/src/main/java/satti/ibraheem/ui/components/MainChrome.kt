package satti.ibraheem.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.PulseSkyAccent
import satti.ibraheem.ui.theme.PulseSurfaceHighlight
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.ui.theme.withMonoNumerals
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

enum class LazyAssNavTab(
    @param:StringRes val titleRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DASHBOARD(R.string.nav_control, Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    VLC(R.string.nav_vlc, Icons.Filled.OndemandVideo, Icons.Outlined.OndemandVideo),
    PROFILES(R.string.nav_devices, Icons.Filled.Devices, Icons.Outlined.Devices),
    GUIDE(
        R.string.nav_guide,
        Icons.AutoMirrored.Filled.HelpOutline,
        Icons.AutoMirrored.Outlined.HelpOutline
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LazyAssTopBar(
    state: LazyAssUiState,
    onSelectProfile: (PcProfile) -> Unit,
    onOpenConnectionStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfiles: () -> Unit
) {
    LazyAssTopBarContent(
        effectiveProfileName = state.effectiveProfile?.name,
        profiles = state.profiles,
        overallStatus = state.overallStatus,
        primaryLatencyMs = state.primaryLatencyMs,
        hasAvailableUpdateBadge = state.hasAvailableUpdateBadge,
        onSelectProfile = onSelectProfile,
        onOpenConnectionStatus = onOpenConnectionStatus,
        onOpenSettings = onOpenSettings,
        onOpenProfiles = onOpenProfiles
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LazyAssTopBarContent(
    effectiveProfileName: String?,
    profiles: List<PcProfile>,
    overallStatus: OverallConnectionStatus,
    primaryLatencyMs: Long?,
    hasAvailableUpdateBadge: Boolean,
    onSelectProfile: (PcProfile) -> Unit,
    onOpenConnectionStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfiles: () -> Unit
) {
    var expandedDropdown by rememberSaveable { mutableStateOf(false) }

    val (targetStatusColor, statusText) = when (overallStatus) {
        OverallConnectionStatus.SIMULATED -> Pair(PulseCyan, stringResource(R.string.common_demo))
        OverallConnectionStatus.ONLINE -> Pair(
            PulseEmerald,
            stringResource(R.string.topbar_latency_ms, primaryLatencyMs ?: 8)
        )
        OverallConnectionStatus.PARTIAL -> Pair(PulseAmber, stringResource(R.string.common_partial))
        OverallConnectionStatus.OFFLINE -> Pair(PulseRose, stringResource(R.string.common_offline))
    }
    val statusColor by animateColorAsState(
        targetValue = targetStatusColor,
        animationSpec = tween(durationMillis = 260),
        label = "topbar_status_color"
    )
    val shouldPulseDot = overallStatus == OverallConnectionStatus.ONLINE ||
        overallStatus == OverallConnectionStatus.PARTIAL
    val dotAlphaState = rememberPulseDotAlpha(shouldPulseDot)

    Column {
        TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(PulseCyan, PulseSkyAccent)
                            )
                        )
                        .border(1.dp, PulseSurfaceHighlight, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = stringResource(R.string.topbar_logo_cd),
                        tint = PulseOnCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expandedDropdown = true }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = TextPrimaryDark,
                            letterSpacing = 0.5.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = effectiveProfileName ?: stringResource(R.string.topbar_select_pc),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = stringResource(R.string.topbar_choose_pc_cd),
                                tint = PulseCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = expandedDropdown,
                            onDismissRequest = { expandedDropdown = false },
                            modifier = Modifier.background(PulseCardBgElevated)
                        ) {
                            profiles.forEach { profile ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                profile.name,
                                                color = TextPrimaryDark,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                profile.host,
                                                color = TextSecondaryDark,
                                                fontSize = 11.sp
                                            )
                                        }
                                    },
                                    onClick = {
                                        onSelectProfile(profile)
                                        expandedDropdown = false
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.topbar_manage_computers),
                                        color = PulseCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                onClick = {
                                    expandedDropdown = false
                                    onOpenProfiles()
                                }
                            )
                        }
                    }
                }
            }
        },
        actions = {

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onOpenConnectionStatus)
                    .testTag("top_bar_connection_pill"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(statusColor.copy(alpha = 0.15f))
                        .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .alpha(dotAlphaState.value)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(
                                color = statusColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("top_bar_settings_button")
            ) {
                val settingsCd = stringResource(
                    if (hasAvailableUpdateBadge) {
                        R.string.topbar_settings_update_cd
                    } else {
                        R.string.topbar_settings_cd
                    }
                )
                CornerDotIcon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = settingsCd,
                    tint = TextSecondaryDark,
                    dotColor = if (hasAvailableUpdateBadge) PulseEmerald else null,
                    dotSize = 8.dp,
                    dotTestTag = "top_bar_settings_update_badge"
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = PulseCardBg,
            titleContentColor = TextPrimaryDark
        )
    )
        HorizontalDivider(color = PulseBorder, thickness = 1.dp)
    }
}

@Composable
private fun rememberPulseDotAlpha(shouldPulse: Boolean): State<Float> {
    if (!shouldPulse) {
        return remember { mutableFloatStateOf(1f) }
    }
    val pulseTransition = rememberInfiniteTransition(label = "status_dot_pulse")
    return pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "status_dot_alpha"
    )
}

@Composable
private fun CornerDotIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    tint: Color = LocalContentColor.current,
    dotColor: Color?,
    dotSize: Dp = 8.dp,
    dotTestTag: String? = null
) {
    if (dotColor == null) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        return
    }

    Box(contentAlignment = Alignment.Center) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 2.dp, y = 2.dp)
                .size(dotSize + 2.dp)
                .clip(CircleShape)
                .background(dotColor)
                .border(1.dp, PulseCardBg, CircleShape)
                .let { base -> if (dotTestTag != null) base.testTag(dotTestTag) else base }
        )
    }
}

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
