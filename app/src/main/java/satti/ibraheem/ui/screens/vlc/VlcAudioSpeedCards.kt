package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val VLC_VOLUME_STEP_DELTAS = listOf(
    -10 to "-10%",
    -5 to "-5%",
    5 to "+5%",
    10 to "+10%"
)
private val VLC_VOLUME_PRESETS = listOf(0, 50, 100, 150, 200)
private val VLC_PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private val VLC_SEEK_INTERVAL_PRESETS = listOf(5, 10, 15, 30, 60)

@Composable
internal fun VlcVolumeControlCard(
    volumePercent: Int,
    onSetVlcVolume: (Int) -> Unit,
    onVolumeDragTick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var localVolume by remember { mutableFloatStateOf(volumePercent.toFloat()) }
    var isUserDraggingVolume by remember { mutableStateOf(false) }
    var pendingCommittedVolume by remember { mutableStateOf<Int?>(null) }
    var pendingCommitSeq by remember { mutableIntStateOf(0) }
    val latestVolumePercent by rememberUpdatedState(volumePercent)

    fun commitVolume(target: Int) {
        val clamped = target.coerceIn(0, 200)
        localVolume = clamped.toFloat()
        pendingCommittedVolume = clamped
        pendingCommitSeq += 1
        isUserDraggingVolume = false
        onSetVlcVolume(clamped)
    }

    LaunchedEffect(volumePercent, isUserDraggingVolume) {
        if (!isUserDraggingVolume) {
            val pending = pendingCommittedVolume
            if (pending == null || volumePercent == pending) {
                pendingCommittedVolume = null
                localVolume = volumePercent.toFloat()
            }
        }
    }

    LaunchedEffect(pendingCommitSeq) {
        if (pendingCommittedVolume != null) {
            delay(450L)
            pendingCommittedVolume = null
            if (!isUserDraggingVolume) {
                localVolume = latestVolumePercent.toFloat()
            }
        }
    }

    val displayVolume = when {
        isUserDraggingVolume -> localVolume.roundToInt()
        pendingCommittedVolume != null -> pendingCommittedVolume!!
        else -> volumePercent
    }
    val isBoosted = displayVolume > 100
    val accentColor = if (isBoosted) PulseRose else PulseAmber

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("vlc_volume_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (displayVolume == 0) {
                            Icons.AutoMirrored.Filled.VolumeMute
                        } else {
                            Icons.AutoMirrored.Filled.VolumeUp
                        },
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.vlc_ctrl_volume_title),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = stringResource(
                                if (isBoosted) {
                                    R.string.vlc_ctrl_volume_boost_sub
                                } else {
                                    R.string.vlc_ctrl_volume_std_sub
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isBoosted) PulseRose else TextMutedDark,
                                fontSize = 10.sp
                            )
                        )
                    }
                }

                Text(
                    text = if (isBoosted) {
                        stringResource(R.string.vlc_ctrl_volume_boost_val, displayVolume)
                    } else {
                        stringResource(R.string.common_percent, displayVolume)
                    },
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("vlc_volume_value_text")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            val volumeSliderCd = stringResource(R.string.vlc_volume_slider_cd, displayVolume)
            Slider(
                value = localVolume,
                onValueChange = {
                    val prevStep = localVolume.roundToInt()
                    val nextStep = it.roundToInt()
                    val shouldTick = !isUserDraggingVolume || nextStep != prevStep
                    isUserDraggingVolume = true
                    localVolume = it
                    if (shouldTick) {
                        onVolumeDragTick()
                    }
                },
                onValueChangeFinished = {
                    commitVolume(localVolume.roundToInt())
                },
                valueRange = 0f..200f,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = volumeSliderCd }
                    .testTag("vlc_volume_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = accentColor,
                    activeTrackColor = accentColor,
                    inactiveTrackColor = PulseCardBgElevated
                )
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VLC_VOLUME_STEP_DELTAS.forEach { (delta, label) ->
                    VlcControlChip(
                        label = label,
                        isSelected = false,
                        selectedContainerColor = PulseAmber.copy(alpha = 0.25f),
                        selectedContentColor = PulseAmber,
                        unselectedContentColor = TextSecondaryDark,
                        unselectedFontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            commitVolume(displayVolume + delta)
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VLC_VOLUME_PRESETS.forEach { vol ->
                    val isSelected = displayVolume == vol
                    val label = when (vol) {
                        0 -> stringResource(R.string.volume_mute)
                        200 -> stringResource(R.string.vlc_ctrl_volume_max)
                        else -> stringResource(R.string.common_percent, vol)
                    }
                    val accent = if (vol > 100) PulseRose else PulseAmber
                    VlcControlChip(
                        label = label,
                        isSelected = isSelected,
                        selectedContainerColor = accent.copy(alpha = 0.25f),
                        selectedContentColor = accent,
                        unselectedContentColor = TextMutedDark,
                        fontSize = 10.sp,
                        selectableRole = Role.Tab,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            commitVolume(vol)
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun VlcPlaybackTuningCard(
    vlcSeekSeconds: Int,
    playbackRate: Float,
    onSetSeekSeconds: ((Int) -> Unit)?,
    onSetPlaybackRate: (Float) -> Unit,
    collapsedByDefault: Boolean = false,
    modifier: Modifier = Modifier
) {
    val hasNonDefaultRate = abs(playbackRate - 1.0f) >= 0.05f
    var expanded by rememberSaveable { mutableStateOf(!collapsedByDefault || hasNonDefaultRate) }
    val formattedRate = remember(playbackRate) {
        if (abs(playbackRate - playbackRate.roundToInt()) < 0.05f) {
            "${playbackRate.roundToInt()}.0x"
        } else {
            String.format(Locale.US, "%.2fx", playbackRate).trimEnd('0').trimEnd('.') +
                if (String.format(Locale.US, "%.2f", playbackRate).endsWith("0")) "x" else ""
        }
    }
    val expandCd = stringResource(R.string.vlc_tuning_expand_cd)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("vlc_tuning_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = expandCd,
                        onClick = { expanded = !expanded }
                    )
                    .padding(vertical = 4.dp)
                    .testTag("vlc_tuning_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = if (hasNonDefaultRate) PulseAmber else PulseCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.vlc_tuning_title),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = stringResource(
                                R.string.vlc_tuning_summary,
                                vlcSeekSeconds,
                                if (hasNonDefaultRate) formattedRate else "1.0x"
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (hasNonDefaultRate) PulseAmber else TextSecondaryDark
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) {
                        Icons.Default.KeyboardArrowUp
                    } else {
                        Icons.Default.KeyboardArrowDown
                    },
                    contentDescription = expandCd,
                    tint = TextSecondaryDark,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.vlc_ctrl_seek_interval),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = TextMutedDark,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VLC_SEEK_INTERVAL_PRESETS.forEach { sec ->
                                VlcControlChip(
                                    label = stringResource(R.string.common_seconds_short, sec),
                                    isSelected = vlcSeekSeconds == sec,
                                    selectedContainerColor = PulseAmber.copy(alpha = 0.25f),
                                    selectedContentColor = PulseAmber,
                                    unselectedContentColor = TextSecondaryDark,
                                    shape = RoundedCornerShape(8.dp),
                                    showSelectedBorder = true,
                                    horizontalPadding = 6.dp,
                                    fontSize = 11.sp,
                                    selectableRole = Role.Tab,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSetSeekSeconds?.invoke(sec) }
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.vlc_ctrl_speed_title),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = TextMutedDark,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VLC_PLAYBACK_SPEEDS.forEach { rate ->
                                val isSelected = abs(playbackRate - rate) < 0.05f
                                VlcControlChip(
                                    label = "${rate}x",
                                    isSelected = isSelected,
                                    selectedContainerColor = PulseCyan.copy(alpha = 0.25f),
                                    selectedContentColor = PulseCyan,
                                    unselectedContentColor = TextMutedDark,
                                    selectableRole = Role.Tab,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSetPlaybackRate(rate) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VlcControlChip(
    label: String,
    isSelected: Boolean,
    selectedContainerColor: Color,
    selectedContentColor: Color,
    unselectedContentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    shape: Shape = RoundedCornerShape(8.dp),
    showSelectedBorder: Boolean = false,
    horizontalPadding: Dp = 6.dp,
    fontSize: TextUnit = TextUnit.Unspecified,
    unselectedFontWeight: FontWeight = FontWeight.Medium,
    selectableRole: Role? = null,
    useToggleSemantics: Boolean = false
) {
    val clickModifier = when {
        useToggleSemantics -> Modifier.toggleable(
            value = isSelected,
            role = selectableRole ?: Role.Checkbox,
            onValueChange = { onClick() }
        )
        selectableRole != null -> Modifier.selectable(
            selected = isSelected,
            role = selectableRole,
            onClick = onClick
        )
        else -> Modifier.clickable(onClick = onClick)
    }
    val fgColor = if (isSelected) selectedContentColor else unselectedContentColor
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (isSelected) selectedContainerColor else PulseCardBgElevated)
            .then(
                if (showSelectedBorder) {
                    Modifier.border(
                        1.dp,
                        if (isSelected) selectedContentColor else Color.Transparent,
                        shape
                    )
                } else {
                    Modifier
                }
            )
            .then(clickModifier)
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = fgColor,
                    fontWeight = if (isSelected) FontWeight.Bold else unselectedFontWeight,
                    fontSize = fontSize
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false
            )
        }
    }
}
