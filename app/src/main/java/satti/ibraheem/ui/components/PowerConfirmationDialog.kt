package satti.ibraheem.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseIndigo
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun PowerConfirmationDialog(
    action: PowerAction,
    pcName: String,
    deviceRole: String = "guest",
    onConfirm: (delayMinutes: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedDelayMinutes by remember(action) { mutableIntStateOf(0) }
    var isCustomSelected by remember(action) { mutableStateOf(false) }
    var customMinutesText by remember(action) { mutableStateOf("10") }
    val parsedCustomMinutes = customMinutesText.toIntOrNull()?.takeIf { it in 1..MAX_CUSTOM_TIMER_MINUTES }
    val effectiveDelayMinutes = if (isCustomSelected) (parsedCustomMinutes ?: 0) else selectedDelayMinutes
    val isRestrictedPowerAction = action in listOf(
        PowerAction.SHUTDOWN,
        PowerAction.HIBERNATE,
        PowerAction.RESTART,
        PowerAction.SLEEP,
        PowerAction.LOCK
    )
    val isRestrictedByRole = isRestrictedPowerAction && !deviceRole.equals("admin", ignoreCase = true)
    val isConfirmEnabled = !isRestrictedByRole && (!isCustomSelected || parsedCustomMinutes != null)

    val (actionColor, actionIcon) = when (action) {
        PowerAction.SHUTDOWN -> Pair(PulseRose, Icons.Default.PowerSettingsNew)
        PowerAction.HIBERNATE -> Pair(
            PulseAmber,
            ImageVector.vectorResource(R.drawable.ic_qs_hibernate)
        )

        PowerAction.SLEEP -> Pair(PulseIndigo, Icons.Default.NightlightRound)
        PowerAction.RESTART -> Pair(PulseCyan, Icons.Default.RestartAlt)
        PowerAction.LOCK -> Pair(TextSecondaryDark, Icons.Default.Lock)
        PowerAction.WAKE_ON_LAN -> Pair(PulseEmerald, Icons.Default.PowerSettingsNew)
    }

    val confirmLabel = when {
        isRestrictedByRole -> stringResource(R.string.power_admin_privileges_required)
        effectiveDelayMinutes > 0 -> stringResource(R.string.power_confirm_schedule)
        action == PowerAction.SHUTDOWN -> stringResource(R.string.power_confirm_shutdown_short)
        action == PowerAction.RESTART -> stringResource(R.string.power_confirm_restart_short)
        else -> action.title
    }
    val cancelLabel = stringResource(R.string.common_cancel)
    val callerDensity = LocalDensity.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogSizing.UnconstrainedWidthProperties
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides callerDensity) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = DialogSizing.HorizontalMargin, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val isCompactHeight = maxHeight < DialogSizing.CompactHeightThreshold
            val dialogMaxWidth = if (isCompactHeight) DialogSizing.WideMaxWidth else DialogSizing.StandardMaxWidth
            val contentPadding = if (isCompactHeight) 16.dp else 24.dp
            val sectionGap = if (isCompactHeight) 10.dp else 16.dp
            val footerGap = if (isCompactHeight) 12.dp else 24.dp

            Surface(
                modifier = Modifier
                    .widthIn(max = dialogMaxWidth)
                    .fillMaxWidth()
                    .testTag("power_confirmation_dialog"),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(contentPadding)
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(actionColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = actionIcon,
                                contentDescription = null,
                                tint = actionColor,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.power_confirm_title, action.title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = stringResource(R.string.power_confirm_target, pcName),
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(sectionGap))

                    if (isRestrictedByRole) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = PulseRose.copy(alpha = 0.12f)
                            ),
                            border = BorderStroke(1.dp, PulseRose.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = PulseRose,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.power_admin_req_title),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = PulseRose
                                        )
                                    )
                                    Text(
                                        text = stringResource(R.string.power_admin_req_body, action.title),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextSecondaryDark,
                                            lineHeight = 16.sp
                                        )
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(
                            when (action) {
                                PowerAction.SHUTDOWN -> R.string.power_confirm_shutdown
                                PowerAction.HIBERNATE -> R.string.power_confirm_hibernate
                                PowerAction.SLEEP -> R.string.power_confirm_sleep
                                PowerAction.RESTART -> R.string.power_confirm_restart
                                PowerAction.LOCK -> R.string.power_confirm_lock
                                PowerAction.WAKE_ON_LAN -> R.string.power_confirm_wol
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = TextSecondaryDark,
                            lineHeight = 20.sp
                        )
                    )

                    if (action.supportsTimer && !isRestrictedByRole) {
                        PowerTimerSelectorSection(
                            selectedDelayMinutes = selectedDelayMinutes,
                            isCustomSelected = isCustomSelected,
                            customMinutesText = customMinutesText,
                            parsedCustomMinutes = parsedCustomMinutes,
                            isCompactHeight = isCompactHeight,
                            onSelectPreset = { mins ->
                                isCustomSelected = false
                                selectedDelayMinutes = mins
                            },
                            onSelectCustom = {
                                isCustomSelected = true
                                if (parsedCustomMinutes == null) {
                                    customMinutesText = "10"
                                }
                            },
                            onCustomMinutesChange = { customMinutesText = it }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(footerGap))

                PowerDialogActionFooter(
                    cancelLabel = cancelLabel,
                    confirmLabel = confirmLabel,
                    actionColor = actionColor,
                    isConfirmEnabled = isConfirmEnabled,
                    isRestrictedByRole = isRestrictedByRole,
                    onConfirmClick = {
                        if (isConfirmEnabled) {
                            onConfirm(effectiveDelayMinutes)
                            onDismiss()
                        }
                    },
                    onDismiss = onDismiss
                )
            }
        }
        }
        }
    }
}

@Composable
private fun PowerDialogActionFooter(
    cancelLabel: String,
    confirmLabel: String,
    actionColor: Color,
    isConfirmEnabled: Boolean,
    isRestrictedByRole: Boolean,
    onConfirmClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val requiredPerButton = remember(cancelLabel, confirmLabel, labelStyle, density) {
        with(density) {
            val cancelW = textMeasurer.measure(cancelLabel, style = labelStyle).size.width.toDp()
            val confirmW = textMeasurer.measure(confirmLabel, style = labelStyle).size.width.toDp()
            maxOf(cancelW, confirmW) + 28.dp
        }
    }

    val buttonSpacing = 12.dp
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val useSideBySide = !isRestrictedByRole &&
            density.fontScale < 1.35f &&
            (maxWidth - buttonSpacing) / 2 >= requiredPerButton

        val confirmButton: @Composable (Modifier, Boolean) -> Unit = { mod, allowWrap ->
            Button(
                onClick = onConfirmClick,
                enabled = isConfirmEnabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = actionColor,
                    contentColor = MaterialTheme.colorScheme.onError,
                    disabledContainerColor = PulseCardBgElevated,
                    disabledContentColor = TextMutedDark
                ),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = mod
                    .heightIn(min = 48.dp)
                    .testTag("confirm_power_action_button")
            ) {
                Text(
                    text = confirmLabel,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = if (allowWrap) 2 else 1,
                    softWrap = allowWrap,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val cancelButton: @Composable (Modifier, Boolean) -> Unit = { mod, allowWrap ->
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark),
                modifier = mod
                    .heightIn(min = 48.dp)
                    .testTag("cancel_power_action_button")
            ) {
                Text(
                    text = cancelLabel,
                    textAlign = TextAlign.Center,
                    maxLines = if (allowWrap) 2 else 1,
                    softWrap = allowWrap,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (useSideBySide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(buttonSpacing)
            ) {
                cancelButton(Modifier.weight(1f), false)
                confirmButton(Modifier.weight(1f), false)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                confirmButton(Modifier.fillMaxWidth(), true)
                cancelButton(Modifier.fillMaxWidth(), true)
            }
        }
    }
}
