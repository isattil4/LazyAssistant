package satti.ibraheem.network

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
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
    private val memoryPins = ConcurrentHashMap<String, String>()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    p.all.forEach { (host, fp) ->
                        if (fp is String && fp.isNotBlank()) {
                            memoryPins[host] = fp
                        }
                    }
                    prefs = p
                }
            }
        }
    }

    fun getPinnedFingerprint(host: String): String? = memoryPins[host]

    fun verifyOrPin(host: String, cert: X509Certificate): Boolean {
        val fingerprint = sha256Hex(cert.encoded)
        val existing = memoryPins.putIfAbsent(host, fingerprint)
        return if (existing == null) {
            prefs?.edit { putString(host, fingerprint) }
            true
        } else {
            existing.equals(fingerprint, ignoreCase = true)
        }
    }

    fun clearPin(host: String) {
        if (host.isBlank()) return
        memoryPins.remove(host)
        prefs?.edit { remove(host) }
    }

    fun clearAll() {
        memoryPins.clear()
        prefs?.edit { clear() }
    }

    private val hexChars = "0123456789abcdef".toCharArray()

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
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
    } catch (_: Exception) {
        SSLContext.getDefault()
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
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
