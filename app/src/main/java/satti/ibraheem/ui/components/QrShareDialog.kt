package satti.ibraheem.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.TofuCertStore
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppToast
import satti.ibraheem.util.ClipboardUtil
import satti.ibraheem.util.QrCodeUtil
import satti.ibraheem.util.QrConnectionPayload

@Composable
fun QrShareDialog(
    profile: PcProfile,
    onDismiss: () -> Unit,
    cardModifier: Modifier = Modifier,
    drawScrim: Boolean = true
) {
    if (profile.isGuest) {
        LaunchedEffect(Unit) {
            onDismiss()
        }
        return
    }

    val context = LocalContext.current

    // User specifies role before QR generation
    var selectedRole by remember { mutableStateOf("guest") }
    var adminPin by remember { mutableStateOf("") }

    val isAdmin = selectedRole.equals("admin", ignoreCase = true)

    val certFingerprint = remember(profile.serverId, profile.host) {
        TofuCertStore.getServerFingerprint(profile.serverId)
            ?: TofuCertStore.getPinnedFingerprint(profile.host)
            ?: ""
    }

    val payload = remember(profile, selectedRole, adminPin, certFingerprint) {
        QrConnectionPayload.fromProfile(
            profile = profile,
            role = selectedRole,
            pin = if (isAdmin) adminPin else "",
            certFingerprint = certFingerprint
        ).toJson()
    }

    // Keep the previous QR bitmap visible while regenerating to avoid flickering.
    val qrBitmap by produceState<Bitmap?>(initialValue = null, key1 = payload) {
        if (payload.isBlank()) {
            value = null
            return@produceState
        }
        val generated = withContext(Dispatchers.Default) {
            try {
                QrCodeUtil.generateQrCodeBitmap(
                    content = payload,
                    sizePx = 512,
                    foregroundColor = android.graphics.Color.BLACK,
                    backgroundColor = android.graphics.Color.WHITE
                )
            } catch (_: Exception) {
                null
            }
        }
        if (generated != null) {
            value = generated
        }
    }

    LazyAssInWindowOverlayShell(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("qr_share_dialog"),
        cardModifier = cardModifier,
        drawScrim = drawScrim,
        title = {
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
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column {
                    Text(
                        text = stringResource(R.string.qr_share_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = stringResource(R.string.qr_share_target, profile.name, profile.host),
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("qr_share_done_button")
            ) {
                Text(stringResource(R.string.common_done), fontWeight = FontWeight.Bold)
            }
        }
    ) { _, _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
                Text(
                    text = stringResource(R.string.qr_share_access_header),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                )

                // Role Selection Cards (Guest vs Admin)
                AdaptiveWeightedRow(
                    weights = listOf(1f, 1f),
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 8.dp,
                    verticalSpacing = 8.dp,
                    useMinIntrinsic = true
                ) {
                    QrRoleOptionCard(
                        title = stringResource(R.string.qr_share_guest_title),
                        description = stringResource(R.string.qr_share_guest_desc),
                        icon = Icons.Default.Lock,
                        accentColor = PulseCyan,
                        isSelected = !isAdmin,
                        onSelect = { selectedRole = "guest" },
                        modifier = Modifier.testTag("role_select_guest_card")
                    )

                    QrRoleOptionCard(
                        title = stringResource(R.string.qr_share_admin_title),
                        description = stringResource(R.string.qr_share_admin_desc),
                        icon = Icons.Default.Security,
                        accentColor = PulseEmerald,
                        isSelected = isAdmin,
                        onSelect = { selectedRole = "admin" },
                        modifier = Modifier.testTag("role_select_admin_card")
                    )
                }

                // Show optional Admin code fallback only if the current profile lacks an authToken to sign the Admin QR
                if (isAdmin && profile.authToken.isBlank()) {
                    OutlinedTextField(
                        value = adminPin,
                        onValueChange = { raw ->
                            adminPin = raw.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6)
                        },
                        label = { Text(stringResource(R.string.qr_share_pin_label), fontSize = 11.sp) },
                        placeholder = { Text(stringResource(R.string.qr_share_pin_placeholder)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            keyboardType = KeyboardType.Ascii
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_qr_pin_input"),
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PulseEmerald,
                            unfocusedBorderColor = PulseBorder,
                            focusedTextColor = TextPrimaryDark,
                            unfocusedTextColor = TextPrimaryDark
                        )
                    )
                }

                HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                // Role Badge Pill
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isAdmin) PulseEmerald.copy(alpha = 0.18f) else PulseCyan.copy(alpha = 0.18f))
                        .border(
                            1.dp,
                            if (isAdmin) PulseEmerald.copy(alpha = 0.5f) else PulseCyan.copy(alpha = 0.5f),
                            RoundedCornerShape(20.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isAdmin) Icons.Default.Security else Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (isAdmin) PulseEmerald else PulseCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(
                                if (isAdmin) R.string.qr_share_badge_admin else R.string.qr_share_badge_guest
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isAdmin) PulseEmerald else PulseCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        )
                    }
                }

                // QR Code Container Frame
                Box(
                    modifier = Modifier
                        .widthIn(max = 240.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(2.dp, if (isAdmin) PulseEmerald else PulseCyan, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val currentQrBitmap = qrBitmap
                    if (currentQrBitmap != null) {
                        Image(
                            bitmap = currentQrBitmap.asImageBitmap(),
                            contentDescription = stringResource(
                                R.string.qr_share_image_cd,
                                profile.name,
                                selectedRole
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("generated_qr_code_image")
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.qr_share_generating),
                            color = Color.Black,
                            fontSize = 12.sp
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.qr_share_instructions),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = TextSecondaryDark,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    ),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                // Copy Payload Button
                val clipboardLabel = stringResource(R.string.qr_share_title)
                val copiedToast = stringResource(R.string.qr_share_copied_toast)
                OutlinedButton(
                    onClick = {
                        ClipboardUtil.copyText(context, clipboardLabel, payload, isSensitive = true)
                        AppToast.show(context, copiedToast)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("copy_qr_payload_button"),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.qr_share_copy_code),
                        color = PulseCyan,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
        }
    }
}

@Composable
private fun QrRoleOptionCard(
    title: String,
    description: String,
    icon: ImageVector,
    accentColor: Color,
    isSelected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onSelect
            ),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) accentColor.copy(alpha = 0.15f) else PulseCardBgElevated
        ),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(if (isSelected) accentColor else PulseBorder)
        )
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) accentColor else TextSecondaryDark,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) accentColor else TextPrimaryDark
                    )
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 10.sp,
                    color = TextMutedDark,
                    lineHeight = 13.sp
                )
            )
        }
    }
}

