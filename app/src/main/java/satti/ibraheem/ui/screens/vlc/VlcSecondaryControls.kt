package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.VlcRepeatMode
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun VlcSecondaryControlsSection(
    vlc: VlcStatus,
    vlcSeekSeconds: Int,
    onSetVlcVolume: (Int) -> Unit,
    onVlcVolumeSliderTick: () -> Unit = {},
    onSetPlaybackRate: (Float) -> Unit,
    onSetSeekSeconds: ((Int) -> Unit)? = null,
    compactTuningByDefault: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        VlcVolumeControlCard(
            volumePercent = vlc.volumePercent,
            onSetVlcVolume = onSetVlcVolume,
            onVolumeDragTick = onVlcVolumeSliderTick
        )

        VlcPlaybackTuningCard(
            vlcSeekSeconds = vlcSeekSeconds,
            playbackRate = vlc.playbackRate,
            onSetSeekSeconds = onSetSeekSeconds,
            onSetPlaybackRate = onSetPlaybackRate,
            collapsedByDefault = compactTuningByDefault
        )
    }
}

@Composable
internal fun VlcShuffleModeButton(
    isEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentDesc = stringResource(
        if (isEnabled) R.string.vlc_mode_shuffle_on_cd else R.string.vlc_mode_shuffle_off_cd
    )
    VlcControlChip(
        label = stringResource(R.string.vlc_mode_shuffle),
        icon = Icons.Default.Shuffle,
        isSelected = isEnabled,
        selectedContainerColor = PulseCyan.copy(alpha = 0.22f),
        selectedContentColor = PulseCyan,
        unselectedContentColor = TextSecondaryDark,
        shape = RoundedCornerShape(10.dp),
        showSelectedBorder = true,
        horizontalPadding = 12.dp,
        fontSize = 11.sp,
        selectableRole = Role.Checkbox,
        useToggleSemantics = true,
        modifier = modifier
            .semantics { contentDescription = contentDesc }
            .testTag("vlc_shuffle_button"),
        onClick = onClick
    )
}

@Composable
internal fun VlcRepeatModeButton(
    repeatMode: VlcRepeatMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = when (repeatMode) {
        VlcRepeatMode.OFF -> RepeatVisualSpec(
            labelRes = R.string.vlc_mode_repeat_off,
            icon = Icons.Default.Repeat,
            isActive = false,
            activeColor = TextSecondaryDark,
            cdRes = R.string.vlc_mode_repeat_off_cd,
            stateRes = R.string.vlc_mode_state_off
        )
        VlcRepeatMode.LOOP_QUEUE -> RepeatVisualSpec(
            labelRes = R.string.vlc_mode_repeat_queue,
            icon = Icons.Default.Repeat,
            isActive = true,
            activeColor = PulseCyan,
            cdRes = R.string.vlc_mode_repeat_queue_cd,
            stateRes = R.string.vlc_mode_state_loop_queue
        )
        VlcRepeatMode.LOOP_ONE -> RepeatVisualSpec(
            labelRes = R.string.vlc_mode_repeat_one,
            icon = Icons.Default.RepeatOne,
            isActive = true,
            activeColor = PulseAmber,
            cdRes = R.string.vlc_mode_repeat_one_cd,
            stateRes = R.string.vlc_mode_state_loop_one
        )
    }
    val contentDesc = stringResource(spec.cdRes)
    val stateDesc = stringResource(spec.stateRes)

    VlcControlChip(
        label = stringResource(spec.labelRes),
        icon = spec.icon,
        isSelected = spec.isActive,
        selectedContainerColor = spec.activeColor.copy(alpha = 0.22f),
        selectedContentColor = spec.activeColor,
        unselectedContentColor = TextSecondaryDark,
        shape = RoundedCornerShape(10.dp),
        showSelectedBorder = true,
        horizontalPadding = 12.dp,
        fontSize = 11.sp,
        modifier = modifier
            .semantics {
                contentDescription = contentDesc
                stateDescription = stateDesc
            }
            .testTag("vlc_repeat_mode_button"),
        onClick = onClick
    )
}

private data class RepeatVisualSpec(
    val labelRes: Int,
    val icon: ImageVector,
    val isActive: Boolean,
    val activeColor: Color,
    val cdRes: Int,
    val stateRes: Int
)

@Composable
internal fun VlcStopIconButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag("vlc_full_stop_button")
    ) {
        Icon(
            imageVector = Icons.Default.Stop,
            contentDescription = stringResource(R.string.vlc_ctrl_stop_cd),
            tint = TextSecondaryDark,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
internal fun VlcFullscreenIconButton(
    isFullscreen: Boolean,
    onClick: () -> Unit
) {
    val iconTint by animateColorAsState(
        targetValue = if (isFullscreen) PulseAmber else TextSecondaryDark,
        animationSpec = tween(180),
        label = "vlc_fullscreen_tint"
    )
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag("vlc_fullscreen_button")
    ) {
        AnimatedContent(
            targetState = isFullscreen,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(initialScale = 0.85f, animationSpec = tween(160))) togetherWith
                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(120)))
            },
            label = "vlc_fullscreen_morph"
        ) { fullscreen ->
            Icon(
                imageVector = if (fullscreen) {
                    Icons.Default.FullscreenExit
                } else {
                    Icons.Default.Fullscreen
                },
                contentDescription = stringResource(R.string.vlc_ctrl_fullscreen_cd),
                tint = iconTint,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
