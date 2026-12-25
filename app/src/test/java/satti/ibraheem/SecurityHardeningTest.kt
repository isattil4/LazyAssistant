package satti.ibraheem

import android.service.quicksettings.Tile
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.UserSettings
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.VlcArtworkRepository
import satti.ibraheem.service.LazyAssHibernateTileService
import satti.ibraheem.service.LazyAssLockTileService
import satti.ibraheem.service.LazyAssMuteTileService
import satti.ibraheem.service.LazyAssRestartTileService
import satti.ibraheem.service.LazyAssShutdownTileService
import satti.ibraheem.service.LazyAssTileService
import satti.ibraheem.util.CryptoUtil
import satti.ibraheem.util.LocalSecretBox
import satti.ibraheem.util.ProfileBackupUtil
import satti.ibraheem.util.QrConnectionPayload
import satti.ibraheem.viewmodel.LazyAssUiState
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityHardeningTest {

    @After
    fun tearDown() {
        LocalSecretBox.setKeyProviderForTesting(null)
    }

    @Test
    fun localSecretBox_encryptsProfileCredentialsAtRestAndRejectsTampering() {
        val testKey = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        LocalSecretBox.setKeyProviderForTesting(object : LocalSecretBox.KeyProvider {
            override fun getOrCreateKey(): SecretKey = testKey
        })

        val domain = PcProfile(
            id = 7L,
            name = "Workstation",
            host = "192.168.1.50",
            vlcPassword = "vlc-secret-password",
            authToken = "bearer-master-secret",
            discoveryKey = "0123456789abcdef".repeat(4),
            osType = OsType.WINDOWS,
            serverId = "srv-sec-1"
        )

        val encryptedEntity = PcProfileEntity.fromDomainEncrypted(domain)
        assertTrue(LocalSecretBox.isEncrypted(encryptedEntity.authToken))
        assertTrue(LocalSecretBox.isEncrypted(encryptedEntity.vlcPassword))
        assertTrue(LocalSecretBox.isEncrypted(encryptedEntity.discoveryKey))
        assertNotEquals(domain.authToken, encryptedEntity.authToken)
        assertNotEquals(domain.vlcPassword, encryptedEntity.vlcPassword)
        assertNotEquals(domain.discoveryKey, encryptedEntity.discoveryKey)

        val restored = encryptedEntity.toDomain()
        assertEquals(domain.authToken, restored.authToken)
        assertEquals(domain.vlcPassword, restored.vlcPassword)
        assertEquals(domain.discoveryKey, restored.discoveryKey)

        // Tampered ciphertext must fail authentication and return empty rather than corrupted data
        val tampered = encryptedEntity.authToken.dropLast(2) + "AA"
        assertNull(LocalSecretBox.decryptWithKey(tampered, testKey))
        assertEquals("", LocalSecretBox.decrypt(tampered))

        // Legacy plaintext entity still decodes cleanly
        val legacyEntity = PcProfileEntity.fromDomain(domain)
        assertEquals(domain.authToken, legacyEntity.toDomain().authToken)
    }

    @Test
    fun cryptoUtil_canonicalQueryAndNonceSignatureMatchServerContract() {
        val nonce1 = CryptoUtil.generateRequestNonce()
        val nonce2 = CryptoUtil.generateRequestNonce()
        assertEquals(32, nonce1.length)
        assertNotEquals(nonce1, nonce2)

        val canonical = CryptoUtil.canonicalPathWithQuery(
            "/vlc/command",
            mapOf("val" to "hello world!", "command" to "volume")
        )
        assertEquals("/vlc/command?command=volume&val=hello%20world%21", canonical)

        val builder = Request.Builder().url("https://192.168.1.10:5000$canonical")
        CompanionHttpHelper.applySecurityHeaders(
            builder = builder,
            method = "GET",
            path = canonical,
            bodyString = "",
            authToken = "tok_sec_123"
        )
        val built = builder.build()
        val ts = built.header("X-LazyAssistant-Timestamp")!!.toLong()
        val nonce = built.header("X-LazyAssistant-Nonce")!!
        val sig = built.header("X-LazyAssistant-Signature")!!

        val expectedPayload = CryptoUtil.buildSignaturePayload(ts, nonce, "GET", canonical, "")
        val expectedSig = CryptoUtil.computeHmacSha256(expectedPayload, "tok_sec_123")
        assertEquals(expectedSig, sig)
    }

    @Test
    fun qrPayload_omitsReusableTokens_rejectsPinSigning_andBindsCertFingerprint() {
        val fp = "aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899"
        val adminProfile = PcProfile(
            name = "Studio PC",
            host = "192.168.1.77",
            agentPort = 5000,
            authToken = "high-entropy-secret",
            serverId = "srv-qr-1"
        )

        val generated = QrConnectionPayload.fromProfile(
            profile = adminProfile,
            role = "admin",
            pin = "A7K9M2",
            certFingerprint = fp
        )
        assertEquals(2, generated.version)
        assertEquals(fp, generated.certFingerprint)
        assertEquals(
            QrConnectionPayload.computeQrSignature("192.168.1.77", 5000, "admin", generated.ts, "high-entropy-secret", fp),
            generated.sig
        )

        val serialized = generated.toJson()
        assertFalse(serialized.contains("\"token\""))
        assertFalse(serialized.contains("\"vlc_pwd\""))

        val parsedJson = QrConnectionPayload.fromString(serialized)!!
        assertEquals(fp, parsedJson.certFingerprint)
        assertEquals(2, parsedJson.version)
        assertEquals("A7K9M2", parsedJson.pin)

        // Legacy token/vlc_pwd fields inside scanned JSON must not populate domain profile secrets
        val legacyJson = """{"type":"lazyass_connection","v":2,"name":"Studio","host":"192.168.1.77","port":5000,"role":"admin","token":"legacy_tok","vlc_pwd":"legacy_pw","cert_fp":"$fp"}"""
        val legacyParsed = QrConnectionPayload.fromString(legacyJson)!!.toDomainProfile()
        assertEquals("", legacyParsed.authToken)
        assertEquals("", legacyParsed.vlcPassword)

        val parsedUri = QrConnectionPayload.fromString(
            "lazyass://connect?host=192.168.1.77&port=5000&role=guest&cert_fp=$fp"
        )!!
        assertEquals(fp, parsedUri.certFingerprint)

        // Unpinned v=1 signature (blank cert_fp) must return empty string
        assertEquals(
            "",
            QrConnectionPayload.computeQrSignature("192.168.1.77", 5000, "admin", generated.ts, "high-entropy-secret", "")
        )

        // Blank authToken must NEVER fall back to using Admin code as HMAC secret
        val pinOnlyProfile = adminProfile.copy(authToken = "")
        val noSigPayload = QrConnectionPayload.fromProfile(
            profile = pinOnlyProfile,
            role = "admin",
            pin = "A7K9M2",
            certFingerprint = fp
        )
        assertEquals("", noSigPayload.sig)
    }

    @Test
    fun profileBackup_supportsEncryptedV2AndRedactedNoSecretExports() {
        val profiles = listOf(
            PcProfile(
                name = "Media Box",
                host = "192.168.1.90",
                vlcPassword = "vlc-secret-password",
                authToken = "auth-secret-token",
                discoveryKey = "f".repeat(64),
                serverId = "srv-bak-1"
            )
        )

        // Redacted export strips all secrets
        val redacted = ProfileBackupUtil.exportToJson(profiles, includeSecrets = false)
        assertFalse(redacted.contains("vlc-secret-password"))
        assertFalse(redacted.contains("auth-secret-token"))
        assertFalse(redacted.contains("f".repeat(64)))

        // Weak passphrase rejected
        assertTrue(ProfileBackupUtil.exportEncrypted(profiles, "12345").isFailure)

        // Encrypted v2 round-trip
        val encrypted = ProfileBackupUtil.exportEncrypted(profiles, "strong-passphrase-99").getOrThrow()
        assertTrue(ProfileBackupUtil.isEncryptedBackup(encrypted))
        assertFalse(encrypted.contains("auth-secret-token"))
        assertFalse(encrypted.contains("vlc-secret-password"))

        assertTrue(ProfileBackupUtil.parseFromJson(encrypted, passphrase = null).isFailure)
        assertTrue(ProfileBackupUtil.parseFromJson(encrypted, passphrase = "wrong-passphrase").isFailure)

        val decrypted = ProfileBackupUtil.parseFromJson(encrypted, passphrase = "strong-passphrase-99").getOrThrow()
        assertEquals(1, decrypted.size)
        assertEquals("auth-secret-token", decrypted[0].authToken)
        assertEquals("vlc-secret-password", decrypted[0].vlcPassword)
        assertEquals("f".repeat(64), decrypted[0].discoveryKey)
    }

    @Test
    fun quickTiles_requireUnlockByDefault() {
        assertTrue(UserSettings().quickTilesRequireUnlock)
        assertTrue(LazyAssUiState().quickTilesRequireUnlock)
    }

    @Test
    fun vlcArtworkRepository_blocksCleartextHttpFallbackUrl() = kotlinx.coroutines.runBlocking {
        val hits = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                hits.incrementAndGet()
                throw AssertionError("Cleartext HTTP request should not be issued: ${chain.request().url}")
            }
            .build()
        val repo = VlcArtworkRepository(client)
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Movie",
            artworkUrl = "http://insecure.local/poster.jpg"
        )
        val bmp = repo.loadArtwork(profile = null, vlcStatus = status, isSimulatedMode = false)
        assertNull(bmp)
        assertEquals(0, hits.get())
    }

    @Test
    fun quickSettingsTiles_blockGuestForPowerTiles_whileAllowingMute() {
        val guestProfile = PcProfile(
            id = 1L,
            name = "Living Room PC",
            host = "192.168.1.10",
            role = "guest"
        )
        val adminProfile = guestProfile.copy(role = "admin")

        val powerTiles = listOf(
            LazyAssTileService(),
            LazyAssHibernateTileService(),
            LazyAssLockTileService(),
            LazyAssShutdownTileService(),
            LazyAssRestartTileService()
        )
        powerTiles.forEach { tileService ->
            assertTrue(tileService.isGuestBlocked(guestProfile))
            assertEquals(Tile.STATE_UNAVAILABLE, tileService.resolveTileState(guestProfile))
            assertEquals("Living Room PC • Admin only", tileService.resolveTileSubtitle(guestProfile))

            assertFalse(tileService.isGuestBlocked(adminProfile))
            assertEquals(Tile.STATE_INACTIVE, tileService.resolveTileState(adminProfile))
        }

        val muteTile = LazyAssMuteTileService()
        assertFalse(muteTile.isGuestBlocked(guestProfile))
        assertEquals(Tile.STATE_INACTIVE, muteTile.resolveTileState(guestProfile))
        assertEquals("Living Room PC", muteTile.resolveTileSubtitle(guestProfile))
    }
}
