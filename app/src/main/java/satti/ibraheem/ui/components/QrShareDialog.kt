package satti.ibraheem.ui.components

import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.QrCodeUtil
import satti.ibraheem.util.QrConnectionPayload

@Composable
fun QrShareDialog(
    profile: PcProfile,
    onDismiss: () -> Unit
) {
    if (profile.isGuest) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            onDismiss()
        }
        return
    }

    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    // User specifies role before QR generation
    var selectedRole by remember { mutableStateOf("guest") }
    var adminPin by remember { mutableStateOf("") }

    val isAdmin = selectedRole.equals("admin", ignoreCase = true)

    val payload = remember(profile, selectedRole, adminPin) {
        QrConnectionPayload.fromProfile(
            profile = profile,
            role = selectedRole,
            pin = if (isAdmin) adminPin else ""
        ).toJson()
    }

    val qrBitmap = remember(payload) {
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

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("qr_share_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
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
                        text = "Share Connection QR",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = "Target: ${profile.name} (${profile.host})",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "SPECIFY ACCESS TIER",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                )

                // Role Selection Cards (Guest vs Admin)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Guest Option Card
                    val isGuestSelected = !isAdmin
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedRole = "guest" }
                            .testTag("role_select_guest_card"),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isGuestSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated
                        ),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = androidx.compose.ui.graphics.SolidColor(
                                if (isGuestSelected) PulseCyan else PulseBorder
                            )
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
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = if (isGuestSelected) PulseCyan else TextSecondaryDark,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Guest",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = if (isGuestSelected) PulseCyan else TextPrimaryDark
                                    )
                                )
                            }
                            Text(
                                text = "Volume, displays & VLC playback only",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 10.sp,
                                    color = TextMutedDark,
                                    lineHeight = 13.sp
                                )
                            )
                        }
                    }

                    // Admin Option Card
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedRole = "admin" }
                            .testTag("role_select_admin_card"),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isAdmin) PulseEmerald.copy(alpha = 0.15f) else PulseCardBgElevated
                        ),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = androidx.compose.ui.graphics.SolidColor(
                                if (isAdmin) PulseEmerald else PulseBorder
                            )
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
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = if (isAdmin) PulseEmerald else TextSecondaryDark,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Admin",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = if (isAdmin) PulseEmerald else TextPrimaryDark
                                    )
                                )
                            }
                            Text(
                                text = "Full power & management controls",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 10.sp,
                                    color = TextMutedDark,
                                    lineHeight = 13.sp
                                )
                            )
                        }
                    }
                }

                // If Admin is selected, show optional PIN field
                if (isAdmin) {
                    OutlinedTextField(
                        value = adminPin,
                        onValueChange = { if (it.length <= 6) adminPin = it.filter { ch -> ch.isDigit() } },
                        label = { Text("PC 4-digit PIN (Optional)", fontSize = 11.sp) },
                        placeholder = { Text("Leaves blank to use auth token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_qr_pin_input"),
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
                            text = if (isAdmin) "ADMIN ACCESS QR CODE" else "GUEST ACCESS QR CODE",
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
                        .size(240.dp)
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(2.dp, if (isAdmin) PulseEmerald else PulseCyan, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR Code for ${profile.name} ($selectedRole)",
                            modifier = Modifier.size(216.dp).testTag("generated_qr_code_image")
                        )
                    } else {
                        Text("Generating QR Code...", color = Color.Black, fontSize = 12.sp)
                    }
                }

                Text(
                    text = "Scan this QR code from the Lazy Assistant app on another device to configure and connect immediately.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = TextSecondaryDark,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    ),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                // Copy Payload Button
                OutlinedButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(payload))
                        Toast.makeText(context, "Connection payload copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("copy_qr_payload_button"),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy Connection Code", color = PulseCyan, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("qr_share_done_button")
            ) {
                Text("Done", fontWeight = FontWeight.Bold)
            }
        }
    )
}
