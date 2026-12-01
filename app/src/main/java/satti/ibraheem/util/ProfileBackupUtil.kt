package satti.ibraheem.util

import org.json.JSONArray
import org.json.JSONObject
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile

object ProfileBackupUtil {

    private const val BACKUP_SCHEMA_VERSION = 1
    private const val APP_IDENTIFIER = "Lazy Ass"

    fun exportToJson(profiles: List<PcProfile>): String {
        val root = JSONObject()
        root.put("app", APP_IDENTIFIER)
        root.put("version", BACKUP_SCHEMA_VERSION)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("count", profiles.size)

        val array = JSONArray()
        for (p in profiles) {
            val item = JSONObject()
            item.put("name", p.name)
            item.put("host", p.host)
            item.put("agentPort", p.agentPort)
            item.put("vlcPort", p.vlcPort)
            item.put("vlcPassword", p.vlcPassword)
            item.put("macAddress", p.macAddress)
            item.put("isWolEnabled", p.isWolEnabled)
            item.put("osType", p.osType.name)
            item.put("isDefault", p.isDefault)
            item.put("authToken", p.authToken)
            item.put("useHttps", p.useHttps)
            item.put("role", p.role)
            item.put("subnetPrefixLength", p.subnetPrefixLength.coerceIn(1, 32))
            if (p.serverId.isNotBlank()) {
                item.put("serverId", p.serverId)
            }
            if (p.discoveryKey.isNotBlank()) {
                item.put("discoveryKey", p.discoveryKey)
            }
            array.put(item)
        }
        root.put("profiles", array)
        return root.toString(2)
    }

    fun parseFromJson(jsonString: String): Result<List<PcProfile>> {
        val trimmed = jsonString.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Backup content is empty"))
        }

        return try {
            val array: JSONArray = if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                if (obj.has("profiles")) {
                    obj.getJSONArray("profiles")
                } else {
                    return Result.failure(IllegalArgumentException("Invalid backup: Missing 'profiles' array"))
                }
            } else if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                return Result.failure(IllegalArgumentException("Invalid JSON format"))
            }

            if (array.length() == 0) {
                return Result.failure(IllegalArgumentException("No PC profiles found in backup"))
            }

            val list = mutableListOf<PcProfile>()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val name = item.optString("name", "").trim()
                val host = item.optString("host", "").trim()

                if (name.isEmpty() || host.isEmpty()) {
                    continue
                }

                val osName = item.optString("osType", OsType.WINDOWS.name)
                val osType = try {
                    OsType.valueOf(osName.uppercase())
                } catch (_: Exception) {
                    OsType.WINDOWS
                }

                val rawPrefix = item.optInt("subnetPrefixLength", 24)
                val prefix = if (rawPrefix in 1..32) rawPrefix else 24

                list.add(
                    PcProfile(
                        id = 0,
                        name = name,
                        host = host,
                        agentPort = item.optInt("agentPort", 5000).coerceIn(1, 65535),
                        vlcPort = item.optInt("vlcPort", 8080).coerceIn(1, 65535),
                        vlcPassword = item.optString("vlcPassword", ""),
                        macAddress = item.optString("macAddress", ""),
                        isWolEnabled = item.optBoolean("isWolEnabled", true),
                        osType = osType,
                        isDefault = item.optBoolean("isDefault", false),
                        authToken = item.optString("authToken", ""),
                        useHttps = item.optBoolean("useHttps", true),
                        role = item.optString("role", "admin"),
                        subnetPrefixLength = prefix,
                        serverId = item.optString("serverId", item.optString("server_id", "")).trim(),
                        discoveryKey = item.optString("discoveryKey", item.optString("discovery_key", "")).trim()
                    )
                )
            }

            if (list.isEmpty()) {
                Result.failure(IllegalArgumentException("No valid profiles with name and IP host could be extracted"))
            } else {
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Failed to parse JSON backup: ${e.localizedMessage ?: "Syntax error"}"))
        }
    }
}
