package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun StreamTabContent(
    streamUrlInput: String,
    onUrlChange: (String) -> Unit,
    onPlayNow: () -> Unit,
    onEnqueue: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.vlc_media_stream_header),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                color = PulseCyan,
                letterSpacing = 1.sp
            )
        )
        Text(
            text = stringResource(R.string.vlc_media_stream_desc),
            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
        )

        OutlinedTextField(
            value = streamUrlInput,
            onValueChange = onUrlChange,
            singleLine = true,
            label = { Text(stringResource(R.string.vlc_media_stream_label)) },
            placeholder = { Text(stringResource(R.string.vlc_media_stream_placeholder)) },
            trailingIcon = {
                if (streamUrlInput.isNotEmpty()) {
                    IconButton(
                        onClick = { onUrlChange("") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = stringResource(R.string.vlc_media_clear_url_cd)
                        )
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = PulseCyan,
                unfocusedBorderColor = PulseBorder,
                focusedTextColor = TextPrimaryDark,
                unfocusedTextColor = TextPrimaryDark,
                focusedLabelColor = PulseCyan,
                unfocusedLabelColor = TextMutedDark
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vlc_stream_url_input")
        )

        val isValidInput = streamUrlInput.trim().isNotEmpty()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onPlayNow,
                enabled = isValidInput,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = Color(0xFF04101D)
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("vlc_stream_play_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(R.string.vlc_media_play_now),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }

            OutlinedButton(
                onClick = onEnqueue,
                enabled = isValidInput,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseAmber),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("vlc_stream_queue_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(R.string.vlc_media_queue),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}
