package satti.ibraheem.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.network.NetworkClientProvider
import java.math.BigInteger
import java.security.Principal
import java.security.PublicKey
import java.security.cert.Certificate
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSessionContext
import javax.security.auth.x500.X500Principal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkRefactorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TofuCertStore.init(context)
        TofuCertStore.clearAll()
    }

    @After
    fun tearDown() {
        TofuCertStore.clearAll()
    }

    @Test
    fun tofuCertStore_pinsFirstCert_rejectsSwappedCert_andAllowsAfterClearPin() {
        val host = "192.168.1.42"
        val certA = FakeX509Certificate("server-cert-alpha".toByteArray())
        val certB = FakeX509Certificate("rogue-cert-bravo".toByteArray())

        // First connection pins certA
        assertTrue(TofuCertStore.verifyOrPin(host, certA))
        val pinned = TofuCertStore.getPinnedFingerprint(host)
        assertNotNull(pinned)
        assertEquals(64, pinned!!.length)

        // Repeat connection with identical cert succeeds
        assertTrue(TofuCertStore.verifyOrPin(host, certA))

        // Swapped cert on same host must be rejected
        assertFalse(TofuCertStore.verifyOrPin(host, certB))

        // Clearing pin (e.g. via QR rescan or manual re-trust) allows trusting the new cert
        TofuCertStore.clearPin(host)
        assertNull(TofuCertStore.getPinnedFingerprint(host))
        assertTrue(TofuCertStore.verifyOrPin(host, certB))
    }

    @Test
    fun tofuCertStore_serverPinPersistence_andSafeMigrationForMovedHost() {
        val oldHost = "192.168.1.42"
        val newHost = "10.0.0.88"
        val serverId = "srv-uuid-123456"
        val certServer = FakeX509Certificate("server-cert-persistent".toByteArray())
        val rogueCert = FakeX509Certificate("rogue-cert-moved".toByteArray())
        val expectedFp = TofuCertStore.sha256Fingerprint(certServer)

        assertTrue(TofuCertStore.verifyOrPin(oldHost, certServer))
        TofuCertStore.recordServerPin(serverId, oldHost)
        assertEquals(expectedFp, TofuCertStore.getServerFingerprint(serverId))

        // Simulate verified PC moving to a new IP with the same server_id and certificate
        TofuCertStore.migratePinForVerifiedServer(
            serverId = serverId,
            oldHost = oldHost,
            newHost = newHost,
            presentedCertFingerprint = expectedFp
        )

        assertEquals(expectedFp, TofuCertStore.getPinnedFingerprint(newHost))
        assertEquals(expectedFp, TofuCertStore.getServerFingerprint(serverId))
        // Strict verifyOrPin on newHost accepts the real cert and rejects a rogue cert
        assertTrue(TofuCertStore.verifyOrPin(newHost, certServer))
        assertFalse(TofuCertStore.verifyOrPin(newHost, rogueCert))

        // Force reload from SharedPreferences by testing stored server_id key remains distinct from host pin
        val prefs = context.getSharedPreferences("lazyass_tofu_certs", Context.MODE_PRIVATE)
        assertEquals(expectedFp, prefs.getString("server_id:$serverId", null))
        assertEquals(expectedFp, prefs.getString(newHost, null))
    }

    @Test
    fun companionHttpHelper_buildUrlWithQuery_urlEncodesSpecialCharacters() {
        val url = CompanionHttpHelper.buildUrlWithQuery(
            host = "192.168.1.10",
            port = 8080,
            useHttps = true,
            path = "/vlc/status.json",
            queryParams = linkedMapOf(
                "command" to "seek",
                "val" to "+15s",
                "filter" to "a&b=c hello"
            )
        )

        assertNotNull(url)
        val built = url!!
        assertEquals("https", built.scheme)
        assertEquals("seek", built.queryParameter("command"))
        assertEquals("+15s", built.queryParameter("val"))
        assertEquals("a&b=c hello", built.queryParameter("filter"))
        assertTrue(built.toString().contains("%2B15s"))
        assertTrue(built.toString().contains("a%26b%3Dc"))
    }

    @Test
    fun createProbeClient_enforcesPinnedServerFingerprintByDefault() {
        val certReal = FakeX509Certificate("server-cert-pinned".toByteArray())
        val certWrong = FakeX509Certificate("rogue-cert".toByteArray())
        val expectedFp = TofuCertStore.sha256Fingerprint(certReal)

        val unpinnedRejected = NetworkClientProvider.createProbeClient(expectedServerFingerprint = null)
        assertFalse(unpinnedRejected.hostnameVerifier.verify("10.0.0.5", FakeSslSession(certReal)))

        val blankRejected = NetworkClientProvider.createProbeClient(expectedServerFingerprint = "   ")
        assertFalse(blankRejected.hostnameVerifier.verify("10.0.0.5", FakeSslSession(certReal)))

        val pinnedClient = NetworkClientProvider.createProbeClient(expectedServerFingerprint = expectedFp)
        assertTrue(pinnedClient.hostnameVerifier.verify("10.0.0.5", FakeSslSession(certReal)))
        assertTrue(
            NetworkClientProvider.createProbeClient(
                expectedServerFingerprint = expectedFp.uppercase()
            ).hostnameVerifier.verify("10.0.0.5", FakeSslSession(certReal))
        )
        assertFalse(pinnedClient.hostnameVerifier.verify("10.0.0.5", FakeSslSession(certWrong)))

        val explicitUnpinned = NetworkClientProvider.createProbeClient(
            expectedServerFingerprint = null,
            allowUnpinned = true
        )
        assertTrue(explicitUnpinned.hostnameVerifier.verify("10.0.0.5", FakeSslSession(certReal)))
    }

    private class FakeSslSession(private val cert: X509Certificate) : SSLSession {
        override fun getPeerCertificates(): Array<Certificate> = arrayOf(cert)
        override fun getId(): ByteArray = byteArrayOf()
        override fun getSessionContext(): SSLSessionContext? = null
        override fun getCreationTime(): Long = 0L
        override fun getLastAccessedTime(): Long = 0L
        override fun invalidate() {}
        override fun isValid(): Boolean = true
        override fun putValue(name: String?, value: Any?) {}
        override fun getValue(name: String?): Any? = null
        override fun removeValue(name: String?) {}
        override fun getValueNames(): Array<String> = emptyArray()
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getPeerCertificateChain(): Array<javax.security.cert.X509Certificate> = emptyArray()
        override fun getPeerPrincipal(): Principal = cert.subjectX500Principal
        override fun getLocalPrincipal(): Principal? = null
        override fun getCipherSuite(): String = "TLS_AES_256_GCM_SHA384"
        override fun getProtocol(): String = "TLSv1.3"
        override fun getPeerHost(): String = "10.0.0.5"
        override fun getPeerPort(): Int = 5000
        override fun getPacketBufferSize(): Int = 0
        override fun getApplicationBufferSize(): Int = 0
    }

    private class FakeX509Certificate(private val rawEncoded: ByteArray) : X509Certificate() {
        override fun getEncoded(): ByteArray = rawEncoded
        override fun checkValidity() {}
        override fun checkValidity(date: Date?) {}
        override fun getVersion(): Int = 3
        override fun getSerialNumber(): BigInteger = BigInteger.ONE
        override fun getIssuerDN(): Principal = X500Principal("CN=Test")
        override fun getSubjectDN(): Principal = X500Principal("CN=Test")
        override fun getNotBefore(): Date = Date(0)
        override fun getNotAfter(): Date = Date(Long.MAX_VALUE)
        override fun getTBSCertificate(): ByteArray = rawEncoded
        override fun getSignature(): ByteArray = rawEncoded
        override fun getSigAlgName(): String = "SHA256withRSA"
        override fun getSigAlgOID(): String = "1.2.840.113549.1.1.11"
        override fun getSigAlgParams(): ByteArray? = null
        override fun getIssuerUniqueID(): BooleanArray? = null
        override fun getSubjectUniqueID(): BooleanArray? = null
        override fun getKeyUsage(): BooleanArray? = null
        override fun getBasicConstraints(): Int = -1
        override fun verify(key: PublicKey?) {}
        override fun verify(key: PublicKey?, sigProvider: String?) {}
        override fun toString(): String = "FakeX509Certificate"
        override fun getPublicKey(): PublicKey = throw UnsupportedOperationException()
        override fun hasUnsupportedCriticalExtension(): Boolean = false
        override fun getCriticalExtensionOIDs(): MutableSet<String>? = null
        override fun getNonCriticalExtensionOIDs(): MutableSet<String>? = null
        override fun getExtensionValue(oid: String?): ByteArray? = null
    }
}
