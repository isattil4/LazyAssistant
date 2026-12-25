package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import satti.ibraheem.model.PcProfile
import satti.ibraheem.util.CryptoUtil
import javax.net.ssl.SSLPeerUnverifiedException

internal object CompanionHttpHelper {

    val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    @Volatile
    var defaultDeviceId: String = ""
        private set

    @Volatile
    var defaultDeviceName: String = ""
        private set

    fun setDefaultDeviceIdentity(id: String, name: String) {
        if (id.isNotBlank()) defaultDeviceId = id
        if (name.isNotBlank()) defaultDeviceName = name
    }

    fun clearDefaultDeviceIdentity() {
        defaultDeviceId = ""
        defaultDeviceName = ""
    }

    fun buildBaseUrl(host: String, port: Int, useHttps: Boolean = true): String {
        val scheme = if (useHttps) "https" else "http"
        return "$scheme://$host:$port"
    }

    fun buildUrlWithQuery(
        host: String,
        port: Int,
        useHttps: Boolean,
        path: String,
        queryParams: Map<String, String> = emptyMap()
    ): HttpUrl? {
        val base = buildBaseUrl(host, port, useHttps) + path
        val parsed = base.toHttpUrlOrNull() ?: return null
        if (queryParams.isEmpty()) return parsed
        return parsed.newBuilder().apply {
            queryParams.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
    }

    fun applySecurityHeaders(
        builder: Request.Builder,
        method: String,
        path: String,
        bodyString: String = "",
        authToken: String = "",
        deviceId: String = "",
        deviceName: String = ""
    ) {
        val timestamp = System.currentTimeMillis()
        val nonce = CryptoUtil.generateRequestNonce()
        builder.header("X-LazyAssistant-Timestamp", timestamp.toString())
        builder.header("X-LazyAssistant-Nonce", nonce)

        val resolvedDeviceId = deviceId.ifBlank { defaultDeviceId }
        val resolvedDeviceName = deviceName.ifBlank { defaultDeviceName }
        if (resolvedDeviceId.isNotBlank()) {
            builder.header("X-Device-Id", resolvedDeviceId)
        }
        if (resolvedDeviceName.isNotBlank()) {
            builder.header("X-Device-Name", resolvedDeviceName)
        }

        if (authToken.isNotBlank()) {
            builder.header("Authorization", "Bearer $authToken")
            builder.header("X-LazyAssistant-Token", authToken)
            val signaturePayload =
                CryptoUtil.buildSignaturePayload(timestamp, nonce, method, path, bodyString)
            val signature = CryptoUtil.computeHmacSha256(signaturePayload, authToken)
            builder.header("X-LazyAssistant-Signature", signature)
        }
    }

    fun applyProfileHeaders(
        builder: Request.Builder,
        profile: PcProfile,
        method: String,
        path: String,
        bodyString: String = "",
        deviceId: String = "",
        deviceName: String = ""
    ) {
        applySecurityHeaders(
            builder = builder,
            method = method,
            path = path,
            bodyString = bodyString,
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        )
    }

    fun extractErrorMessage(
        response: Response,
        badGatewayMessage: String = "Upstream service unavailable"
    ): String = extractErrorDetails(response, badGatewayMessage).first

    private const val MAX_ERROR_BODY_BYTES = 65_536L

    fun extractErrorDetails(
        response: Response,
        badGatewayMessage: String = "Upstream service unavailable"
    ): Pair<String, String?> {
        val rawBody = try {
            response.body?.source()?.let { src ->
                src.request(MAX_ERROR_BODY_BYTES)
                val bytesToRead = minOf(src.buffer.size, MAX_ERROR_BODY_BYTES)
                if (bytesToRead > 0L) src.readUtf8(bytesToRead) else ""
            }
        } catch (_: Exception) {
            null
        }
        if (!rawBody.isNullOrBlank()) {
            try {
                val json = JSONObject(rawBody)
                val err = json.optString("error", "")
                if (err.isNotBlank()) return err to rawBody
                val msg = json.optString("message", "")
                if (msg.isNotBlank()) return msg to rawBody
            } catch (_: Exception) {
                return rawBody.take(150) to rawBody
            }
        }
        val fallback = when (response.code) {
            401 -> "Unauthorized: Server requires a valid authentication token or Admin code"
            403 -> "Forbidden: Server rejected request (invalid signature or Admin role required)"
            502 -> badGatewayMessage
            else -> "HTTP ${response.code}"
        }
        return fallback to rawBody
    }

    fun formatConnectionException(e: Exception, host: String): String {
        return if (e is SSLPeerUnverifiedException) {
            "TLS certificate changed for $host. Re-scan the PC QR code to verify & re-trust."
        } else {
            e.localizedMessage ?: "Connection error"
        }
    }

    class HttpResponseException(
        val code: Int,
        override val message: String,
        val rawBody: String? = null
    ) : Exception(message)

    class ConnectionRequestException(
        override val message: String,
        override val cause: Throwable? = null
    ) : Exception(message, cause)

    fun <T> executeRequest(
        client: OkHttpClient,
        host: String,
        port: Int,
        useHttps: Boolean,
        method: String,
        path: String,
        queryParams: Map<String, String> = emptyMap(),
        jsonBody: String? = null,
        authToken: String = "",
        deviceId: String = "",
        deviceName: String = "",
        badGatewayMessage: String = "Upstream service unavailable",
        onSuccess: (Response, Long) -> T
    ): Result<T> {
        val url = buildUrlWithQuery(host, port, useHttps, path, queryParams)
            ?: return Result.failure(IllegalArgumentException("Invalid host or URL"))
        val reqBuilder = Request.Builder().url(url)
        val bodyStr = jsonBody.orEmpty()
        val normalizedMethod = method.uppercase(java.util.Locale.US)
        if (normalizedMethod != "GET" && normalizedMethod != "HEAD") {
            val requestBody = when {
                jsonBody != null -> bodyStr.toRequestBody(JSON_MEDIA_TYPE)
                normalizedMethod == "DELETE" -> null
                else -> "".toRequestBody(JSON_MEDIA_TYPE)
            }
            reqBuilder.method(normalizedMethod, requestBody)
        } else if (jsonBody != null) {
            reqBuilder.method(normalizedMethod, bodyStr.toRequestBody(JSON_MEDIA_TYPE))
        }

        val canonicalPath = CryptoUtil.canonicalPathWithQuery(path, queryParams)
        applySecurityHeaders(
            builder = reqBuilder,
            method = method,
            path = canonicalPath,
            bodyString = bodyStr,
            authToken = authToken,
            deviceId = deviceId,
            deviceName = deviceName
        )

        val start = System.currentTimeMillis()
        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (response.isSuccessful) {
                    Result.success(onSuccess(response, elapsed))
                } else {
                    val (errMsg, rawBody) = extractErrorDetails(response, badGatewayMessage)
                    Result.failure(
                        HttpResponseException(
                            code = response.code,
                            message = errMsg,
                            rawBody = rawBody
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Result.failure(
                ConnectionRequestException(
                    message = formatConnectionException(e, host),
                    cause = e
                )
            )
        }
    }

    fun <T> executeGet(
        client: OkHttpClient,
        host: String,
        port: Int,
        useHttps: Boolean,
        path: String,
        queryParams: Map<String, String> = emptyMap(),
        authToken: String = "",
        deviceId: String = "",
        deviceName: String = "",
        badGatewayMessage: String = "Upstream service unavailable",
        onSuccess: (Response, Long) -> T
    ): Result<T> = executeRequest(
        client = client,
        host = host,
        port = port,
        useHttps = useHttps,
        method = "GET",
        path = path,
        queryParams = queryParams,
        jsonBody = null,
        authToken = authToken,
        deviceId = deviceId,
        deviceName = deviceName,
        badGatewayMessage = badGatewayMessage,
        onSuccess = onSuccess
    )

    fun <T> executePost(
        client: OkHttpClient,
        host: String,
        port: Int,
        useHttps: Boolean,
        path: String,
        jsonBody: String,
        authToken: String = "",
        deviceId: String = "",
        deviceName: String = "",
        onSuccess: (Response) -> T
    ): Result<T> = executeRequest(
        client = client,
        host = host,
        port = port,
        useHttps = useHttps,
        method = "POST",
        path = path,
        jsonBody = jsonBody,
        authToken = authToken,
        deviceId = deviceId,
        deviceName = deviceName,
        onSuccess = { resp, _ -> onSuccess(resp) }
    )

    fun <T> executeGetForProfile(
        client: OkHttpClient,
        profile: PcProfile,
        path: String,
        queryParams: Map<String, String> = emptyMap(),
        deviceId: String = "",
        deviceName: String = "",
        badGatewayMessage: String = "Upstream service unavailable",
        onSuccess: (Response, Long) -> T
    ): Result<T> = executeGet(
        client = client,
        host = profile.host,
        port = profile.agentPort,
        useHttps = profile.useHttps,
        path = path,
        queryParams = queryParams,
        authToken = profile.authToken,
        deviceId = deviceId,
        deviceName = deviceName,
        badGatewayMessage = badGatewayMessage,
        onSuccess = onSuccess
    )

    fun <T> executePostForProfile(
        client: OkHttpClient,
        profile: PcProfile,
        path: String,
        jsonBody: String,
        deviceId: String = "",
        deviceName: String = "",
        onSuccess: (Response) -> T
    ): Result<T> = executePost(
        client = client,
        host = profile.host,
        port = profile.agentPort,
        useHttps = profile.useHttps,
        path = path,
        jsonBody = jsonBody,
        authToken = profile.authToken,
        deviceId = deviceId,
        deviceName = deviceName,
        onSuccess = onSuccess
    )

    suspend fun <T> executeProfileGet(
        client: OkHttpClient,
        profile: PcProfile,
        path: String,
        queryParams: Map<String, String> = emptyMap(),
        deviceId: String = "",
        deviceName: String = "",
        badGatewayMessage: String = "Upstream service unavailable",
        onSuccess: (Response, Long) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        executeGetForProfile(
            client = client,
            profile = profile,
            path = path,
            queryParams = queryParams,
            deviceId = deviceId,
            deviceName = deviceName,
            badGatewayMessage = badGatewayMessage,
            onSuccess = onSuccess
        )
    }

    suspend fun <T> executeProfilePost(
        client: OkHttpClient,
        profile: PcProfile,
        path: String,
        jsonBody: String,
        deviceId: String = "",
        deviceName: String = "",
        onSuccess: (Response) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        executePostForProfile(
            client = client,
            profile = profile,
            path = path,
            jsonBody = jsonBody,
            deviceId = deviceId,
            deviceName = deviceName,
            onSuccess = onSuccess
        )
    }

    fun <T> streamSse(
        sseClient: OkHttpClient,
        profile: PcProfile,
        path: String,
        deviceId: String = "",
        deviceName: String = "",
        parseData: (String) -> T?,
        onFailure: ((String) -> T?)? = null
    ): Flow<T> = flow {
        val url = buildUrlWithQuery(profile.host, profile.agentPort, profile.useHttps, path)
        if (url == null) {
            onFailure?.invoke("Invalid host or URL")?.let { emit(it) }
            return@flow
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")

        applyProfileHeaders(
            builder = reqBuilder,
            profile = profile,
            method = "GET",
            path = path,
            deviceId = deviceId,
            deviceName = deviceName
        )

        val call = sseClient.newCall(reqBuilder.build())
        val cancelHandle: DisposableHandle? = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }

        val response = try {
            call.execute()
        } catch (e: Exception) {
            cancelHandle?.dispose()
            if (currentCoroutineContext().isActive) {
                onFailure?.invoke(formatConnectionException(e, profile.host))?.let { emit(it) }
            }
            return@flow
        }

        try {
            if (!response.isSuccessful) {
                val err = extractErrorMessage(response, "VLC Player is not running on PC")
                onFailure?.invoke(err)?.let { emit(it) }
                return@flow
            }
            val source = response.body?.source() ?: run {
                onFailure?.invoke("SSE response body missing")?.let { emit(it) }
                return@flow
            }
            while (currentCoroutineContext().isActive) {
                val line = try {
                    source.readUtf8Line()
                } catch (e: Exception) {
                    if (currentCoroutineContext().isActive) {
                        onFailure?.invoke(formatConnectionException(e, profile.host))?.let { emit(it) }
                    }
                    break
                }
                if (line == null) {
                    if (currentCoroutineContext().isActive) {
                        onFailure?.invoke("Stream closed by ${profile.host}")?.let { emit(it) }
                    }
                    break
                }
                if (line.startsWith("data:")) {
                    val rawData = line.removePrefix("data:").trim()
                    if (rawData.isNotBlank()) {
                        val parsed = try {
                            parseData(rawData)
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
            cancelHandle?.dispose()
            try {
                response.close()
            } catch (_: Exception) {
            }
        }
    }.flowOn(Dispatchers.IO)
}
