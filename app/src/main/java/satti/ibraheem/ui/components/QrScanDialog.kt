package satti.ibraheem.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import satti.ibraheem.R
import satti.ibraheem.util.ClipboardUtil
import satti.ibraheem.util.QrConnectionPayload
import java.util.concurrent.Executor
import java.util.concurrent.Executors

private val sharedQrCameraExecutor: Executor by lazy {
    Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "qr-camera-analyzer").apply { isDaemon = true }
    }
}

@Composable
fun QrScanDialog(
    onQrScanned: (QrConnectionPayload) -> Unit,
    onDismiss: () -> Unit,
    cardModifier: Modifier = Modifier,
    drawScrim: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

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
    var isDecodingGalleryImage by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker (Google Play policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null || isDecodingGalleryImage) return@rememberLauncherForActivityResult
        scanErrorMessage = null
        isDecodingGalleryImage = true
        coroutineScope.launch {
            val result = try {
                decodeQrPayloadFromUri(context, uri)
            } finally {
                isDecodingGalleryImage = false
            }
            when (result) {
                is QrGalleryDecodeResult.Success -> {
                    onQrScanned(result.payload)
                    onDismiss()
                }
                QrGalleryDecodeResult.NotLazyAssQr -> {
                    scanErrorMessage = context.getString(R.string.qr_scan_not_lazyass_error)
                }
                QrGalleryDecodeResult.NotDetected -> {
                    scanErrorMessage = context.getString(R.string.qr_scan_not_detected_error)
                }
                is QrGalleryDecodeResult.Error -> {
                    scanErrorMessage = context.getString(
                        R.string.qr_scan_load_image_error,
                        result.detail
                    )
                }
            }
        }
    }

    val cameraExecutor = sharedQrCameraExecutor

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val launchGalleryPicker = {
        if (!isDecodingGalleryImage) {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    val scanModeContent: @Composable (Dp, Boolean) -> Unit = { boxSize, isCompact ->
        Box(contentAlignment = Alignment.Center) {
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
                    QrPermissionBox(
                        boxSize = boxSize,
                        isCompact = isCompact,
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) }
                    )
                } else {
                    QrManualPasteSection(
                        manualPayloadText = manualPayloadText,
                        isCompact = isCompact,
                        onValueChange = { manualPayloadText = it },
                        onPasteFromClipboard = {
                            val clip = ClipboardUtil.readText(context)
                            if (!clip.isNullOrBlank()) {
                                manualPayloadText = clip
                            }
                        },
                        onApply = {
                            val payload = QrConnectionPayload.fromString(manualPayloadText)
                            if (payload != null) {
                                onQrScanned(payload)
                                onDismiss()
                            } else {
                                scanErrorMessage = context.getString(R.string.qr_scan_invalid_format)
                            }
                        }
                    )
                }
            }

            if (isDecodingGalleryImage && !showManualPasteInput) {
                QrDecodingOverlay(modifier = Modifier.size(boxSize))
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
                        QrScanHeader()
                        QrScanErrorBanner(scanErrorMessage)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QrGalleryButton(
                                isDecoding = isDecodingGalleryImage,
                                onClick = launchGalleryPicker,
                                modifier = Modifier.fillMaxWidth()
                            )
                            QrPasteToggleButton(
                                showManualPasteInput = showManualPasteInput,
                                onClick = { showManualPasteInput = !showManualPasteInput },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            QrCancelButton(onDismiss = onDismiss)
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
                QrScanHeader()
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
                    QrScanErrorBanner(scanErrorMessage)
                    scanModeContent(portraitBoxSize, false)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QrGalleryButton(
                            isDecoding = isDecodingGalleryImage,
                            onClick = launchGalleryPicker,
                            modifier = Modifier.weight(1f)
                        )
                        QrPasteToggleButton(
                            showManualPasteInput = showManualPasteInput,
                            onClick = { showManualPasteInput = !showManualPasteInput },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    QrCancelButton(onDismiss = onDismiss)
                }
            }
        }
    }
}
