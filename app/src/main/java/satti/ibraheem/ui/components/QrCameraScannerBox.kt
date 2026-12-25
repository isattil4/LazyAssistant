package satti.ibraheem.ui.components

import android.os.SystemClock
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.util.AppLogger
import satti.ibraheem.util.QrConnectionPayload
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val FRAME_ANALYSIS_INTERVAL_MS = 150L
private const val SCANNER_TAG = "QrCameraScanner"

@Composable
internal fun QrCameraScannerBox(
    lifecycleOwner: LifecycleOwner,
    cameraExecutor: Executor,
    onQrScanned: (QrConnectionPayload) -> Unit,
    onScanError: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier.size(260.dp)
) {
    val isDisposed = remember(lifecycleOwner) { AtomicBoolean(false) }
    val cameraProviderRef = remember(lifecycleOwner) { AtomicReference<ProcessCameraProvider?>(null) }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            isDisposed.set(true)
            cameraProviderRef.getAndSet(null)?.unbindAll()
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black)
            .border(2.dp, PulseCyan, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center
    ) {
        val minSide = minOf(maxWidth, maxHeight)
        val reticleSize = (minSide * 0.74f).coerceAtLeast(minOf(80.dp, minSide))
        val laserTravelDp = (reticleSize - 8.dp).coerceAtLeast(0.dp)

        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                val hasDispatchedScan = AtomicBoolean(false)

                val hints = mapOf<DecodeHintType, Any>(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.CHARACTER_SET to "UTF-8"
                )
                val reader = MultiFormatReader().apply { setHints(hints) }

                var lastAnalyzedAtMs = -FRAME_ANALYSIS_INTERVAL_MS
                var reusableYBytes = ByteArray(0)
                var reusableRotBytes = ByteArray(0)

                fun tryDecode(lumSource: LuminanceSource): String? {
                    val attempts: List<() -> BinaryBitmap> = listOf(
                        { BinaryBitmap(HybridBinarizer(lumSource)) },
                        { BinaryBitmap(GlobalHistogramBinarizer(lumSource)) },
                        { BinaryBitmap(HybridBinarizer(lumSource.invert())) }
                    )
                    for (bitmapProvider in attempts) {
                        try {
                            return reader.decodeWithState(bitmapProvider()).text
                        } catch (_: ReaderException) {
                            // Expected when frame does not contain a readable QR code
                        } catch (e: Exception) {
                            AppLogger.d(SCANNER_TAG, "QR decode attempt error: ${e.message}")
                        } finally {
                            reader.reset()
                        }
                    }
                    return null
                }

                fun decodeWithRoiFallback(
                    bytes: ByteArray,
                    w: Int,
                    h: Int
                ): String? {
                    val cropW = (w * 3) / 4
                    val cropH = (h * 3) / 4
                    val left = (w - cropW) / 2
                    val top = (h - cropH) / 2
                    val roiSource = PlanarYUVLuminanceSource(
                        bytes, w, h, left, top, cropW, cropH, false
                    )
                    tryDecode(roiSource)?.let { return it }

                    val fullSource = PlanarYUVLuminanceSource(
                        bytes, w, h, 0, 0, w, h, false
                    )
                    return tryDecode(fullSource)
                }

                cameraProviderFuture.addListener({
                    if (isDisposed.get()) return@addListener
                    val cameraProvider = try {
                        cameraProviderFuture.get()
                    } catch (e: Exception) {
                        previewView.post {
                            if (!isDisposed.get()) {
                                onScanError(
                                    ctx.getString(
                                        satti.ibraheem.R.string.qr_scan_camera_init_error,
                                        e.message ?: ""
                                    )
                                )
                            }
                        }
                        return@addListener
                    }
                    if (isDisposed.get()) {
                        cameraProvider.unbindAll()
                        return@addListener
                    }
                    cameraProviderRef.set(cameraProvider)
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                        try {
                            if (hasDispatchedScan.get()) return@setAnalyzer
                            val now = SystemClock.elapsedRealtime()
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
                        } catch (e: Exception) {
                            AppLogger.d(SCANNER_TAG, "Camera frame analysis skipped: ${e.message}")
                        } finally {
                            imageProxy.close()
                        }
                    }

                    val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                    if (isDisposed.get()) {
                        cameraProvider.unbindAll()
                        return@addListener
                    }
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
                            if (!isDisposed.get()) {
                                onScanError(
                                    ctx.getString(
                                        satti.ibraheem.R.string.qr_scan_camera_init_error,
                                        e.message ?: ""
                                    )
                                )
                            }
                        }
                    }
                }, ContextCompat.getMainExecutor(ctx))

                previewView
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("camera_preview_view")
        )

        val infiniteTransition = rememberInfiniteTransition(label = "scanner_laser")
        val laserProgress by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "laser_progress"
        )
        val density = LocalDensity.current
        val travelPx = with(density) { laserTravelDp.toPx() }
        val topOffsetPx = with(density) { 4.dp.toPx() }

        Box(
            modifier = Modifier
                .size(reticleSize)
                .border(2.dp, PulseCyan.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                .testTag("qr_scanner_reticle")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .graphicsLayer {
                        translationY = topOffsetPx + travelPx * laserProgress
                    }
                    .background(PulseCyan)
            )
        }
    }
}
