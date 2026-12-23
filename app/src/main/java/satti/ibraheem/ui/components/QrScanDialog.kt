package satti.ibraheem.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.ClipboardUtil
import satti.ibraheem.util.QrCodeUtil
import satti.ibraheem.util.QrConnectionPayload
import java.util.concurrent.Executors

@Composable
fun QrScanDialog(
    onQrScanned: (QrConnectionPayload) -> Unit,
    onDismiss: () -> Unit,
    cardModifier: Modifier = Modifier,
    drawScrim: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var showManualPasteInput by remember { mutableStateOf(false) }
    var manualPayloadText by remember { mutableStateOf("") }
    var scanErrorMessage by remember { mutableStateOf<String?>(null) }

    // Zero-permission Android Photo Picker (Google Play policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }

                val decodedText = QrCodeUtil.decodeQrCode(bitmap)
                if (decodedText != null) {
                    val payload = QrConnectionPayload.fromString(decodedText)
                    if (payload != null) {
                        onQrScanned(payload)
                        onDismiss()
                    } else {
                        scanErrorMessage = context.getString(R.string.qr_scan_not_lazyass_error)
                    }
                } else {
                    scanErrorMessage = context.getString(R.string.qr_scan_not_detected_error)
                }
            } catch (e: Exception) {
                scanErrorMessage = context.getString(
                    R.string.qr_scan_load_image_error,
                    e.message ?: ""
                )
            }
        }
    }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val headerContent: @Composable () -> Unit = {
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

    val errorBanner: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = scanErrorMessage != null,
            enter = fadeIn(tween(180)) + expandVertically(),
            exit = fadeOut(tween(140)) + shrinkVertically()
        ) {
            val errorText = scanErrorMessage
            if (errorText != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(PulseRose.copy(alpha = 0.15f))
                        .border(1.dp, PulseRose.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(8.dp)
                ) {
                    Text(
                        text = errorText,
                        color = PulseRose,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
                    )
                }
            }
        }
    }

    val galleryButton: @Composable (Modifier) -> Unit = { btnModifier ->
        OutlinedButton(
            onClick = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            modifier = btnModifier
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

    val pasteToggleButton: @Composable (Modifier) -> Unit = { btnModifier ->
        OutlinedButton(
            onClick = { showManualPasteInput = !showManualPasteInput },
            modifier = btnModifier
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

    val cancelButton: @Composable () -> Unit = {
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

    val scanModeContent: @Composable (Dp, Boolean) -> Unit = { boxSize, isCompact ->
        AnimatedContent(
            targetState = showManualPasteInput to hasCameraPermission,
            transitionSpec = {
                fadeIn(tween(180)) togetherWith fadeOut(tween(140)) using SizeTransform(clip = true)
            },
            label = "qr_scan_mode_transition"
        ) { (manualMode, camGranted) ->
            if (camGranted && !manualMode) {
                QrCameraScannerBox(
                    lifecycleOwner = lifecycleOwner,
                    cameraExecutor = cameraExecutor,
                    onQrScanned = onQrScanned,
                    onScanError = { scanErrorMessage = it },
                    onDismiss = onDismiss,
                    modifier = Modifier
                        .size(boxSize)
                        .testTag("qr_camera_scanner_box")
                )
            } else if (!camGranted && !manualMode) {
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
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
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
            } else {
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
                        onValueChange = { manualPayloadText = it },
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
                            onClick = {
                                val clip = ClipboardUtil.readText(context)
                                if (!clip.isNullOrBlank()) {
                                    manualPayloadText = clip
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.qr_scan_paste_clip), fontSize = 11.sp)
                        }

                        Button(
                            onClick = {
                                val payload = QrConnectionPayload.fromString(manualPayloadText)
                                if (payload != null) {
                                    onQrScanned(payload)
                                    onDismiss()
                                } else {
                                    scanErrorMessage = context.getString(R.string.qr_scan_invalid_format)
                                }
                            },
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
        }
    }

    LazyAssInWindowOverlayFrame(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("qr_scan_dialog"),
        cardModifier = cardModifier,
        drawScrim = drawScrim,
        expandInCompactHeight = true
    ) { isCompactHeight, safeMaxHeight, contentPadding ->
        if (isCompactHeight) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding)
            ) {
                val cameraSize = minOf(maxHeight, maxWidth * 0.48f, 260.dp).coerceAtLeast(0.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showManualPasteInput) {
                        Box(modifier = Modifier.weight(1.1f)) {
                            scanModeContent(cameraSize, true)
                        }
                    } else {
                        scanModeContent(cameraSize, true)
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        headerContent()
                        errorBanner()
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            galleryButton(Modifier.fillMaxWidth())
                            pasteToggleButton(Modifier.fillMaxWidth())
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            cancelButton()
                        }
                    }
                }
            }
        } else {
            val portraitBoxSize = minOf(260.dp, safeMaxHeight * 0.45f).coerceAtLeast(160.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding)
            ) {
                headerContent()
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    errorBanner()
                    scanModeContent(portraitBoxSize, false)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        galleryButton(Modifier.weight(1f))
                        pasteToggleButton(Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    cancelButton()
                }
            }
        }
    }
}


