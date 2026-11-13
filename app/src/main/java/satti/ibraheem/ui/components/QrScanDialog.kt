package satti.ibraheem.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.atomic.AtomicBoolean
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.QrCodeUtil
import satti.ibraheem.util.QrConnectionPayload
import java.util.concurrent.Executors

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

    // Pick image from gallery fallback
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
                    android.graphics.ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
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

                                            val yPlane = imageProxy.planes[0]
                                            val buffer = yPlane.buffer
                                            val rowStride = yPlane.rowStride
                                            val width = imageProxy.width
                                            val height = imageProxy.height

                                            val yBytes = ByteArray(width * height)
                                            if (rowStride == width) {
                                                buffer.get(yBytes)
                                            } else {
                                                for (row in 0 until height) {
                                                    buffer.position(row * rowStride)
                                                    buffer.get(yBytes, row * width, width)
                                                }
                                            }

                                            val rotation = imageProxy.imageInfo.rotationDegrees
                                            val (finalBytes, finalWidth, finalHeight) = when (rotation) {
                                                90 -> {
                                                    val rot = ByteArray(width * height)
                                                    var i = 0
                                                    for (x in 0 until width) {
                                                        for (y in height - 1 downTo 0) {
                                                            rot[i++] = yBytes[y * width + x]
                                                        }
                                                    }
                                                    Triple(rot, height, width)
                                                }
                                                180 -> {
                                                    val rot = ByteArray(width * height)
                                                    var i = 0
                                                    for (idx in (width * height - 1) downTo 0) {
                                                        rot[i++] = yBytes[idx]
                                                    }
                                                    Triple(rot, width, height)
                                                }
                                                270 -> {
                                                    val rot = ByteArray(width * height)
                                                    var i = 0
                                                    for (x in width - 1 downTo 0) {
                                                        for (y in 0 until height) {
                                                            rot[i++] = yBytes[y * width + x]
                                                        }
                                                    }
                                                    Triple(rot, height, width)
                                                }
                                                else -> Triple(yBytes, width, height)
                                            }

                                            val source = PlanarYUVLuminanceSource(
                                                finalBytes,
                                                finalWidth,
                                                finalHeight,
                                                0, 0,
                                                finalWidth,
                                                finalHeight,
                                                false
                                            )

                                            fun tryDecode(lumSource: com.google.zxing.LuminanceSource): String? {
                                                // 1. HybridBinarizer
                                                try {
                                                    return reader.decodeWithState(BinaryBitmap(HybridBinarizer(lumSource))).text
                                                } catch (_: Exception) {} finally { reader.reset() }

                                                // 2. GlobalHistogramBinarizer (high tolerance for monitor glare & reflections)
                                                try {
                                                    return reader.decodeWithState(BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(lumSource))).text
                                                } catch (_: Exception) {} finally { reader.reset() }

                                                // 3. Inverted HybridBinarizer
                                                try {
                                                    return reader.decodeWithState(BinaryBitmap(HybridBinarizer(lumSource.invert()))).text
                                                } catch (_: Exception) {} finally { reader.reset() }

                                                // 4. Inverted GlobalHistogramBinarizer
                                                try {
                                                    return reader.decodeWithState(BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(lumSource.invert()))).text
                                                } catch (_: Exception) {} finally { reader.reset() }

                                                return null
                                            }

                                            var decodedText = tryDecode(source)

                                            // If rotated source failed, also attempt unrotated frame
                                            if (decodedText.isNullOrBlank() && rotation != 0) {
                                                val unrotatedSource = PlanarYUVLuminanceSource(
                                                    yBytes,
                                                    width,
                                                    height,
                                                    0, 0,
                                                    width,
                                                    height,
                                                    false
                                                )
                                                decodedText = tryDecode(unrotatedSource)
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
                            // Animated Laser Line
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
                    // Camera Permission Required Box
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
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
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
                    // Manual Payload Input Box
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

                // Alternative Actions Row: Pick Image from Gallery & Toggle Manual Input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { photoPickerLauncher.launch("image/*") },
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
