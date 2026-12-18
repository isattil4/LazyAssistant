package satti.ibraheem.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveWeightedRow
import satti.ibraheem.ui.components.FindMovedPcButton
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun VlcOfflineLaunchCard(
    vlcInstalled: Boolean,
    isLaunching: Boolean,
    hasSelectedProfile: Boolean,
    onLaunchVlc: () -> Unit,
    onOpenMediaBrowser: () -> Unit,
    isCompanionOnline: Boolean = true,
    isSearchingMovedPc: Boolean = false,
    onFindMovedPc: () -> Unit = {}
) {
    val cyanColor = PulseCyan
    val borderColor = PulseBorder
    val borderBrush = remember(cyanColor, borderColor) {
        Brush.verticalGradient(listOf(cyanColor.copy(alpha = 0.55f), borderColor))
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vlc_offline_launch_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder().copy(brush = borderBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(
                    if (vlcInstalled) R.string.vlc_offline_title_installed else R.string.vlc_offline_title_missing
                ),
                style = MaterialTheme.typography.titleSmall.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = when {
                    !hasSelectedProfile -> stringResource(R.string.vlc_offline_desc_no_pc)
                    vlcInstalled -> stringResource(R.string.vlc_offline_desc_installed)
                    else -> stringResource(R.string.vlc_offline_desc_missing)
                },
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
            )
            AdaptiveWeightedRow(
                weights = listOf(1f, 1f),
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 10.dp,
                verticalSpacing = 10.dp
            ) {
                Button(
                    onClick = onLaunchVlc,
                    enabled = hasSelectedProfile && vlcInstalled && !isLaunching,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = PulseOnCyan
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("vlc_launch_button")
                ) {
                    if (isLaunching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = PulseOnCyan,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = stringResource(R.string.vlc_launching),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = stringResource(
                                if (vlcInstalled) R.string.vlc_launch_button else R.string.vlc_not_detected_button
                            ),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedButton(
                    onClick = onOpenMediaBrowser,
                    enabled = hasSelectedProfile && vlcInstalled,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseAmber),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("vlc_offline_browse_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.vlc_open_media_button),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (hasSelectedProfile && !isCompanionOnline) {
                FindMovedPcButton(
                    isSearching = isSearchingMovedPc,
                    onClick = onFindMovedPc,
                    testTag = "vlc_find_moved_pc_button",
                    cornerRadius = 12.dp,
                    fontSize = 13.sp
                )
            }
        }
    }
}
