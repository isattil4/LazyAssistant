package satti.ibraheem.network

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Arrays
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Trust-On-First-Use (TOFU) certificate fingerprint store for self-signed LAN companion servers.
 * Pins each host's SHA-256 leaf certificate digest on first verified connection and rejects
 * unexpected certificate swaps unless explicitly cleared (e.g., via fresh QR scan or user action).
 */
object TofuCertStore {
    private const val PREFS_NAME = "lazyass_tofu_certs"
    private const val SERVER_PIN_PREFIX = "server_id:"
    private const val CERT_CACHE_MAX_ENTRIES = 16
    private val memoryPins = ConcurrentHashMap<String, String>()
    private val serverPins = ConcurrentHashMap<String, String>()

    private class CertBytesKey(val bytes: ByteArray) {
        private val cachedHash: Int = Arrays.hashCode(bytes)
        override fun hashCode(): Int = cachedHash
        override fun equals(other: Any?): Boolean =
            this === other || (other is CertBytesKey && Arrays.equals(bytes, other.bytes))
    }

    private val certFingerprintCache: MutableMap<CertBytesKey, String> = Collections.synchronizedMap(
        object : LinkedHashMap<CertBytesKey, String>(CERT_CACHE_MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CertBytesKey, String>?): Boolean =
                size > CERT_CACHE_MAX_ENTRIES
        }
    )

    private val sha256ThreadLocal = ThreadLocal.withInitial {
        MessageDigest.getInstance("SHA-256")
    }

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var boundAppContextRef: WeakReference<Context>? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext ?: context
        if (prefs == null || boundAppContextRef?.get() !== appCtx) {
            synchronized(this) {
                if (prefs == null || boundAppContextRef?.get() !== appCtx) {
                    val p = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    if (boundAppContextRef != null) {
                        memoryPins.clear()
                        serverPins.clear()
                        certFingerprintCache.clear()
                    }
                    p.all.forEach { (key, fp) ->
                        if (fp is String && fp.isNotBlank()) {
                            if (key.startsWith(SERVER_PIN_PREFIX)) {
                                val sid = key.removePrefix(SERVER_PIN_PREFIX)
                                if (sid.isNotBlank()) {
                                    serverPins[sid] = fp
                                }
                            } else {
                                memoryPins[key] = fp
                            }
                        }
                    }
                    prefs = p
                    boundAppContextRef = WeakReference(appCtx)
                }
            }
        }
    }

    fun sha256Fingerprint(cert: X509Certificate): String {
        val encoded = cert.encoded
        val key = CertBytesKey(encoded)
        return certFingerprintCache[key] ?: sha256Hex(encoded).also { certFingerprintCache[key] = it }
    }

    fun getPinnedFingerprint(host: String): String? = memoryPins[host]

    fun getServerFingerprint(serverId: String): String? =
        if (serverId.isBlank()) null else serverPins[serverId]

    fun verifyOrPin(host: String, cert: X509Certificate, knownServerId: String? = null): Boolean {
        val fingerprint = sha256Fingerprint(cert)
        if (!knownServerId.isNullOrBlank()) {
            val pinnedServerFp = serverPins[knownServerId]
            if (pinnedServerFp != null) {
                return pinnedServerFp.equals(fingerprint, ignoreCase = true)
            }
        }
        val existing = memoryPins.putIfAbsent(host, fingerprint)
        return if (existing == null) {
            prefs?.edit { putString(host, fingerprint) }
            true
        } else {
            existing.equals(fingerprint, ignoreCase = true)
        }
    }

    fun recordServerPin(serverId: String, host: String) {
        if (serverId.isBlank() || host.isBlank()) return
        val hostFp = memoryPins[host] ?: return
        recordServerFingerprint(serverId, hostFp)
    }

    fun recordServerFingerprint(serverId: String, fingerprint: String) {
        if (serverId.isBlank() || fingerprint.isBlank()) return
        serverPins[serverId] = fingerprint
        prefs?.edit { putString("$SERVER_PIN_PREFIX$serverId", fingerprint) }
    }

    fun replaceHostPin(host: String, fingerprint: String) {
        if (host.isBlank() || fingerprint.isBlank()) return
        memoryPins[host] = fingerprint
        prefs?.edit { putString(host, fingerprint) }
    }

    fun migratePinForVerifiedServer(
        serverId: String,
        oldHost: String,
        newHost: String,
        presentedCertFingerprint: String? = null
    ) {
        val resolvedFp = presentedCertFingerprint?.takeIf { it.isNotBlank() }
            ?: getServerFingerprint(serverId)
            ?: getPinnedFingerprint(oldHost)
            ?: getPinnedFingerprint(newHost)
            ?: return

        if (newHost.isNotBlank()) {
            replaceHostPin(newHost, resolvedFp)
        }
        if (serverId.isNotBlank()) {
            recordServerFingerprint(serverId, resolvedFp)
        }
    }

    fun clearPin(host: String) {
        if (host.isBlank()) return
        memoryPins.remove(host)
        prefs?.edit { remove(host) }
    }

    fun clearAll() {
        memoryPins.clear()
        serverPins.clear()
        certFingerprintCache.clear()
        prefs?.edit { clear() }
    }

    private val hexChars = "0123456789abcdef".toCharArray()

    private fun sha256Hex(bytes: ByteArray): String {
        val md = sha256ThreadLocal.get() ?: MessageDigest.getInstance("SHA-256")
        val digest = md.digest(bytes)
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }
}

object NetworkClientProvider {

    private val lanTrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            throw java.security.cert.CertificateException("Client certificate authentication is not supported")
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            if (chain.isNullOrEmpty()) {
                throw java.security.cert.CertificateException("Empty server certificate chain")
            }
            chain[0].checkValidity()
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    private val sslContext: SSLContext = try {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(lanTrustManager), SecureRandom())
        }
    } catch (e: Exception) {
        throw IllegalStateException("Failed to initialize TLS SSLContext for LAN companion client", e)
    }

    private val tofuHostnameVerifier = HostnameVerifier { hostname, session ->
        val peerCert = try {
            session.peerCertificates.firstOrNull() as? X509Certificate
        } catch (_: Exception) {
            null
        } ?: return@HostnameVerifier false

        TofuCertStore.verifyOrPin(hostname, peerCert)
    }

    fun init(context: Context) {
        TofuCertStore.init(context)
    }

    fun createProbeClient(
        connectTimeoutMs: Long = 450L,
        readTimeoutMs: Long = 900L,
        expectedServerFingerprint: String? = null,
        allowUnpinned: Boolean = false,
        baseClient: OkHttpClient = sharedClient
    ): OkHttpClient {
        val probeVerifier = HostnameVerifier { _, session ->
            val peerCert = try {
                session.peerCertificates.firstOrNull() as? X509Certificate
            } catch (_: Exception) {
                null
            } ?: return@HostnameVerifier false

            if (expectedServerFingerprint.isNullOrBlank()) {
                allowUnpinned
            } else {
                TofuCertStore.sha256Fingerprint(peerCert)
                    .equals(expectedServerFingerprint, ignoreCase = true)
            }
        }
        return baseClient.newBuilder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .hostnameVerifier(probeVerifier)
            .build()
    }

    val sharedClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        val connectionPool = ConnectionPool(8, 2, TimeUnit.MINUTES)

        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(connectionPool)
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(4500, TimeUnit.MILLISECONDS)
            .writeTimeout(3000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .sslSocketFactory(sslContext.socketFactory, lanTrustManager)
            .hostnameVerifier(tofuHostnameVerifier)
            .build()
    }

    val sharedSseClient: OkHttpClient by lazy {
        val sseDispatcher = Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 8
        }
        val sseConnectionPool = ConnectionPool(4, 1, TimeUnit.MINUTES)

        sharedClient.newBuilder()
            .dispatcher(sseDispatcher)
            .connectionPool(sseConnectionPool)
            .connectTimeout(3000, TimeUnit.MILLISECONDS)
            .readTimeout(28_000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** Standard system-CA-verified HTTPS client for external URLs (never uses LAN TOFU trust). */
    val publicHttpsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8000, TimeUnit.MILLISECONDS)
            .readTimeout(10000, TimeUnit.MILLISECONDS)
            .writeTimeout(5000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
