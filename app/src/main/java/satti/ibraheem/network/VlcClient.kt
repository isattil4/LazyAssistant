package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.util.CryptoUtil
import java.util.concurrent.TimeUnit

class VlcClient(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient
) {

    private fun buildCompanionBaseUrl(host: String, port: Int, useHttps: Boolean): String {
        val scheme = if (useHttps) "https" else "http"
        return "$scheme://$host:$port"
    }

    private fun applyCompanionHeaders(
        builder: Request.Builder,
        profile: PcProfile,
        method: String,
        path: String
    ) {
        val timestamp = System.currentTimeMillis()
        builder.header("X-LazyAss-Timestamp", timestamp.toString())
        builder.header("X-LazyAssistant-Timestamp", timestamp.toString())
        builder.header("X-DeskPulse-Timestamp", timestamp.toString())

        builder.header("X-VLC-Port", profile.vlcPort.toString())
        if (profile.vlcPassword.isNotEmpty()) {
            builder.header("X-VLC-Password", profile.vlcPassword)
        }

        if (profile.authToken.isNotBlank()) {
            builder.header("Authorization", "Bearer ${profile.authToken}")
            builder.header("X-LazyAss-Token", profile.authToken)
            builder.header("X-LazyAssistant-Token", profile.authToken)
            builder.header("X-DeskPulse-Token", profile.authToken)
            val signaturePayload = CryptoUtil.buildSignaturePayload(timestamp, method, path, "")
            val signature = CryptoUtil.computeHmacSha256(signaturePayload, profile.authToken)
            builder.header("X-LazyAss-Signature", signature)
            builder.header("X-LazyAssistant-Signature", signature)
            builder.header("X-DeskPulse-Signature", signature)
        }

        if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
            builder.header("X-LazyAss-Encrypted", "true")
            builder.header("X-LazyAssistant-Encrypted", "true")
            builder.header("X-DeskPulse-Encrypted", "true")
        }
    }

    private fun extractErrorMessage(response: okhttp3.Response): String {
        val rawBody = try {
            response.body?.string()
        } catch (_: Exception) {
            null
        }
        if (!rawBody.isNullOrBlank()) {
            try {
                val json = JSONObject(rawBody)
                val err = json.optString("error", "")
                if (err.isNotBlank()) return err
                val msg = json.optString("message", "")
                if (msg.isNotBlank()) return msg
            } catch (_: Exception) {
            }
        }
        return when (response.code) {
            401 -> "Unauthorized: Companion requires valid Auth Token"
            403 -> "Forbidden: Mode mismatch (E2EE/Token key required)"
            502 -> "VLC Player is not running on PC or HTTP interface is disabled"
            else -> "HTTP ${response.code}"
        }
    }

    suspend fun getStatus(profile: PcProfile): VlcStatus = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()

        // Route strictly through Python companion server with configured mode (HTTPS, Auth Token, E2EE)
        val companionPath = "/vlc/status"
        val companionUrl = "${
            buildCompanionBaseUrl(
                profile.host,
                profile.agentPort,
                profile.useHttps
            )
        }$companionPath"
        val reqBuilder = Request.Builder().url(companionUrl)
        applyCompanionHeaders(reqBuilder, profile, "GET", companionPath)

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (response.isSuccessful) {
                    val rawBody = response.body?.string()
                    if (!rawBody.isNullOrBlank()) {
                        val body =
                            if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                                CryptoUtil.unwrapJsonIfEncrypted(rawBody, profile.encryptionKey, profile.useHttps)
                            } else {
                                rawBody
                            }
                        return@withContext parseVlcStatusJson(body, elapsed)
                    }
                    return@withContext VlcStatus(isConnected = true, latencyMs = elapsed)
                } else {
                    val err = extractErrorMessage(response)
                    return@withContext VlcStatus(
                        isConnected = false,
                        latencyMs = null,
                        errorMessage = err
                    )
                }
            }
        } catch (e: Exception) {
            return@withContext VlcStatus(
                isConnected = false,
                latencyMs = null,
                errorMessage = "Cannot reach Lazy Assistant at ${profile.host}:${profile.agentPort} (${e.localizedMessage ?: "Connection error"})"
            )
        }
    }

    suspend fun sendCommand(
        profile: PcProfile,
        command: String,
        params: Map<String, String> = emptyMap()
    ): Result<VlcStatus> = withContext(Dispatchers.IO) {
        val paramString = if (params.isNotEmpty()) {
            "&" + params.entries.joinToString("&") { "${it.key}=${it.value}" }
        } else {
            ""
        }

        // Route strictly through Python companion server
        val companionPath = "/vlc/command"
        val companionUrl = "${
            buildCompanionBaseUrl(
                profile.host,
                profile.agentPort,
                profile.useHttps
            )
        }$companionPath?command=$command$paramString"
        val reqBuilder = Request.Builder().url(companionUrl)
        applyCompanionHeaders(reqBuilder, profile, "GET", companionPath)

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    val rawBody = response.body?.string()
                    if (!rawBody.isNullOrBlank()) {
                        val body =
                            if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                                CryptoUtil.unwrapJsonIfEncrypted(rawBody, profile.encryptionKey, profile.useHttps)
                            } else {
                                rawBody
                            }
                        return@withContext Result.success(parseVlcStatusJson(body))
                    }
                    return@withContext Result.success(VlcStatus(isConnected = true))
                } else {
                    val err = extractErrorMessage(response)
                    return@withContext Result.failure(Exception(err))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getPlaylist(profile: PcProfile): Result<List<VlcPlaylistItem>> =
        withContext(Dispatchers.IO) {
            // Route strictly through Python companion server
            val companionPath = "/vlc/playlist"
            val companionUrl = "${
                buildCompanionBaseUrl(
                    profile.host,
                    profile.agentPort,
                    profile.useHttps
                )
            }$companionPath"
            val reqBuilder = Request.Builder().url(companionUrl)
            applyCompanionHeaders(reqBuilder, profile, "GET", companionPath)

            try {
                client.newCall(reqBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val rawBody = response.body?.string()
                        if (!rawBody.isNullOrBlank()) {
                            val body =
                                if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                                    CryptoUtil.unwrapJsonIfEncrypted(rawBody, profile.encryptionKey, profile.useHttps)
                                } else {
                                    rawBody
                                }
                            return@withContext Result.success(parsePlaylistJson(body))
                        }
                        return@withContext Result.success(emptyList())
                    } else {
                        val err = extractErrorMessage(response)
                        return@withContext Result.failure(Exception(err))
                    }
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun streamVlcEvents(profile: PcProfile): Flow<VlcStatus> = flow {
        val companionPath = "/vlc/events"
        val companionUrl = "${
            buildCompanionBaseUrl(
                profile.host,
                profile.agentPort,
                profile.useHttps
            )
        }$companionPath"
        val reqBuilder = Request.Builder()
            .url(companionUrl)
            .header("Accept", "text/event-stream")
        applyCompanionHeaders(reqBuilder, profile, "GET", companionPath)

        val sseClient = client.newBuilder()
            .connectTimeout(3000, TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        val response = try {
            sseClient.newCall(reqBuilder.build()).execute()
        } catch (e: Exception) {
            emit(
                VlcStatus(
                    isConnected = false,
                    errorMessage = e.localizedMessage ?: "Connection error"
                )
            )
            return@flow
        }

        try {
            if (!response.isSuccessful) {
                val err = extractErrorMessage(response)
                emit(
                    VlcStatus(
                        isConnected = false,
                        errorMessage = if (err.isNotBlank()) err else "HTTP ${response.code}"
                    )
                )
                return@flow
            }
            val source = response.body?.source() ?: return@flow
            while (true) {
                val line = try {
                    if (source.exhausted()) break
                    source.readUtf8Line() ?: break
                } catch (_: Exception) {
                    break
                }
                if (line.startsWith("data:")) {
                    val rawData = line.removePrefix("data:").trim()
                    if (rawData.isNotBlank()) {
                        val parsed = try {
                            val body =
                                if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                                    CryptoUtil.unwrapJsonIfEncrypted(rawData, profile.encryptionKey, profile.useHttps)
                                } else {
                                    rawData
                                }
                            parseVlcStatusJson(body)
                        } catch (_: Exception) {
                            null
                        }
                        if (parsed != null) {
                            emit(parsed)
                        }
                    }
                }
            }
        } finally {
            try {
                response.close()
            } catch (_: Exception) {
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun parsePlaylistJson(jsonString: String): List<VlcPlaylistItem> {
        val result = mutableListOf<VlcPlaylistItem>()
        try {
            val root = JSONObject(jsonString)
            fun traverse(node: JSONObject) {
                val children = node.optJSONArray("children") ?: return
                for (i in 0 until children.length()) {
                    val child = children.optJSONObject(i) ?: continue
                    val type = child.optString("type")
                    if (type == "leaf") {
                        val id = child.optString("id")
                        val name = child.optString("name")
                        val duration = child.optLong("duration", 0L)
                        val isCurrent = child.has("current")
                        val uri = child.optString("uri", "")
                        result.add(
                            VlcPlaylistItem(
                                id = id,
                                name = name,
                                durationSeconds = duration,
                                isCurrent = isCurrent,
                                uri = uri
                            )
                        )
                    } else if (type == "node") {
                        traverse(child)
                    }
                }
            }
            traverse(root)
        } catch (_: Exception) {
        }
        return result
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
            val audioTracks = mutableListOf<VlcTrackInfo>()
            val subtitleTracks = mutableListOf<VlcTrackInfo>()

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

                    // Parse stream tracks
                    var audioIdx = 1
                    var subIdx = 0
                    val keys = categoryObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (key.startsWith("Stream", ignoreCase = true)) {
                            val streamObj = categoryObj.optJSONObject(key) ?: continue
                            val type = streamObj.optString("Type", "")
                            val lang = streamObj.optString("Language", "")
                            val codec = streamObj.optString("Codec", "")
                            val desc = streamObj.optString("Description", "")
                            val label = buildString {
                                if (lang.isNotBlank()) append(lang)
                                if (desc.isNotBlank()) {
                                    if (isNotEmpty()) append(" - ")
                                    append(desc)
                                } else if (codec.isNotBlank()) {
                                    if (isNotEmpty()) append(" (")
                                    append(codec.take(20))
                                    if (isNotEmpty()) append(")")
                                }
                                if (isEmpty()) append(key)
                            }

                            if (type.equals("Audio", ignoreCase = true)) {
                                audioTracks.add(
                                    VlcTrackInfo(
                                        id = audioIdx++,
                                        name = label,
                                        language = lang,
                                        codec = codec
                                    )
                                )
                            } else if (type.equals("Subtitle", ignoreCase = true)) {
                                subtitleTracks.add(
                                    VlcTrackInfo(
                                        id = subIdx++,
                                        name = label,
                                        language = lang,
                                        codec = codec
                                    )
                                )
                            }
                        }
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
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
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
