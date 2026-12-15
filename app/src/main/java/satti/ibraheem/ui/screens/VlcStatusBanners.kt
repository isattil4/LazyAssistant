package satti.ibraheem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun VlcAlertBannerContainer(
    accentColor: Color,
    cornerRadius: Dp = 12.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    testTag: String? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accentColor.copy(alpha = 0.14f))
            .border(1.dp, accentColor.copy(alpha = 0.44f), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        content = content
    )
}

@Composable
fun VlcReconnectionBanner(
    reconnectionState: ReconnectionState,
    onRefresh: () -> Unit
) {
    val accent = if (reconnectionState.isReconnecting) PulseAmber else PulseRose
    VlcAlertBannerContainer(accentColor = accent) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (reconnectionState.isReconnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = PulseAmber,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = PulseRose,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column {
                    Text(
                        text = if (reconnectionState.isReconnecting) {
                            stringResource(R.string.vlc_reconnecting_in, reconnectionState.nextRetrySeconds)
                        } else {
                            stringResource(R.string.vlc_reconnect_exhausted, reconnectionState.maxAttempts)
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    )
                    Text(
                        text = if (reconnectionState.isReconnecting) {
                            stringResource(
                                R.string.vlc_reconnect_attempt,
                                reconnectionState.attempt,
                                reconnectionState.maxAttempts
                            )
                        } else {
                            stringResource(R.string.vlc_reconnect_lost, reconnectionState.maxAttempts)
                        },
                        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                    )
                }
            }

            TextButton(
                onClick = onRefresh,
                colors = ButtonDefaults.textButtonColors(contentColor = accent),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text(stringResource(R.string.common_refresh), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun VlcInstanceWarningBanner(
    instanceCount: Int,
    isVlcHttpConnected: Boolean,
    message: String,
    onRefresh: () -> Unit
) {
    val accent = if (isVlcHttpConnected) PulseAmber else PulseRose
    val title = when {
        !isVlcHttpConnected && instanceCount > 1 ->
            stringResource(R.string.vlc_instances_offline_multi, instanceCount)
        !isVlcHttpConnected && instanceCount == 1 ->
            stringResource(R.string.vlc_instances_offline_single)
        instanceCount > 1 ->
            stringResource(R.string.vlc_instances_open_multi, instanceCount)
        else ->
            stringResource(R.string.vlc_instances_notice)
    }

    VlcAlertBannerContainer(
        accentColor = accent,
        testTag = "vlc_instance_warning_banner"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                )
            }
            TextButton(
                onClick = onRefresh,
                colors = ButtonDefaults.textButtonColors(contentColor = accent),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text(stringResource(R.string.common_refresh), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun VlcEndActionBanner(
    endAction: VlcEndActionState,
    onOpenSheet: () -> Unit,
    onCancel: () -> Unit,
    canCancel: Boolean = true
) {
    val actionTitle = endAction.action?.title ?: stringResource(R.string.vlc_end_action_fallback)
    val modeLabel = endAction.mode?.label ?: stringResource(R.string.vlc_end_mode_fallback)
    val countdown = endAction.countdownSecondsRemaining
    val accent = if (countdown != null) PulseRose else PulseAmber

    val headline = if (countdown != null) {
        stringResource(R.string.vlc_end_action_countdown, actionTitle, countdown)
    } else {
        stringResource(R.string.vlc_end_action_armed, actionTitle)
    }
    val subtitle = when {
        countdown != null -> stringResource(
            if (canCancel) R.string.vlc_end_action_finished else R.string.vlc_end_action_finished_guest,
            modeLabel
        )
        !endAction.warning.isNullOrBlank() -> "${endAction.warning}"
        else -> stringResource(R.string.vlc_end_action_grace, modeLabel, endAction.graceSeconds)
    }

    VlcAlertBannerContainer(
        accentColor = accent,
        testTag = "vlc_end_action_banner",
        onClick = if (canCancel) onOpenSheet else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = headline,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                )
            }
            if (canCancel) {
                TextButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.textButtonColors(contentColor = accent),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("vlc_end_action_cancel_button")
                ) {
                    Text(stringResource(R.string.common_cancel), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

internal fun LazyListScope.vlcBannerItems(
    state: LazyAssUiState,
    staticVlc: VlcStatus,
    isAdmin: Boolean,
    actions: VlcActions,
    onOpenEndActionSheet: () -> Unit,
    onOpenMediaBrowserSheet: () -> Unit
) {
    if (state.isSimulatedMode) {
        item(key = "vlc_demo_strip") {
            Box(modifier = Modifier.animateItem()) {
                VlcDemoShowcaseStrip(
                    vlc = staticVlc,
                    onCycleSample = actions.onCycleDemoVlc,
                    onExitDemo = actions.onExitDemo
                )
            }
        }
    }

    if (state.reconnectionState.isReconnecting || state.reconnectionState.hasExhaustedRetries) {
        item(key = "vlc_reconnection_banner") {
            Box(modifier = Modifier.animateItem()) {
                VlcReconnectionBanner(
                    reconnectionState = state.reconnectionState,
                    onRefresh = actions.onRefreshConnection
                )
            }
        }
    }

    if (!staticVlc.vlcInstanceWarning.isNullOrBlank() || staticVlc.vlcInstanceCount > 1) {
        item(key = "vlc_instance_warning") {
            val fallbackMsg = if (staticVlc.isConnected) {
                stringResource(
                    R.string.vlc_fallback_multi_online,
                    staticVlc.vlcInstanceCount,
                    staticVlc.vlcPort ?: state.effectiveProfile?.vlcPort ?: 8080
                )
            } else {
                stringResource(R.string.vlc_fallback_multi_offline, staticVlc.vlcInstanceCount)
            }
            Box(modifier = Modifier.animateItem()) {
                VlcInstanceWarningBanner(
                    instanceCount = staticVlc.vlcInstanceCount,
                    isVlcHttpConnected = staticVlc.isConnected,
                    message = staticVlc.vlcInstanceWarning ?: fallbackMsg,
                    onRefresh = actions.onRefreshConnection
                )
            }
        }
    }

    if (staticVlc.endAction.armed) {
        item(key = "vlc_end_action_banner") {
            Box(modifier = Modifier.animateItem()) {
                VlcEndActionBanner(
                    endAction = staticVlc.endAction,
                    onOpenSheet = onOpenEndActionSheet,
                    onCancel = actions.onCancelEndAction,
                    canCancel = isAdmin
                )
            }
        }
    }

    if (!staticVlc.isConnected) {
        item(key = "vlc_offline_launch") {
            Box(modifier = Modifier.animateItem()) {
                VlcOfflineLaunchCard(
                    vlcInstalled = staticVlc.vlcInstalled,
                    isLaunching = state.isLaunchingVlc,
                    hasSelectedProfile = state.effectiveProfile != null,
                    onLaunchVlc = actions.onLaunchVlc,
                    onOpenMediaBrowser = onOpenMediaBrowserSheet,
                    isCompanionOnline = state.isCompanionOnline || state.isSimulatedMode,
                    isSearchingMovedPc = state.isSearchingMovedPc,
                    onFindMovedPc = actions.onFindMovedPc
                )
            }
        }
    }
}
