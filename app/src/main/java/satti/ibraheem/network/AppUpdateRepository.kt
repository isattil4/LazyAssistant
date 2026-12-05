package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import satti.ibraheem.BuildConfig
import satti.ibraheem.util.CanonicalManifestJson
import satti.ibraheem.util.Ed25519Verifier
import satti.ibraheem.util.ReleaseUrlResolver
import java.io.IOException

data class AppUpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val channel: String = "stable",
    val publishedAt: String = "",
    val releaseNotes: String = "",
    val url: String = "",
    val sha256: String = ""
)

sealed class AppUpdateCheckResult {
    data class UpdateAvailable(val update: AppUpdateInfo) : AppUpdateCheckResult()
    data class UpToDate(val currentVersionName: String) : AppUpdateCheckResult()
    data class Error(val message: String, val isNetworkError: Boolean) : AppUpdateCheckResult()
}

class AppUpdateRepository(
    private val httpClient: OkHttpClient = NetworkClientProvider.publicHttpsClient,
    private val manifestUrl: String = DEFAULT_MANIFEST_URL,
    private val publicKeyB64: String = DEFAULT_PUBLIC_KEY_B64
) {
    companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://raw.githubusercontent.com/isattil4/LazyAssistant_Updates/main/latest.json"
        const val DEFAULT_PUBLIC_KEY_B64 = "Js1Au2lDjquldU9+N+42EcIvchEEax2cNjuSuUuuHiw="
        const val RELEASES_FALLBACK_URL =
            "https://github.com/isattil4/LazyAssistant_Updates/releases/latest"
        private const val MAX_MANIFEST_BYTES = 512 * 1024

        private val SEMVER_REGEX = Regex(
            """^\s*[vV]?(\d+(?:\.\d+)+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?\s*$"""
        )

        fun isNewerSemver(candidate: String, current: String): Boolean =
            (compareSemver(candidate, current) ?: 0) > 0

        fun compareSemver(candidate: String, current: String): Int? {
            val cand = parseSemver(candidate) ?: return null
            val curr = parseSemver(current) ?: return null
            val maxCore = maxOf(cand.core.size, curr.core.size)
            for (i in 0 until maxCore) {
                val cVal = cand.core.getOrElse(i) { 0 }
                val curVal = curr.core.getOrElse(i) { 0 }
                if (cVal != curVal) {
                    return cVal.compareTo(curVal)
                }
            }
            val candPre = cand.prerelease
            val currPre = curr.prerelease
            if (candPre == null && currPre == null) return 0
            if (candPre == null) return 1
            if (currPre == null) return -1

            val count = maxOf(candPre.size, currPre.size)
            for (i in 0 until count) {
                if (i >= candPre.size) return -1
                if (i >= currPre.size) return 1
                val a = candPre[i]
                val b = currPre[i]
                if (a.isNumeric != b.isNumeric) {
                    return if (a.isNumeric) -1 else 1
                }
                if (a.isNumeric) {
                    if (a.num != b.num) return a.num.compareTo(b.num)
                } else {
                    val cmp = a.text.compareTo(b.text)
                    if (cmp != 0) return cmp
                }
            }
            return 0
        }

        fun isUpdateAvailable(
            candidateVersionCode: Int,
            candidateVersionName: String,
            currentVersionCode: Int,
            currentVersionName: String
        ): Boolean {
            val semverCmp = compareSemver(candidateVersionName, currentVersionName)
            if (semverCmp != null) {
                return when {
                    semverCmp > 0 -> true
                    semverCmp < 0 -> false
                    else -> candidateVersionCode > currentVersionCode
                }
            }
            return candidateVersionCode > currentVersionCode
        }

        internal fun buildFetchUrl(
            manifestUrl: String,
            cacheBustToken: Long = System.currentTimeMillis()
        ): String {
            val parsed = manifestUrl.toHttpUrlOrNull() ?: return manifestUrl
            if (!parsed.host.equals("raw.githubusercontent.com", ignoreCase = true)) {
                return manifestUrl
            }
            return parsed.newBuilder()
                .setQueryParameter("_cb", cacheBustToken.toString())
                .build()
                .toString()
        }

        private data class PrePart(val isNumeric: Boolean, val num: Long, val text: String)
        private data class SemverParts(val core: List<Int>, val prerelease: List<PrePart>?)

        private fun parseSemver(raw: String): SemverParts? {
            val m = SEMVER_REGEX.matchEntire(raw) ?: return null
            val core = m.groupValues[1].split('.').map { segment ->
                segment.toIntOrNull() ?: return null
            }
            val preRaw = m.groupValues[2].trim()
            if (preRaw.isEmpty()) return SemverParts(core, null)
            val parts = preRaw.split('.').map { token ->
                val asNum = token.toLongOrNull()
                if (asNum != null && token.all { it.isDigit() }) {
                    PrePart(true, asNum, token)
                } else {
                    PrePart(false, 0L, token.lowercase())
                }
            }
            return SemverParts(core, parts)
        }
    }

    suspend fun checkForAppUpdate(
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        if (!manifestUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext AppUpdateCheckResult.Error(
                message = "Update feed URL must use HTTPS",
                isNetworkError = false
            )
        }
        val rawBody = try {
            val req = Request.Builder()
                .url(buildFetchUrl(manifestUrl))
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache, no-store, max-age=0")
                .header("Pragma", "no-cache")
                .header("User-Agent", "LazyAssistantAndroid/${BuildConfig.VERSION_NAME}")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext AppUpdateCheckResult.Error(
                        message = "Update feed returned HTTP ${resp.code}",
                        isNetworkError = true
                    )
                }
                val bytes = resp.body?.byteStream()?.use { stream ->
                    val buf = ByteArray(MAX_MANIFEST_BYTES + 1)
                    var total = 0
                    while (total < buf.size) {
                        val read = stream.read(buf, total, buf.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    if (total > MAX_MANIFEST_BYTES) {
                        return@withContext AppUpdateCheckResult.Error(
                            message = "Update manifest exceeded size limit",
                            isNetworkError = false
                        )
                    }
                    buf.copyOf(total)
                } ?: ByteArray(0)
                bytes.toString(Charsets.UTF_8)
            }
        } catch (e: IOException) {
            return@withContext AppUpdateCheckResult.Error(
                message = e.message ?: "Unable to reach update feed",
                isNetworkError = true
            )
        } catch (e: Exception) {
            return@withContext AppUpdateCheckResult.Error(
                message = e.message ?: "Failed to fetch update feed",
                isNetworkError = true
            )
        }

        verifyAndEvaluateManifest(
            rawJson = rawBody,
            currentVersionCode = currentVersionCode,
            currentVersionName = currentVersionName
        )
    }

    internal fun verifyAndEvaluateManifest(
        rawJson: String,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): AppUpdateCheckResult {
        val json = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return AppUpdateCheckResult.Error("Invalid update manifest JSON", isNetworkError = false)
        }

        val sigStr = json.optString("signature", "").ifBlank { json.optString("sig", "") }.trim()
        val pubBytes = Ed25519Verifier.decodeBase64KeyOrSignature(publicKeyB64)
        val sigBytes = Ed25519Verifier.decodeBase64KeyOrSignature(sigStr)
        if (pubBytes == null || pubBytes.size != 32 || sigBytes == null || sigBytes.size != 64) {
            return AppUpdateCheckResult.Error("Update manifest missing valid signature", isNetworkError = false)
        }

        val canonicalBytes = try {
            CanonicalManifestJson.canonicalPayloadBytesExcludingSignature(rawJson)
        } catch (_: Exception) {
            return AppUpdateCheckResult.Error("Malformed manifest payload", isNetworkError = false)
        }

        if (!Ed25519Verifier.verify(pubBytes, sigBytes, canonicalBytes)) {
            return AppUpdateCheckResult.Error("Update manifest signature verification failed", isNetworkError = false)
        }

        val channel = json.optString("channel", "stable").trim().lowercase().ifBlank { "stable" }
        if (channel != "stable") {
            return AppUpdateCheckResult.UpToDate(currentVersionName)
        }

        val artifactsObj = json.optJSONObject("artifacts")
        val androidObj = json.optJSONObject("android")
            ?: artifactsObj?.optJSONObject("android")

        val candidateVerName = listOfNotNull(
            androidObj?.optString("versionName", ""),
            androidObj?.optString("version_name", ""),
            androidObj?.optString("version", ""),
            json.optString("version", ""),
            json.optString("versionName", "")
        ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

        val candidateVerCode = listOfNotNull(
            androidObj?.optInt("versionCode", -1),
            androidObj?.optInt("version_code", -1),
            json.optInt("versionCode", -1),
            json.optInt("version_code", -1)
        ).firstOrNull { it > 0 } ?: -1

        if (candidateVerName.isBlank() && candidateVerCode <= 0) {
            return AppUpdateCheckResult.UpToDate(currentVersionName)
        }

        val releaseNotes = listOfNotNull(
            androidObj?.optString("release_notes", ""),
            androidObj?.optString("releaseNotes", ""),
            json.optString("releaseNotes", ""),
            json.optString("release_notes", "")
        ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

        val publishedAt = json.optString("published_at", "").trim()
        val rawUrl = listOfNotNull(
            androidObj?.optString("url", ""),
            json.optString("android_url", ""),
            json.optString("url", "")
        ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

        val resolvedVersion = candidateVerName.ifBlank { json.optString("version", "").trim() }
        val safeUrl = ReleaseUrlResolver.resolveApkDownloadUrl(
            rawUrl = rawUrl,
            versionName = resolvedVersion,
            allowHttp = false,
            fallbackToDefaultWhenBlank = true
        ) ?: if (resolvedVersion.isNotBlank()) {
            ReleaseUrlResolver.buildDefaultApkUrl(resolvedVersion)
        } else {
            RELEASES_FALLBACK_URL
        }
        val sha256 = androidObj?.optString("sha256", "")?.trim()?.lowercase().orEmpty()

        if (!isUpdateAvailable(candidateVerCode, candidateVerName, currentVersionCode, currentVersionName)) {
            return AppUpdateCheckResult.UpToDate(currentVersionName)
        }

        return AppUpdateCheckResult.UpdateAvailable(
            AppUpdateInfo(
                versionName = candidateVerName.ifBlank { "v$candidateVerCode" },
                versionCode = if (candidateVerCode > 0) candidateVerCode else currentVersionCode + 1,
                channel = channel,
                publishedAt = publishedAt,
                releaseNotes = releaseNotes,
                url = safeUrl,
                sha256 = sha256
            )
        )
    }
}
