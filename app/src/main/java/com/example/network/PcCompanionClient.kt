package com.example.network

import com.example.model.PowerAction
import com.example.model.SystemAudioStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class PcCompanionClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .writeTimeout(2500, TimeUnit.MILLISECONDS)
        .build()

    suspend fun ping(host: String, port: Int): Pair<Boolean, Long?> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val url = "http://$host:$port/status"
        val request = Request.Builder().url(url).build()

        try {
            client.newCall(request).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (response.isSuccessful) {
                    Pair(true, elapsed)
                } else {
                    Pair(false, null)
                }
            }
        } catch (_: Exception) {
            Pair(false, null)
        }
    }

    suspend fun getSystemAudio(host: String, port: Int): Result<SystemAudioStatus> = withContext(Dispatchers.IO) {
        val url = "http://$host:$port/audio/status"
        val request = Request.Builder().url(url).build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP ${response.code}"))
                }
                val body = response.body?.string() ?: return@withContext Result.failure(Exception("Empty body"))
                val json = JSONObject(body)
                val volume = json.optInt("volume", 50)
                val muted = json.optBoolean("muted", false)
                Result.success(
                    SystemAudioStatus(
                        volume = volume.coerceIn(0, 100),
                        isMuted = muted,
                        isConnected = true
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setSystemVolume(host: String, port: Int, volume: Int): Result<Int> = withContext(Dispatchers.IO) {
        val clamped = volume.coerceIn(0, 100)
        val url = "http://$host:$port/audio/volume"
        val jsonPayload = JSONObject().put("volume", clamped).toString()
        val request = Request.Builder()
            .url(url)
            .post(jsonPayload.toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(clamped)
                } else {
                    Result.failure(Exception("Failed to set volume: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun toggleMute(host: String, port: Int, mute: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val url = "http://$host:$port/audio/mute"
        val jsonPayload = JSONObject().put("muted", mute).toString()
        val request = Request.Builder()
            .url(url)
            .post(jsonPayload.toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(mute)
                } else {
                    Result.failure(Exception("Failed to toggle mute: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun executePowerAction(
        host: String,
        port: Int,
        action: PowerAction,
        delaySeconds: Int = 0
    ): Result<String> = withContext(Dispatchers.IO) {
        val endpoint = when (action) {
            PowerAction.SHUTDOWN -> "shutdown"
            PowerAction.HIBERNATE -> "hibernate"
            PowerAction.SLEEP -> "sleep"
            PowerAction.RESTART -> "restart"
            PowerAction.LOCK -> "lock"
            PowerAction.WAKE_ON_LAN -> "wake"
        }

        val url = "http://$host:$port/power/$endpoint"
        val json = JSONObject()
        if (delaySeconds > 0) {
            json.put("delay", delaySeconds)
        }
        val request = Request.Builder()
            .url(url)
            .post(json.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val msg = if (delaySeconds > 0) {
                        "${action.title} scheduled in ${delaySeconds / 60}m"
                    } else {
                        "${action.title} executed successfully"
                    }
                    Result.success(msg)
                } else {
                    Result.failure(Exception("${action.title} failed: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun cancelScheduledShutdown(host: String, port: Int): Result<String> = withContext(Dispatchers.IO) {
        val url = "http://$host:$port/power/cancel"
        val request = Request.Builder()
            .url(url)
            .post("{}".toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success("Scheduled shutdown cancelled")
                } else {
                    Result.failure(Exception("Failed to cancel shutdown"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
