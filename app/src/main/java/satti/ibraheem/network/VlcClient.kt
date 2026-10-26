package satti.ibraheem.network

import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class VlcClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .build()

    suspend fun getStatus(host: String, port: Int, password: String): VlcStatus = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val url = "http://$host:$port/requests/status.json"
        val requestBuilder = Request.Builder().url(url)

        if (password.isNotEmpty()) {
            val credential = Credentials.basic("", password)
            requestBuilder.header("Authorization", credential)
        }

        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (!response.isSuccessful) {
                    return@withContext VlcStatus(
                        isConnected = false,
                        latencyMs = null,
                        errorMessage = "VLC HTTP error ${response.code}: Check password in settings"
                    )
                }

                val body = response.body?.string() ?: return@withContext VlcStatus(
                    isConnected = false,
                    latencyMs = null,
                    errorMessage = "Empty response from VLC"
                )

                parseVlcStatusJson(body, elapsed)
            }
        } catch (e: Exception) {
            VlcStatus(
                isConnected = false,
                latencyMs = null,
                errorMessage = "Cannot reach VLC at $host:$port (${e.localizedMessage ?: "Connection refused"})"
            )
        }
    }

    suspend fun sendCommand(
        host: String,
        port: Int,
        password: String,
        command: String,
        params: Map<String, String> = emptyMap()
    ): Result<VlcStatus> = withContext(Dispatchers.IO) {
        val paramString = if (params.isNotEmpty()) {
            "&" + params.entries.joinToString("&") { "${it.key}=${it.value}" }
        } else {
            ""
        }
        val url = "http://$host:$port/requests/status.json?command=$command$paramString"
        val requestBuilder = Request.Builder().url(url)

        if (password.isNotEmpty()) {
            val credential = Credentials.basic("", password)
            requestBuilder.header("Authorization", credential)
        }

        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        Exception("VLC error: HTTP ${response.code}")
                    )
                }
                val body = response.body?.string()
                if (body != null) {
                    Result.success(parseVlcStatusJson(body))
                } else {
                    Result.success(VlcStatus(isConnected = true))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseVlcStatusJson(jsonString: String, latencyMs: Long? = null): VlcStatus {
        return try {
            val json = JSONObject(jsonString)
            val stateStr = json.optString("state", "stopped").lowercase()
            val state = when (stateStr) {
                "playing" -> PlaybackState.PLAYING
                "paused" -> PlaybackState.PAUSED
                "stopped" -> PlaybackState.STOPPED
                else -> PlaybackState.UNKNOWN
            }

            val time = json.optLong("time", 0L)
            val length = json.optLong("length", 0L)
            val position = json.optDouble("position", 0.0).toFloat()
            val rawVolume = json.optInt("volume", 256)
            // 256 in VLC = 100%
            val volumePercent = ((rawVolume / 256.0) * 100).toInt().coerceIn(0, 200)
            val isFullscreen = json.optBoolean("fullscreen", false)
            val rate = json.optDouble("rate", 1.0).toFloat()

            // Try to extract track title / artist / filename
            var title = ""
            var artist = ""
            var album = ""
            var filename = ""

            val infoObj = json.optJSONObject("information")
            if (infoObj != null) {
                val categoryObj = infoObj.optJSONObject("category")
                if (categoryObj != null) {
                    val metaObj = categoryObj.optJSONObject("meta")
                    if (metaObj != null) {
                        title = metaObj.optString("title", "")
                        artist = metaObj.optString("artist", "")
                        album = metaObj.optString("album", "")
                        filename = metaObj.optString("filename", "")
                    }
                }
            }

            val displayTitle = when {
                title.isNotBlank() -> title
                filename.isNotBlank() -> filename
                state == PlaybackState.PLAYING -> "Active Playback"
                else -> "No Media Playing"
            }

            VlcStatus(
                isConnected = true,
                latencyMs = latencyMs,
                state = state,
                title = displayTitle,
                artist = artist,
                album = album,
                filename = filename,
                timeSeconds = time,
                lengthSeconds = length,
                positionPercent = position,
                volume = rawVolume,
                volumePercent = volumePercent,
                isFullscreen = isFullscreen,
                playbackRate = rate,
                errorMessage = null
            )
        } catch (e: Exception) {
            VlcStatus(
                isConnected = true,
                latencyMs = latencyMs,
                errorMessage = "Failed to parse VLC status: ${e.message}"
            )
        }
    }
}
