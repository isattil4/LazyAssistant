package satti.ibraheem.ui.components

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import satti.ibraheem.util.QrCodeUtil
import satti.ibraheem.util.QrConnectionPayload

internal sealed interface QrGalleryDecodeResult {
    data class Success(val payload: QrConnectionPayload) : QrGalleryDecodeResult
    data object NotLazyAssQr : QrGalleryDecodeResult
    data object NotDetected : QrGalleryDecodeResult
    data class Error(val detail: String) : QrGalleryDecodeResult
}

internal suspend fun decodeQrPayloadFromUri(
    context: Context,
    uri: Uri
): QrGalleryDecodeResult = withContext(Dispatchers.IO) {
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

        val decodedText = try {
            QrCodeUtil.decodeQrCode(bitmap)
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }

        if (decodedText == null) {
            return@withContext QrGalleryDecodeResult.NotDetected
        }
        val payload = QrConnectionPayload.fromString(decodedText)
        if (payload != null) {
            QrGalleryDecodeResult.Success(payload)
        } else {
            QrGalleryDecodeResult.NotLazyAssQr
        }
    } catch (e: Exception) {
        QrGalleryDecodeResult.Error(e.message ?: "")
    }
}
