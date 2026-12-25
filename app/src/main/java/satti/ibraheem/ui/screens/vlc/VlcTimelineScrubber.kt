package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong
import satti.ibraheem.R
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.withMonoNumerals

private const val SCRUB_HAPTIC_BUCKETS = 20 // 5% intervals
private const val SCRUB_ENDPOINT_EPSILON = 0.005f

@Composable
fun VlcTimelineScrubber(
    vlc: VlcStatus,
    onSeekPosition: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onScrubHaptic: (isEndpoint: Boolean) -> Unit = {}
) {
    var isUserScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }
    var lastHapticBucket by remember { mutableIntStateOf(-1) }
    var lastHitEndpoint by remember { mutableStateOf<Boolean?>(null) }
    var showRemainingTime by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        val currentFraction =
            if (isUserScrubbing) scrubPosition else vlc.positionPercent.coerceIn(0f, 1f)
        val displayedSeconds = if (isUserScrubbing && vlc.lengthSeconds > 0L) {
            (currentFraction * vlc.lengthSeconds).roundToLong().coerceIn(0L, vlc.lengthSeconds)
        } else {
            vlc.timeSeconds
        }
        val formattedCurrentTime = if (isUserScrubbing && vlc.lengthSeconds > 0L) {
            VlcStatus.formatDuration(displayedSeconds)
        } else {
            vlc.formattedTime
        }
        val remainingText = if (showRemainingTime && vlc.lengthSeconds > 0L) {
            val remainingSeconds = (vlc.lengthSeconds - displayedSeconds).coerceAtLeast(0L)
            stringResource(R.string.vlc_timeline_remaining, VlcStatus.formatDuration(remainingSeconds))
        } else {
            vlc.formattedLength
        }

        AnimatedVisibility(
            visible = isUserScrubbing && vlc.lengthSeconds > 0L,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Box(
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PulseAmber.copy(alpha = 0.16f))
                    .border(1.dp, PulseAmber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("vlc_timeline_seek_preview")
            ) {
                Text(
                    text = stringResource(R.string.vlc_timeline_seeking_to, formattedCurrentTime),
                    style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(
                        color = PulseAmber,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }

        val scrubberCd = stringResource(
            R.string.vlc_timeline_slider_cd,
            formattedCurrentTime,
            vlc.formattedLength
        )

        Slider(
            value = currentFraction,
            onValueChange = { rawValue ->
                val clamped = rawValue.coerceIn(0f, 1f)
                val wasScrubbing = isUserScrubbing
                isUserScrubbing = true
                scrubPosition = clamped

                val atStart = clamped <= SCRUB_ENDPOINT_EPSILON
                val atEnd = clamped >= 1f - SCRUB_ENDPOINT_EPSILON
                val bucket = (clamped * SCRUB_HAPTIC_BUCKETS).toInt()
                    .coerceIn(0, SCRUB_HAPTIC_BUCKETS)

                when {
                    atStart && lastHitEndpoint != false -> {
                        lastHitEndpoint = false
                        lastHapticBucket = 0
                        onScrubHaptic(true)
                    }
                    atEnd && lastHitEndpoint != true -> {
                        lastHitEndpoint = true
                        lastHapticBucket = SCRUB_HAPTIC_BUCKETS
                        onScrubHaptic(true)
                    }
                    !atStart && !atEnd -> {
                        lastHitEndpoint = null
                        if (wasScrubbing && bucket != lastHapticBucket) {
                            onScrubHaptic(false)
                        }
                        lastHapticBucket = bucket
                    }
                }
            },
            onValueChangeFinished = {
                isUserScrubbing = false
                lastHapticBucket = -1
                lastHitEndpoint = null
                onScrubHaptic(true)
                onSeekPosition(scrubPosition)
            },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = scrubberCd }
                .testTag("vlc_timeline_scrubber"),
            colors = SliderDefaults.colors(
                thumbColor = PulseAmber,
                activeTrackColor = PulseAmber,
                inactiveTrackColor = PulseCardBgElevated
            )
        )

        val currentTimeColor by animateColorAsState(
            targetValue = if (isUserScrubbing) PulseAmber else TextMutedDark,
            animationSpec = tween(160),
            label = "vlc_scrub_time_color"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formattedCurrentTime,
                style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(
                    color = currentTimeColor,
                    fontWeight = if (isUserScrubbing) FontWeight.Bold else FontWeight.Medium
                )
            )
            val toggleRemainingCd = stringResource(R.string.vlc_timeline_toggle_remaining_cd)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        enabled = vlc.lengthSeconds > 0L,
                        role = Role.Button,
                        onClickLabel = toggleRemainingCd,
                        onClick = { showRemainingTime = !showRemainingTime }
                    )
                    .heightIn(min = 28.dp)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("vlc_timeline_duration_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = remainingText,
                    style = MaterialTheme.typography.labelSmall.withMonoNumerals().copy(color = TextMutedDark)
                )
            }
        }
    }
}
