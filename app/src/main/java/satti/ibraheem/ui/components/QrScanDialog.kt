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
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.QrCodeUtil
import satti.ibraheem.util.QrConnectionPayload
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val FRAME_ANALYSIS_INTERVAL_MS = 150L

@Composable
fun QrScanDialog(
    onQrScanned: (QrConnectionPayload) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboardManager = LocalClipboardManager.current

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
                        scanErrorMessage = "Valid QR code found, but not a Lazy Assistant connection payload."
                    }
                } else {
                    scanErrorMessage = "No QR code could be detected in this image."
                }
            } catch (e: Exception) {
                scanErrorMessage = "Failed to load image: ${e.message}"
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

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("qr_scan_dialog"),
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
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column {
                    Text(
                        text = "Scan Connection QR",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = "Point camera at Lazy Assistant QR code",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (scanErrorMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(PulseRose.copy(alpha = 0.15f))
                            .border(1.dp, PulseRose.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = scanErrorMessage!!,
                            color = PulseRose,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
                        )
                    }
                }

                if (hasCameraPermission && !showManualPasteInput) {
                    // CameraX Viewfinder with Laser Reticle
                    Box(
                        modifier = Modifier
                            .size(260.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black)
                            .border(2.dp, PulseCyan, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                val hasDispatchedScan = AtomicBoolean(false)

                                val hints = mapOf<DecodeHintType, Any>(
                                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                    DecodeHintType.TRY_HARDER to true,
                                    DecodeHintType.CHARACTER_SET to "UTF-8"
                                )
                                val reader = MultiFormatReader().apply { setHints(hints) }

                                // Single-thread analyzer owns these reusable buffers cleanly
                                var lastAnalyzedAtMs = 0L
                                var reusableYBytes = ByteArray(0)
                                var reusableRotBytes = ByteArray(0)

                                fun tryDecode(lumSource: LuminanceSource): String? {
                                    try {
                                        return reader.decodeWithState(BinaryBitmap(HybridBinarizer(lumSource))).text
                                    } catch (_: Exception) {
                                    } finally {
                                        reader.reset()
                                    }
                                    try {
                                        return reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(lumSource))).text
                                    } catch (_: Exception) {
                                    } finally {
                                        reader.reset()
                                    }
                                    try {
                                        return reader.decodeWithState(BinaryBitmap(HybridBinarizer(lumSource.invert()))).text
                                    } catch (_: Exception) {
                                    } finally {
                                        reader.reset()
                                    }
                                    return null
                                }

                                fun decodeWithRoiFallback(
                                    bytes: ByteArray,
                                    w: Int,
                                    h: Int
                                ): String? {
                                    // 1. Fast path: center 75% ROI matching the reticle
                                    val cropW = (w * 3) / 4
                                    val cropH = (h * 3) / 4
                                    val left = (w - cropW) / 2
                                    val top = (h - cropH) / 2
                                    val roiSource = PlanarYUVLuminanceSource(
                                        bytes, w, h, left, top, cropW, cropH, false
                                    )
                                    tryDecode(roiSource)?.let { return it }

                                    // 2. Fallback: full frame
                                    val fullSource = PlanarYUVLuminanceSource(
                                        bytes, w, h, 0, 0, w, h, false
                                    )
                                    return tryDecode(fullSource)
                                }

                                cameraProviderFuture.addListener({
                                    val cameraProvider = cameraProviderFuture.get()
                                    val preview = Preview.Builder().build().also {
                                        it.setSurfaceProvider(previewView.surfaceProvider)
                                    }

                                    val imageAnalysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()

                                    imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                        try {
                                            if (hasDispatchedScan.get()) return@setAnalyzer
                                            val now = System.currentTimeMillis()
                                            if (now - lastAnalyzedAtMs < FRAME_ANALYSIS_INTERVAL_MS) {
                                                return@setAnalyzer
                                            }
                                            lastAnalyzedAtMs = now

                                            val yPlane = imageProxy.planes[0]
                                            val buffer = yPlane.buffer
                                            val rowStride = yPlane.rowStride
                                            val width = imageProxy.width
                                            val height = imageProxy.height
                                            val pixelCount = width * height

                                            if (reusableYBytes.size < pixelCount) {
                                                reusableYBytes = ByteArray(pixelCount)
                                            }
                                            val yBytes = reusableYBytes
                                            if (rowStride == width) {
                                                buffer.get(yBytes, 0, pixelCount)
                                            } else {
                                                for (row in 0 until height) {
                                                    buffer.position(row * rowStride)
                                                    buffer.get(yBytes, row * width, width)
                                                }
                                            }

                                            val rotation = imageProxy.imageInfo.rotationDegrees
                                            var finalBytes = yBytes
                                            var finalWidth = width
                                            var finalHeight = height

                                            if (rotation != 0) {
                                                if (reusableRotBytes.size < pixelCount) {
                                                    reusableRotBytes = ByteArray(pixelCount)
                                                }
                                                val rot = reusableRotBytes
                                                when (rotation) {
                                                    90 -> {
                                                        var i = 0
                                                        for (x in 0 until width) {
                                                            for (y in height - 1 downTo 0) {
                                                                rot[i++] = yBytes[y * width + x]
                                                            }
                                                        }
                                                        finalBytes = rot
                                                        finalWidth = height
                                                        finalHeight = width
                                                    }
                                                    180 -> {
                                                        var i = 0
                                                        for (idx in (pixelCount - 1) downTo 0) {
                                                            rot[i++] = yBytes[idx]
                                                        }
                                                        finalBytes = rot
                                                    }
                                                    270 -> {
                                                        var i = 0
                                                        for (x in width - 1 downTo 0) {
                                                            for (y in 0 until height) {
                                                                rot[i++] = yBytes[y * width + x]
                                                            }
                                                        }
                                                        finalBytes = rot
                                                        finalWidth = height
                                                        finalHeight = width
                                                    }
                                                }
                                            }

                                            var decodedText = decodeWithRoiFallback(
                                                finalBytes, finalWidth, finalHeight
                                            )
                                            if (decodedText.isNullOrBlank() && rotation != 0) {
                                                decodedText = decodeWithRoiFallback(yBytes, width, height)
                                            }

                                            if (!decodedText.isNullOrBlank() && !hasDispatchedScan.get()) {
                                                val payload = QrConnectionPayload.fromString(decodedText)
                                                if (payload != null && hasDispatchedScan.compareAndSet(false, true)) {
                                                    previewView.post {
                                                        onQrScanned(payload)
                                                        onDismiss()
                                                    }
                                                }
                                            }
                                        } catch (_: Exception) {
                                            // Frame analysis skipped
                                        } finally {
                                            imageProxy.close()
                                        }
                                    }

                                    val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                                    try {
                                        cameraProvider.unbindAll()
                                        cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            cameraSelector,
                                            preview,
                                            imageAnalysis
                                        )
                                    } catch (e: Exception) {
                                        previewView.post {
                                            scanErrorMessage = "Camera initialization failed: ${e.message}"
                                        }
                                    }
                                }, ContextCompat.getMainExecutor(ctx))

                                previewView
                            },
                            modifier = Modifier.fillMaxSize().testTag("camera_preview_view")
                        )

                        // Glowing Viewfinder Target Box Overlay
                        val infiniteTransition = rememberInfiniteTransition(label = "scanner_laser")
                        val laserOffset by infiniteTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 180f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(1800, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "laser_y"
                        )

                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .border(2.dp, PulseCyan.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .padding(top = laserOffset.dp)
                                    .background(PulseCyan)
                            )
                        }
                    }
                } else if (!hasCameraPermission && !showManualPasteInput) {
                    Box(
                        modifier = Modifier
                            .size(260.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(PulseCardBgElevated)
                            .border(1.dp, PulseBorder, RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.CameraAlt,
                                contentDescription = null,
                                tint = PulseCyan,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Camera Permission Required",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = "Allow camera access to scan connection QR codes directly.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondaryDark,
                                    fontSize = 11.sp
                                ),
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                colors = ButtonDefaults.buttonColors(containerColor = PulseCyan, contentColor = Color.White),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Grant Permission")
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Paste Connection Code or JSON Payload",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondaryDark,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        OutlinedTextField(
                            value = manualPayloadText,
                            onValueChange = { manualPayloadText = it },
                            placeholder = { Text("{\"type\":\"lazyass_connection\", ...}") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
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
                                    val clip = clipboardManager.getText()?.text
                                    if (!clip.isNullOrBlank()) {
                                        manualPayloadText = clip
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Paste Clip", fontSize = 11.sp)
                            }

                            Button(
                                onClick = {
                                    val payload = QrConnectionPayload.fromString(manualPayloadText)
                                    if (payload != null) {
                                        onQrScanned(payload)
                                        onDismiss()
                                    } else {
                                        scanErrorMessage = "Invalid connection code format."
                                    }
                                },
                                enabled = manualPayloadText.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = PulseCyan, contentColor = Color.White),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Apply", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    }
                }

                // Alternative Actions Row: Android Photo Picker & Toggle Manual Input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.weight(1f).testTag("pick_qr_from_gallery_button"),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("From Gallery", color = PulseCyan, fontSize = 11.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { showManualPasteInput = !showManualPasteInput },
                        modifier = Modifier.weight(1f).testTag("toggle_manual_paste_button"),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (showManualPasteInput) "Use Camera" else "Paste Code", color = PulseCyan, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark)
            ) {
                Text("Cancel")
            }
        },
        confirmButton = {}
    )
}
