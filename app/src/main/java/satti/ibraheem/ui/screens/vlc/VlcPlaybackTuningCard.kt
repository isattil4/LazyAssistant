package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val VLC_PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private val VLC_SEEK_INTERVAL_PRESETS = listOf(5, 10, 15, 30, 60)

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
            val raw = String.format(Locale.US, "%.2f", playbackRate)
                .trimEnd('0')
                .trimEnd('.')
            "${raw}x"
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
