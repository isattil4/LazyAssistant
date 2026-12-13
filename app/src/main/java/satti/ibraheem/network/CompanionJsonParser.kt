package satti.ibraheem.network

import org.json.JSONArray
import org.json.JSONObject
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.DisplayMonitor
import satti.ibraheem.model.PairResult
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemBroadcastEvent

internal object CompanionJsonParser {

    fun parseStatusResult(
        body: String,
        elapsed: Long,
        profile: PcProfile,
        peerFp: String?
    ): CompanionStatusResult {
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            JSONObject()
        }
        val hostname = json.optString("hostname", "")
        val os = json.optString("os", "")
        val isAuth = json.optBoolean("authenticated", false)
        val stateVersion = json.optLong("state_version", 0L)
        val deviceRole = json.optString("device_role", "admin")
        val activeClients = json.optInt("active_clients", 1)
        val pairedClients = json.optInt("paired_clients", 1)
        val schedObj = json.optJSONObject("scheduled_power")
        val schedAction = parseScheduledPowerAction(schedObj?.optString("action"))
        val schedRemaining = schedObj?.optInt("seconds_remaining", 0)?.takeIf { it > 0 && schedAction != null }
        val subnetPrefix = if (json.has("subnet_prefix")) {
            json.optInt("subnet_prefix", -1).takeIf { it in 1..32 }
        } else null
        val serverVersion = json.optString("server_version", "").trim().takeIf { it.isNotEmpty() }
        val apiVersion = if (json.has("api_version")) {
            json.optInt("api_version", -1).takeIf { it > 0 }
        } else null
        val availableUpdate = parseCompanionUpdateInfo(json.optJSONObject("update_available"))
        val serverId = json.optString("server_id", "").trim()
        val discoveryKey = json.optString("discovery_key", "").trim()
        val guestVlcOnly = json.optBoolean("guest_vlc_only", false)
        val supportsRepeatMode = json.optBoolean("supports_repeat_mode", false)

        val mismatch = if (isAuth && profile.authToken.isBlank()) {
            "Server requires an Auth Token, but none is configured in your app profile."
        } else null

        return CompanionStatusResult(
            isOnline = true,
            latencyMs = elapsed,
            hostname = hostname,
            os = os,
            isAuthenticated = isAuth,
            modeMismatchWarning = mismatch,
            stateVersion = stateVersion,
            deviceRole = deviceRole,
            activeClients = activeClients,
            pairedClients = pairedClients,
            scheduledPowerAction = schedAction,
            scheduledPowerSecondsRemaining = schedRemaining,
            subnetPrefixLength = subnetPrefix,
            serverVersion = serverVersion,
            apiVersion = apiVersion,
            availableUpdate = availableUpdate,
            serverId = serverId,
            peerCertFingerprint = peerFp,
            discoveryKey = discoveryKey,
            guestVlcOnly = guestVlcOnly,
            supportsRepeatMode = supportsRepeatMode
        )
    }

    fun parseDisplayBrightnessState(body: String): DisplayBrightnessState {
        val json = JSONObject(body)
        val supported = json.optBoolean("supported", true)
        val brightness = json.optInt("brightness", 80).coerceIn(0, 100)
        val errorMsg = if (json.has("error")) json.optString("error") else null

        val monitorsArray = json.optJSONArray("monitors")
        val monitorsList = buildList {
            if (monitorsArray != null) {
                for (i in 0 until monitorsArray.length()) {
                    val mObj = monitorsArray.getJSONObject(i)
                    add(
                        DisplayMonitor(
                            id = mObj.optString("id", i.toString()),
                            name = mObj.optString("name", "Display ${i + 1}"),
                            brightness = mObj.optInt("brightness", brightness).coerceIn(0, 100)
                        )
                    )
                }
            }
        }

        return DisplayBrightnessState(
            isSupported = supported,
            currentBrightness = brightness,
            selectedMonitorId = null,
            monitors = monitorsList,
            unsupportedReason = if (!supported) {
                errorMsg ?: "Hardware brightness control is unsupported on this PC's display."
            } else null
        )
    }

    fun parsePairResult(body: String, fallbackDeviceId: String, fallbackDeviceName: String): PairResult {
        val json = JSONObject(body.ifBlank { "{}" })
        return PairResult(
            isSuccess = true,
            deviceId = json.optString("device_id", fallbackDeviceId),
            deviceName = json.optString("device_name", fallbackDeviceName),
            role = json.optString("role", "guest"),
            token = json.optString("token", ""),
            serverId = json.optString("server_id", "").trim(),
            discoveryKey = json.optString("discovery_key", "").trim()
        )
    }

    fun parseClientsList(body: String): List<ConnectedClient> {
        val json = JSONObject(body)
        val arr = json.optJSONArray("clients") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                add(
                    ConnectedClient(
                        deviceId = item.optString("device_id"),
                        name = item.optString("name"),
                        role = item.optString("role", "guest"),
                        lastSeen = item.optLong("last_seen", 0L),
                        ip = item.optString("last_ip", ""),
                        isActive = item.optBoolean("is_active", false)
                    )
                )
            }
        }
    }

    fun parseSystemBroadcastEvent(rawData: String): SystemBroadcastEvent {
        val json = JSONObject(rawData)
        val eventType = json.optString("event", "")
        val dataObj = json.optJSONObject("data")
        val endActionObj = when {
            eventType == "vlc_end_action" -> dataObj
            dataObj?.has("vlc_end_action") == true -> dataObj.optJSONObject("vlc_end_action")
            else -> null
        }
        val scheduledPowerObj = dataObj?.optJSONObject("scheduled_power")
        val parsedPowerAction = dataObj?.optString("action")?.takeIf { it.isNotBlank() }
            ?: scheduledPowerObj?.optString("action")?.takeIf { it.isNotBlank() }
        val parsedPowerDelay = when {
            dataObj?.has("delay") == true -> dataObj.optInt("delay")
            scheduledPowerObj?.has("seconds_remaining") == true -> scheduledPowerObj.optInt("seconds_remaining")
            else -> null
        }
        return SystemBroadcastEvent(
            version = json.optLong("version", 0L),
            event = eventType,
            volume = if (dataObj?.has("volume") == true) dataObj.optInt("volume") else null,
            muted = if (dataObj?.has("muted") == true) dataObj.optBoolean("muted") else null,
            brightness = if (dataObj?.has("brightness") == true) dataObj.optInt("brightness") else null,
            powerAction = parsedPowerAction,
            powerDelaySeconds = parsedPowerDelay,
            vlcEndAction = endActionObj?.let { VlcJsonParser.parseEndActionState(it) },
            sourceDeviceId = json.optString("source_device_id", ""),
            targetDeviceId = dataObj?.optString("device_id")?.takeIf { it.isNotBlank() },
            guestVlcOnly = if (dataObj?.has("guest_vlc_only") == true) dataObj.optBoolean("guest_vlc_only") else null,
            targetRole = dataObj?.optString("role")?.takeIf { it.isNotBlank() }
        )
    }

    fun parseCompanionUpdateCheckResult(body: String): CompanionUpdateCheckResult {
        val json = try {
            JSONObject(body.ifBlank { "{}" })
        } catch (_: Exception) {
            JSONObject()
        }
        val status = json.optString("status", "idle").trim().ifBlank { "idle" }
        val currentVersion = json.optString("current_version", "").trim().takeIf { it.isNotEmpty() }
        val error = json.optString("error", "").trim().takeIf { it.isNotEmpty() && !json.isNull("error") }
        val availableUpdate = parseCompanionUpdateInfo(json.optJSONObject("update_available"))
        return CompanionUpdateCheckResult(
            status = status,
            currentVersion = currentVersion,
            availableUpdate = availableUpdate,
            error = error
        )
    }

    fun parseCompanionUpdateInfo(upd: JSONObject?): CompanionUpdateInfo? {
        if (upd == null) return null
        val ver = upd.optString("version", "").trim()
        if (ver.isEmpty()) return null
        val minBuild = if (upd.has("min_android_version_code") && !upd.isNull("min_android_version_code")) {
            upd.optInt("min_android_version_code", -1).takeIf { it > 0 }
        } else null
        val rawUrl = upd.optString("android_url", "")
            .ifBlank { upd.optString("url", "") }
            .trim()
        val resolvedUrl = satti.ibraheem.util.ReleaseUrlResolver.resolveApkDownloadUrl(
            rawUrl = rawUrl,
            versionName = ver,
            allowHttp = true,
            fallbackToDefaultWhenBlank = false
        ).orEmpty()
        return CompanionUpdateInfo(
            version = ver,
            channel = upd.optString("channel", "stable").ifBlank { "stable" },
            publishedAt = upd.optString("published_at", ""),
            releaseNotes = upd.optString("release_notes", ""),
            minAndroidVersionCode = minBuild,
            url = resolvedUrl
        )
    }

    fun parseScheduledPowerAction(raw: String?): PowerAction? {
        return when (raw?.trim()?.lowercase()) {
            "shutdown" -> PowerAction.SHUTDOWN
            "restart" -> PowerAction.RESTART
            else -> null
        }
    }

    fun formatDelayLabel(delaySeconds: Int): String {
        val mins = delaySeconds / 60
        val secs = delaySeconds % 60
        return when {
            mins > 0 && secs == 0 -> "${mins}m"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }
}
