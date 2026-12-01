package satti.ibraheem.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Fetches, downsamples, and caches remote VLC cover/poster artwork off the main thread.
 * Shares a bounded LRU cache between the VLC screen card and MediaSession notification.
 */
class VlcArtworkRepository internal constructor(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient,
    private val publicClient: OkHttpClient = if (client === NetworkClientProvider.sharedClient) {
        NetworkClientProvider.publicHttpsClient
    } else {
        client
    }
) {
    private val bitmapCache = LruCache<String, Bitmap>(MAX_CACHED_ARTWORKS)
    private val negativeCache = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    suspend fun loadArtwork(
        profile: PcProfile?,
        vlcStatus: VlcStatus,
        isSimulatedMode: Boolean,
        deviceId: String = "",
        deviceName: String = ""
    ): Bitmap? {
        val mediaKey = vlcStatus.artworkMediaKey
        if (mediaKey.isBlank() || !vlcStatus.isConnected || vlcStatus.state == PlaybackState.STOPPED) {
            return null
        }

        val profileScope = if (isSimulatedMode) "demo" else "${profile?.id ?: 0L}"
        val cacheKey = "$profileScope|$mediaKey"

        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val now = System.currentTimeMillis()
        negativeCache[cacheKey]?.let { failedAt ->
            if (now - failedAt < NEGATIVE_CACHE_TTL_MS) {
                return null
            } else {
                negativeCache.remove(cacheKey)
            }
        }

        val createdDeferred = CompletableDeferred<Bitmap?>()
        val existingDeferred = inFlight.putIfAbsent(cacheKey, createdDeferred)
        if (existingDeferred != null) {
            return existingDeferred.await()
        }

        return try {
            val loaded = withContext(Dispatchers.IO) {
                if (isSimulatedMode) {
                    renderDemoArtworkIfAvailable(vlcStatus)
                } else {
                    fetchRemoteArtwork(
                        profile = profile,
                        artworkUrl = vlcStatus.artworkUrl,
                        deviceId = deviceId,
                        deviceName = deviceName
                    )
                }
            }
            if (loaded != null) {
                bitmapCache.put(cacheKey, loaded)
                negativeCache.remove(cacheKey)
            } else {
                negativeCache[cacheKey] = System.currentTimeMillis()
            }
            createdDeferred.complete(loaded)
            loaded
        } catch (e: Exception) {
            createdDeferred.complete(null)
            null
        } finally {
            inFlight.remove(cacheKey, createdDeferred)
        }
    }

    internal fun clearCache() {
        bitmapCache.evictAll()
        negativeCache.clear()
    }

    private fun fetchRemoteArtwork(
        profile: PcProfile?,
        artworkUrl: String,
        deviceId: String,
        deviceName: String
    ): Bitmap? {
        if (profile != null) {
            val bytesResult = CompanionHttpHelper.executeGet(
                client = client,
                host = profile.host,
                port = profile.agentPort,
                useHttps = profile.useHttps,
                path = "/vlc/art",
                authToken = profile.authToken,
                deviceId = deviceId,
                deviceName = deviceName
            ) { response, _ ->
                readBoundedBytes(response.body)
            }
            bytesResult.getOrNull()?.let { raw ->
                decodeDownsampledBitmap(raw, MAX_ARTWORK_DIM_PX)?.let { return it }
            }
        }

        val trimmedUrl = artworkUrl.trim()
        if (trimmedUrl.startsWith("https://", ignoreCase = true)) {
            return try {
                val request = Request.Builder().url(trimmedUrl).get().build()
                publicClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val raw = readBoundedBytes(response.body) ?: return@use null
                    decodeDownsampledBitmap(raw, MAX_ARTWORK_DIM_PX)
                }
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun readBoundedBytes(body: okhttp3.ResponseBody?): ByteArray? {
        val stream = body?.byteStream() ?: return null
        return stream.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(chunk)
                if (read == -1) break
                total += read
                if (total > MAX_ARTWORK_BYTES) {
                    return@use null
                }
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray().takeIf { it.isNotEmpty() }
        }
    }

    internal fun decodeDownsampledBitmap(bytes: ByteArray, maxDimPx: Int = MAX_ARTWORK_DIM_PX): Bitmap? {
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null

            var sampleSize = 1
            while ((width / sampleSize) > maxDimPx || (height / sampleSize) > maxDimPx) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    private fun renderDemoArtworkIfAvailable(vlcStatus: VlcStatus): Bitmap? {
        val artRef = vlcStatus.artworkUrl.trim().lowercase()
        if (!artRef.startsWith("demo://")) return null

        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val (startColor, endColor, accentColor) = when {
            artRef.contains("interstellar") -> Triple(0xFF0A192F.toInt(), 0xFF1E3A5F.toInt(), 0xFFF59E0B.toInt())
            artRef.contains("inception") -> Triple(0xFF1E1B4B.toInt(), 0xFF312E81.toInt(), 0xFF38BDF8.toInt())
            artRef.contains("blade") -> Triple(0xFF2D0F1E.toInt(), 0xFF4C1D3D.toInt(), 0xFFFB7185.toInt())
            else -> Triple(0xFF0F172A.toInt(), 0xFF1E293B.toInt(), 0xFF22D3EE.toInt())
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                startColor, endColor, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 48
        }
        canvas.drawCircle(size * 0.72f, size * 0.28f, size * 0.34f, glowPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = accentColor
            alpha = 200
        }
        val inset = 36f
        canvas.drawRoundRect(
            RectF(inset, inset, size - inset, size - inset),
            28f,
            28f,
            ringPaint
        )

        val innerCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 230
        }
        canvas.drawCircle(size / 2f, size / 2f, max(16f, size * 0.14f), innerCirclePaint)
        return bmp
    }

    companion object {
        internal const val MAX_ARTWORK_DIM_PX = 512
        internal const val MAX_ARTWORK_BYTES = 5 * 1024 * 1024
        private const val MAX_CACHED_ARTWORKS = 10
        private const val NEGATIVE_CACHE_TTL_MS = 15_000L

        @Volatile
        private var INSTANCE: VlcArtworkRepository? = null

        fun getInstance(context: Context): VlcArtworkRepository {
            NetworkClientProvider.init(context.applicationContext)
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: VlcArtworkRepository(NetworkClientProvider.sharedClient).also {
                    INSTANCE = it
                }
            }
        }
    }
}
