package satti.ibraheem.util

import org.json.JSONArray
import org.json.JSONObject
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object ProfileBackupUtil {

    private const val BACKUP_SCHEMA_VERSION = 1
    internal const val ENCRYPTED_SCHEMA_VERSION = 2
    private const val APP_IDENTIFIER = "Lazy Ass"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val SALT_LEN_BYTES = 16
    private const val IV_LEN_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val MIN_PASSPHRASE_LENGTH = 6
    private val BACKUP_AAD = "lazyass-backup-v2".toByteArray(Charsets.UTF_8)
    private val secureRandom = SecureRandom()

    fun exportToJson(profiles: List<PcProfile>, includeSecrets: Boolean = true): String {
        val root = JSONObject()
        root.put("app", APP_IDENTIFIER)
        root.put("version", BACKUP_SCHEMA_VERSION)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("count", profiles.size)
        if (!includeSecrets) {
            root.put("secretsRedacted", true)
        }

        val array = JSONArray()
        for (p in profiles) {
            val item = JSONObject()
            item.put("name", p.name)
            item.put("host", p.host)
            item.put("agentPort", p.agentPort)
            item.put("vlcPort", p.vlcPort)
            item.put("vlcPassword", if (includeSecrets) p.vlcPassword else "")
            item.put("macAddress", p.macAddress)
            item.put("isWolEnabled", p.isWolEnabled)
            item.put("osType", p.osType.name)
            item.put("isDefault", p.isDefault)
            item.put("authToken", if (includeSecrets) p.authToken else "")
            item.put("useHttps", p.useHttps)
            item.put("role", p.role)
            item.put("subnetPrefixLength", p.subnetPrefixLength.coerceIn(1, 32))
            if (p.serverId.isNotBlank()) {
                item.put("serverId", p.serverId)
            }
            if (includeSecrets && p.discoveryKey.isNotBlank()) {
                item.put("discoveryKey", p.discoveryKey)
            }
            array.put(item)
        }
        root.put("profiles", array)
        return root.toString(2)
    }

    fun exportEncrypted(profiles: List<PcProfile>, passphrase: String): Result<String> {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) {
            return Result.failure(
                IllegalArgumentException("Backup passphrase must be at least $MIN_PASSPHRASE_LENGTH characters")
            )
        }
        return try {
            val plaintextJson = exportToJson(profiles, includeSecrets = true)
            val salt = ByteArray(SALT_LEN_BYTES).also { secureRandom.nextBytes(it) }
            val iv = ByteArray(IV_LEN_BYTES).also { secureRandom.nextBytes(it) }
            val key = deriveAesKey(passphrase, salt, PBKDF2_ITERATIONS)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(BACKUP_AAD)
            val ciphertext = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))

            val envelope = JSONObject().apply {
                put("app", APP_IDENTIFIER)
                put("version", ENCRYPTED_SCHEMA_VERSION)
                put("encrypted", true)
                put("exportedAt", System.currentTimeMillis())
                put("count", profiles.size)
                put("kdf", PBKDF2_ALGORITHM)
                put("iterations", PBKDF2_ITERATIONS)
                put("salt", CryptoUtil.base64Encode(salt))
                put("iv", CryptoUtil.base64Encode(iv))
                put("ciphertext", CryptoUtil.base64Encode(ciphertext))
            }
            Result.success(envelope.toString(2))
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Failed to encrypt backup: ${e.localizedMessage ?: "Cipher error"}"))
        }
    }

    fun isEncryptedBackup(jsonString: String): Boolean {
        val trimmed = jsonString.trim()
        if (!trimmed.startsWith("{")) return false
        return try {
            val obj = JSONObject(trimmed)
            obj.optBoolean("encrypted", false) ||
                (obj.optInt("version", 1) >= ENCRYPTED_SCHEMA_VERSION && obj.optString("ciphertext", "").isNotBlank())
        } catch (_: Exception) {
            false
        }
    }

    fun parseFromJson(jsonString: String, passphrase: String? = null): Result<List<PcProfile>> {
        val trimmed = jsonString.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Backup content is empty"))
        }

        return try {
            val array: JSONArray = if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                val encryptedEnvelope = obj.optBoolean("encrypted", false) ||
                    (obj.optInt("version", 1) >= ENCRYPTED_SCHEMA_VERSION && obj.optString("ciphertext", "").isNotBlank())
                if (encryptedEnvelope) {
                    if (passphrase.isNullOrEmpty()) {
                        return Result.failure(
                            IllegalArgumentException("This backup is encrypted. Enter the backup passphrase to decrypt.")
                        )
                    }
                    val decryptedInner = decryptEnvelope(obj, passphrase)
                    return parseFromJson(decryptedInner, passphrase = null)
                }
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
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Failed to parse JSON backup: ${e.localizedMessage ?: "Syntax error"}"))
        }
    }

    private fun decryptEnvelope(obj: JSONObject, passphrase: String): String {
        val iterations = obj.optInt("iterations", PBKDF2_ITERATIONS).coerceIn(10_000, 1_000_000)
        val salt = CryptoUtil.base64Decode(obj.optString("salt", ""))
        val iv = CryptoUtil.base64Decode(obj.optString("iv", ""))
        val ciphertext = CryptoUtil.base64Decode(obj.optString("ciphertext", ""))
        if (salt.isEmpty() || iv.size != IV_LEN_BYTES || ciphertext.size < 16) {
            throw IllegalArgumentException("Encrypted backup envelope is incomplete or corrupted.")
        }
        return try {
            val key = deriveAesKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(BACKUP_AAD)
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            throw IllegalArgumentException("Incorrect passphrase or corrupted encrypted backup.")
        }
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val keyBytes = try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return SecretKeySpec(keyBytes, "AES")
    }
}
