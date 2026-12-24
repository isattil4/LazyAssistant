package satti.ibraheem.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun QrScanHeader() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(PulseCyan.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.QrCodeScanner,
                contentDescription = null,
                tint = PulseCyan,
                modifier = Modifier.size(22.dp)
            )
        }

        Column {
            Text(
                text = stringResource(R.string.qr_scan_title),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.qr_scan_subtitle),
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun QrScanErrorBanner(errorMessage: String?) {
    AnimatedVisibility(
        visible = errorMessage != null,
        enter = fadeIn(tween(180)) + expandVertically(),
        exit = fadeOut(tween(140)) + shrinkVertically()
    ) {
        if (errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PulseRose.copy(alpha = 0.15f))
                    .border(1.dp, PulseRose.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                Text(
                    text = errorMessage,
                    color = PulseRose,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
                )
            }
        }
    }
}

@Composable
internal fun QrGalleryButton(
    isDecoding: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        enabled = !isDecoding,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("pick_qr_from_gallery_button"),
        shape = RoundedCornerShape(8.dp)
    ) {
        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.qr_scan_from_gallery),
            color = PulseCyan,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun QrPasteToggleButton(
    showManualPasteInput: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("toggle_manual_paste_button"),
        shape = RoundedCornerShape(8.dp)
    ) {
        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(
                if (showManualPasteInput) R.string.qr_scan_use_camera else R.string.qr_scan_paste_code
            ),
            color = PulseCyan,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun QrCancelButton(onDismiss: () -> Unit) {
    OutlinedButton(
        onClick = onDismiss,
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("qr_scan_cancel_button")
    ) {
        Text(stringResource(R.string.common_cancel))
    }
}

@Composable
internal fun QrPermissionBox(
    boxSize: Dp,
    isCompact: Boolean,
    onRequestPermission: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(RoundedCornerShape(16.dp))
            .background(PulseCardBgElevated)
            .border(1.dp, PulseBorder, RoundedCornerShape(16.dp))
            .padding(if (isCompact) 12.dp else 20.dp)
            .testTag("qr_scan_permission_box"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 10.dp)
        ) {
            Icon(
                Icons.Default.CameraAlt,
                contentDescription = null,
                tint = PulseCyan,
                modifier = Modifier.size(if (isCompact) 28.dp else 36.dp)
            )
            Text(
                text = stringResource(R.string.qr_scan_cam_perm_title),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                ),
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.qr_scan_cam_perm_body),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                ),
                textAlign = TextAlign.Center,
                maxLines = if (isCompact) 3 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis
            )
            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = PulseOnCyan
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.qr_scan_grant_perm),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun QrManualPasteSection(
    manualPayloadText: String,
    isCompact: Boolean,
    onValueChange: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onApply: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.qr_scan_paste_header),
            style = MaterialTheme.typography.bodySmall.copy(
                color = TextSecondaryDark,
                fontWeight = FontWeight.SemiBold
            )
        )
        OutlinedTextField(
            value = manualPayloadText,
            onValueChange = onValueChange,
            placeholder = { Text(stringResource(R.string.qr_scan_paste_placeholder)) },
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isCompact) 96.dp else 120.dp)
                .testTag("manual_qr_payload_input"),
            shape = RoundedCornerShape(8.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = PulseCyan,
                unfocusedBorderColor = PulseBorder,
                focusedTextColor = TextPrimaryDark,
                unfocusedTextColor = TextPrimaryDark
            )
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onPasteFromClipboard,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.qr_scan_paste_clip), fontSize = 11.sp)
            }

            Button(
                onClick = onApply,
                enabled = manualPayloadText.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = PulseOnCyan
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.qr_scan_apply),
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
internal fun QrDecodingOverlay(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = PulseCyan,
            strokeWidth = 2.5.dp,
            modifier = Modifier
                .size(32.dp)
                .testTag("qr_decoding_indicator")
        )
    }
}
