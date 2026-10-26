package satti.ibraheem.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Renders a circular rewind or fast-forward icon with dynamic seek seconds
 * displayed directly inside the arrow loop, matching the configured seek interval from settings.
 */
@Composable
fun SeekJumpIcon(
    seconds: Int,
    isForward: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Replay,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isForward) Modifier.graphicsLayer { scaleX = -1f } else Modifier
                )
        )
        Text(
            text = "$seconds",
            style = TextStyle(
                color = tint,
                fontSize = when {
                    seconds >= 100 -> 7.sp
                    seconds >= 10 -> 8.5.sp
                    else -> 10.sp
                },
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                lineHeight = 10.sp,
                letterSpacing = if (seconds >= 10) (-0.5).sp else 0.sp
            ),
            modifier = Modifier.offset(y = size * (1f / 24f))
        )
    }
}
