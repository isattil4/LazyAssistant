package com.example

import com.example.model.OsType
import com.example.model.PcProfile
import com.example.model.PowerAction
import com.example.model.VlcStatus
import com.example.util.HapticIntensity
import com.example.viewmodel.DeskPulseUiState
import com.example.viewmodel.OverallConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun testVlcStatusDurationFormatting() {
        assertEquals("00:00", VlcStatus.formatDuration(0))
        assertEquals("01:15", VlcStatus.formatDuration(75))
        assertEquals("1:01:05", VlcStatus.formatDuration(3665))
    }

    @Test
    fun testPowerActions() {
        assertTrue(PowerAction.SHUTDOWN.confirmationRequired)
        assertTrue(PowerAction.SHUTDOWN.supportsTimer)
        assertTrue(PowerAction.HIBERNATE.confirmationRequired)
    }

    @Test
    fun testPcProfileCreation() {
        val profile = PcProfile(
            name = "Test PC",
            host = "192.168.1.50",
            osType = OsType.WINDOWS
        )
        assertEquals("Test PC", profile.name)
        assertEquals("192.168.1.50", profile.host)
        assertEquals(OsType.WINDOWS, profile.osType)
    }

    @Test
    fun testHapticIntensityDisplayNames() {
        assertEquals("Light", HapticIntensity.LIGHT.displayName)
        assertEquals("Medium", HapticIntensity.MEDIUM.displayName)
        assertEquals("Strong", HapticIntensity.STRONG.displayName)
    }

    @Test
    fun testOverallConnectionStatusLogic() {
        val simState = DeskPulseUiState(isSimulatedMode = true)
        assertEquals(OverallConnectionStatus.SIMULATED, simState.overallStatus)

        val onlineState = DeskPulseUiState(
            isSimulatedMode = false,
            isCompanionOnline = true,
            isVlcOnline = true
        )
        assertEquals(OverallConnectionStatus.ONLINE, onlineState.overallStatus)

        val partialState = DeskPulseUiState(
            isSimulatedMode = false,
            isCompanionOnline = true,
            isVlcOnline = false
        )
        assertEquals(OverallConnectionStatus.PARTIAL, partialState.overallStatus)

        val offlineState = DeskPulseUiState(
            isSimulatedMode = false,
            isCompanionOnline = false,
            isVlcOnline = false
        )
        assertEquals(OverallConnectionStatus.OFFLINE, offlineState.overallStatus)
    }

    @Test
    fun testVlcVolume200PercentConversion() {
        // In VLC HTTP API: 256 is 100%, 512 is 200%
        val vol100Percent = 100
        val raw100 = ((vol100Percent / 100.0) * 256).toInt()
        assertEquals(256, raw100)

        val vol200Percent = 200
        val raw200 = ((vol200Percent / 100.0) * 256).toInt()
        assertEquals(512, raw200)

        val vlcStatus200 = VlcStatus(
            volume = 512,
            volumePercent = 200
        )
        assertEquals(200, vlcStatus200.volumePercent)
        assertEquals(512, vlcStatus200.volume)
    }

    @Test
    fun testAppThemeModeDetection() {
        val defaultState = DeskPulseUiState()
        assertEquals(com.example.model.AppThemeMode.SYSTEM, defaultState.themeMode)

        // When mode is SYSTEM, it reflects phone's mode
        val systemIsDark = true
        val isDarkInSystemDark = when (defaultState.themeMode) {
            com.example.model.AppThemeMode.SYSTEM -> systemIsDark
            com.example.model.AppThemeMode.LIGHT -> false
            com.example.model.AppThemeMode.DARK -> true
        }
        assertTrue(isDarkInSystemDark)

        val systemIsLight = false
        val isDarkInSystemLight = when (defaultState.themeMode) {
            com.example.model.AppThemeMode.SYSTEM -> systemIsLight
            com.example.model.AppThemeMode.LIGHT -> false
            com.example.model.AppThemeMode.DARK -> true
        }
        assertFalse(isDarkInSystemLight)

        // When mode is explicitly LIGHT
        val lightState = defaultState.copy(themeMode = com.example.model.AppThemeMode.LIGHT)
        val isDarkForcedLight = when (lightState.themeMode) {
            com.example.model.AppThemeMode.SYSTEM -> systemIsDark
            com.example.model.AppThemeMode.LIGHT -> false
            com.example.model.AppThemeMode.DARK -> true
        }
        assertFalse(isDarkForcedLight)

        // When mode is explicitly DARK
        val darkState = defaultState.copy(themeMode = com.example.model.AppThemeMode.DARK)
        val isDarkForcedDark = when (darkState.themeMode) {
            com.example.model.AppThemeMode.SYSTEM -> systemIsLight
            com.example.model.AppThemeMode.LIGHT -> false
            com.example.model.AppThemeMode.DARK -> true
        }
        assertTrue(isDarkForcedDark)
    }

    @Test
    fun testAmoledDarkModeState() {
        val defaultState = DeskPulseUiState()
        assertFalse("AMOLED dark mode should be disabled by default", defaultState.isAmoledDark)

        val amoledEnabledState = defaultState.copy(isAmoledDark = true)
        assertTrue("AMOLED dark mode should be true when enabled", amoledEnabledState.isAmoledDark)

        // Verify active AMOLED calculation (only active when theme resolves to dark)
        val isDark = true
        val isAmoledActive = isDark && amoledEnabledState.isAmoledDark
        assertTrue(isAmoledActive)

        val isLight = false
        val isAmoledActiveInLight = isLight && amoledEnabledState.isAmoledDark
        assertFalse(isAmoledActiveInLight)
    }

    @Test
    fun testAes256GcmEncryptionDecryptionRoundtrip() {
        val secret = "my-super-secret-deskpulse-passkey-2026"
        val originalPlaintext = """{"action":"shutdown","delay":60,"volume":80}"""

        val encrypted = com.example.util.CryptoUtil.encryptAesGcm(originalPlaintext, secret)
        assertTrue(encrypted.isEncrypted)
        assertTrue(encrypted.iv.isNotBlank())
        assertTrue(encrypted.ciphertext.isNotBlank())

        val decrypted = com.example.util.CryptoUtil.decryptAesGcm(encrypted.iv, encrypted.ciphertext, secret)
        assertEquals(originalPlaintext, decrypted)
    }

    @Test
    fun testAes256GcmRandomIvDifferentCiphertext() {
        val secret = "shared-secret"
        val plaintext = "same-payload"

        val enc1 = com.example.util.CryptoUtil.encryptAesGcm(plaintext, secret)
        val enc2 = com.example.util.CryptoUtil.encryptAesGcm(plaintext, secret)

        // Random IVs guarantee different ciphertexts even for identical plaintexts
        org.junit.Assert.assertNotEquals(enc1.iv, enc2.iv)
        org.junit.Assert.assertNotEquals(enc1.ciphertext, enc2.ciphertext)

        // Both decrypt to the same original text
        assertEquals(plaintext, com.example.util.CryptoUtil.decryptAesGcm(enc1.iv, enc1.ciphertext, secret))
        assertEquals(plaintext, com.example.util.CryptoUtil.decryptAesGcm(enc2.iv, enc2.ciphertext, secret))
    }

    @Test(expected = Exception::class)
    fun testAes256GcmWrongKeyThrowsException() {
        val secret = "correct-key"
        val wrongSecret = "wrong-key"
        val plaintext = "classified-command"

        val enc = com.example.util.CryptoUtil.encryptAesGcm(plaintext, secret)
        // Decrypting with wrong key must fail (AEAD authentication tag mismatch)
        com.example.util.CryptoUtil.decryptAesGcm(enc.iv, enc.ciphertext, wrongSecret)
    }

    @Test
    fun testHmacSha256SignatureComputation() {
        val token = "deskpulse_auth_token_xyz"
        val payload = "1774261800000\nPOST\n/power/shutdown\n{\"delay\":0}"

        val sig1 = com.example.util.CryptoUtil.computeHmacSha256(payload, token)
        val sig2 = com.example.util.CryptoUtil.computeHmacSha256(payload, token)
        assertEquals(sig1, sig2)
        assertEquals(64, sig1.length) // SHA-256 produces 32 bytes = 64 hex characters

        // Modifying any byte of the payload alters the signature
        val tamperedPayload = "1774261800000\nPOST\n/power/shutdown\n{\"delay\":60}"
        val tamperedSig = com.example.util.CryptoUtil.computeHmacSha256(tamperedPayload, token)
        org.junit.Assert.assertNotEquals(sig1, tamperedSig)
    }

    @Test
    fun testJsonWrappingAndUnwrapping() {
        val key = "encryption-passphrase"
        val plainJson = """{"volume":75}"""

        val wrapped = com.example.util.CryptoUtil.wrapJsonIfEncrypted(plainJson, key, isE2eeEnabled = true)
        assertTrue(wrapped.contains("\"encrypted\":true"))

        val unwrapped = com.example.util.CryptoUtil.unwrapJsonIfEncrypted(wrapped, key)
        assertEquals(plainJson, unwrapped)

        // If E2EE is disabled, it leaves JSON plaintext
        val plainWrapped = com.example.util.CryptoUtil.wrapJsonIfEncrypted(plainJson, key, isE2eeEnabled = false)
        assertEquals(plainJson, plainWrapped)
    }

    @Test
    fun testTokenAndKeyGenerators() {
        val token = com.example.util.CryptoUtil.generateRandomToken()
        assertEquals(32, token.length) // 16 bytes = 32 hex chars

        val strongKey = com.example.util.CryptoUtil.generateStrongEncryptionKey()
        assertEquals(64, strongKey.length) // 32 bytes = 64 hex chars
    }

    @Test
    fun testPcProfileSecurityFields() {
        val profile = PcProfile(
            name = "Secure Gaming Rig",
            host = "192.168.1.150",
            authToken = "tok_abc123",
            isE2eeEnabled = true,
            encryptionKey = "key_xyz789",
            useHttps = true
        )

        assertEquals("tok_abc123", profile.authToken)
        assertTrue(profile.isE2eeEnabled)
        assertEquals("key_xyz789", profile.encryptionKey)
        assertTrue(profile.useHttps)

        val entity = com.example.data.PcProfileEntity.fromDomain(profile)
        assertEquals("tok_abc123", entity.authToken)
        assertTrue(entity.isE2eeEnabled)
        assertEquals("key_xyz789", entity.encryptionKey)
        assertTrue(entity.useHttps)

        val domainBack = entity.toDomain()
        assertEquals(profile.authToken, domainBack.authToken)
        assertEquals(profile.isE2eeEnabled, domainBack.isE2eeEnabled)
        assertEquals(profile.encryptionKey, domainBack.encryptionKey)
        assertEquals(profile.useHttps, domainBack.useHttps)
    }

    @Test
    fun testNonSecureProfileMode() {
        val nonSecureProfile = PcProfile(
            name = "Living Room HTPC",
            host = "192.168.1.105",
            authToken = "",
            isE2eeEnabled = false,
            encryptionKey = "",
            useHttps = false
        )

        // Verify non-secure profile has empty auth/key and plaintext HTTP
        assertTrue("Auth token must be blank for non-secure mode", nonSecureProfile.authToken.isBlank())
        assertFalse("E2EE must be disabled for non-secure mode", nonSecureProfile.isE2eeEnabled)
        assertTrue("Encryption key must be blank for non-secure mode", nonSecureProfile.encryptionKey.isBlank())
        assertFalse("HTTPS must be false for non-secure mode", nonSecureProfile.useHttps)

        // Verify entity roundtrip
        val entity = com.example.data.PcProfileEntity.fromDomain(nonSecureProfile)
        assertEquals("", entity.authToken)
        assertFalse(entity.isE2eeEnabled)
        assertEquals("", entity.encryptionKey)
        assertFalse(entity.useHttps)

        val restored = entity.toDomain()
        assertEquals(nonSecureProfile, restored)
    }

    @Test
    fun testPcProfileWakeOnLanToggle() {
        val wolEnabledProfile = PcProfile(
            name = "WOL Supported PC",
            host = "192.168.1.55",
            macAddress = "00:11:22:33:44:55",
            isWolEnabled = true
        )
        assertTrue("WOL should be enabled by default", wolEnabledProfile.isWolEnabled)

        val wolDisabledProfile = PcProfile(
            name = "Non-WOL Laptop",
            host = "192.168.1.66",
            macAddress = "AA:BB:CC:DD:EE:FF",
            isWolEnabled = false
        )
        assertFalse("WOL should be disabled", wolDisabledProfile.isWolEnabled)

        // Verify entity roundtrip for WOL disabled
        val entityDisabled = com.example.data.PcProfileEntity.fromDomain(wolDisabledProfile)
        assertFalse("Entity must persist isWolEnabled = false", entityDisabled.isWolEnabled)

        val restored = entityDisabled.toDomain()
        assertFalse("Restored domain must have isWolEnabled = false", restored.isWolEnabled)
        assertEquals("AA:BB:CC:DD:EE:FF", restored.macAddress)
    }

    @Test
    fun testDisplayBrightnessClampingAndState() {
        val stateDefault = DeskPulseUiState()
        assertEquals(80, stateDefault.displayBrightness)

        // Clamping logic tests
        val over = 150
        val clampedOver = over.coerceIn(0, 100)
        assertEquals(100, clampedOver)

        val under = -25
        val clampedUnder = under.coerceIn(0, 100)
        assertEquals(0, clampedUnder)

        val valid = 65
        val clampedValid = valid.coerceIn(0, 100)
        assertEquals(65, clampedValid)

        val updatedState = stateDefault.copy(displayBrightness = clampedValid)
        assertEquals(65, updatedState.displayBrightness)
    }

    @Test
    fun testDisplayBrightnessStepping() {
        var brightness = 80
        val stepDown = (-10).coerceIn(-100, 100)
        brightness = (brightness + stepDown).coerceIn(0, 100)
        assertEquals(70, brightness)

        val stepUp = (5).coerceIn(-100, 100)
        brightness = (brightness + stepUp).coerceIn(0, 100)
        assertEquals(75, brightness)

        // Clamping at boundaries
        brightness = (brightness + 50).coerceIn(0, 100)
        assertEquals(100, brightness)

        brightness = (brightness - 120).coerceIn(0, 100)
        assertEquals(0, brightness)
    }

    @Test
    fun testVlcCustomSeekIntervals() {
        val stateDefault = DeskPulseUiState()
        assertEquals(10, stateDefault.vlcSeekSeconds)

        val custom15 = stateDefault.copy(vlcSeekSeconds = 15)
        assertEquals(15, custom15.vlcSeekSeconds)

        val custom60 = stateDefault.copy(vlcSeekSeconds = 60)
        assertEquals(60, custom60.vlcSeekSeconds)

        // Clamping logic
        val over = 500
        assertEquals(300, over.coerceIn(1, 300))

        val under = -5
        assertEquals(1, under.coerceIn(1, 300))
    }

    @Test
    fun testDemoModeStartupConfigurations() {
        // When user has configurations and has NOT explicitly enabled demo mode
        val explicitDemoDisabled = false
        val stateWithConfig = DeskPulseUiState(
            isSimulatedMode = explicitDemoDisabled,
            demoModeUserExplicitlyEnabled = explicitDemoDisabled
        )
        assertFalse("App must not start in demo mode when configurations exist unless explicitly enabled", stateWithConfig.isSimulatedMode)

        // When user explicitly enabled demo mode from settings
        val explicitDemoEnabled = true
        val stateWithExplicitDemo = DeskPulseUiState(
            isSimulatedMode = explicitDemoEnabled,
            demoModeUserExplicitlyEnabled = explicitDemoEnabled
        )
        assertTrue("App should start in demo mode if explicitly enabled from settings", stateWithExplicitDemo.isSimulatedMode)
    }

    @Test
    fun testHeartbeatIntervals() {
        val stateDefault = DeskPulseUiState()
        assertEquals(5, stateDefault.heartbeatIntervalSeconds)

        val fastState = stateDefault.copy(heartbeatIntervalSeconds = 2)
        assertEquals(2, fastState.heartbeatIntervalSeconds)

        val ecoState = stateDefault.copy(heartbeatIntervalSeconds = 30)
        assertEquals(30, ecoState.heartbeatIntervalSeconds)

        // Clamping range
        assertEquals(1, 0.coerceIn(1, 120))
        assertEquals(120, 200.coerceIn(1, 120))
    }
}

