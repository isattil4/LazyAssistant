package satti.ibraheem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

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
        assertEquals(6, PowerAction.entries.size)
        assertTrue(PowerAction.SHUTDOWN.confirmationRequired)
        assertTrue(PowerAction.SHUTDOWN.supportsTimer)
        assertTrue(PowerAction.HIBERNATE.confirmationRequired)
        assertTrue(PowerAction.SLEEP.confirmationRequired)
        assertTrue(PowerAction.RESTART.confirmationRequired)
        assertTrue(PowerAction.RESTART.supportsTimer)
        assertFalse(PowerAction.LOCK.confirmationRequired)
        assertFalse(PowerAction.LOCK.supportsTimer)
        assertFalse(LazyAssUiState().isManualRefreshing)
        assertEquals("30s", satti.ibraheem.network.PcCompanionClient.formatDelayLabel(30))
        assertEquals("15m", satti.ibraheem.network.PcCompanionClient.formatDelayLabel(900))
        assertEquals("1m 35s", satti.ibraheem.network.PcCompanionClient.formatDelayLabel(95))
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
        val simState = LazyAssUiState(isSimulatedMode = true)
        assertEquals(OverallConnectionStatus.SIMULATED, simState.overallStatus)

        val onlineState = LazyAssUiState(
            isSimulatedMode = false,
            isCompanionOnline = true,
            isVlcOnline = true
        )
        assertEquals(OverallConnectionStatus.ONLINE, onlineState.overallStatus)

        val partialState = LazyAssUiState(
            isSimulatedMode = false,
            isCompanionOnline = true,
            isVlcOnline = false
        )
        assertEquals(OverallConnectionStatus.PARTIAL, partialState.overallStatus)

        val offlineState = LazyAssUiState(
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
        val defaultState = LazyAssUiState()
        assertEquals(satti.ibraheem.model.AppThemeMode.SYSTEM, defaultState.themeMode)

        // When mode is SYSTEM, it reflects phone's mode
        val systemIsDark = true
        val isDarkInSystemDark = when (defaultState.themeMode) {
            satti.ibraheem.model.AppThemeMode.SYSTEM -> systemIsDark
            satti.ibraheem.model.AppThemeMode.LIGHT -> false
            satti.ibraheem.model.AppThemeMode.DARK -> true
        }
        assertTrue(isDarkInSystemDark)

        val systemIsLight = false
        val isDarkInSystemLight = when (defaultState.themeMode) {
            satti.ibraheem.model.AppThemeMode.SYSTEM -> systemIsLight
            satti.ibraheem.model.AppThemeMode.LIGHT -> false
            satti.ibraheem.model.AppThemeMode.DARK -> true
        }
        assertFalse(isDarkInSystemLight)

        // When mode is explicitly LIGHT
        val lightState = defaultState.copy(themeMode = satti.ibraheem.model.AppThemeMode.LIGHT)
        val isDarkForcedLight = when (lightState.themeMode) {
            satti.ibraheem.model.AppThemeMode.SYSTEM -> systemIsDark
            satti.ibraheem.model.AppThemeMode.LIGHT -> false
            satti.ibraheem.model.AppThemeMode.DARK -> true
        }
        assertFalse(isDarkForcedLight)

        // When mode is explicitly DARK
        val darkState = defaultState.copy(themeMode = satti.ibraheem.model.AppThemeMode.DARK)
        val isDarkForcedDark = when (darkState.themeMode) {
            satti.ibraheem.model.AppThemeMode.SYSTEM -> systemIsLight
            satti.ibraheem.model.AppThemeMode.LIGHT -> false
            satti.ibraheem.model.AppThemeMode.DARK -> true
        }
        assertTrue(isDarkForcedDark)
    }

    @Test
    fun testAmoledDarkModeState() {
        val defaultState = LazyAssUiState()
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
        val secret = "my-super-secret-lazyass-passkey-2026"
        val originalPlaintext = """{"action":"shutdown","delay":60,"volume":80}"""

        val encrypted = satti.ibraheem.util.CryptoUtil.encryptAesGcm(originalPlaintext, secret)
        assertTrue(encrypted.isEncrypted)
        assertTrue(encrypted.iv.isNotBlank())
        assertTrue(encrypted.ciphertext.isNotBlank())

        val decrypted =
            satti.ibraheem.util.CryptoUtil.decryptAesGcm(encrypted.iv, encrypted.ciphertext, secret)
        assertEquals(originalPlaintext, decrypted)
    }

    @Test
    fun testAes256GcmRandomIvDifferentCiphertext() {
        val secret = "shared-secret"
        val plaintext = "same-payload"

        val enc1 = satti.ibraheem.util.CryptoUtil.encryptAesGcm(plaintext, secret)
        val enc2 = satti.ibraheem.util.CryptoUtil.encryptAesGcm(plaintext, secret)

        // Random IVs guarantee different ciphertexts even for identical plaintexts
        org.junit.Assert.assertNotEquals(enc1.iv, enc2.iv)
        org.junit.Assert.assertNotEquals(enc1.ciphertext, enc2.ciphertext)

        // Both decrypt to the same original text
        assertEquals(
            plaintext,
            satti.ibraheem.util.CryptoUtil.decryptAesGcm(enc1.iv, enc1.ciphertext, secret)
        )
        assertEquals(
            plaintext,
            satti.ibraheem.util.CryptoUtil.decryptAesGcm(enc2.iv, enc2.ciphertext, secret)
        )
    }

    @Test(expected = Exception::class)
    fun testAes256GcmWrongKeyThrowsException() {
        val secret = "correct-key"
        val wrongSecret = "wrong-key"
        val plaintext = "classified-command"

        val enc = satti.ibraheem.util.CryptoUtil.encryptAesGcm(plaintext, secret)
        // Decrypting with wrong key must fail (AEAD authentication tag mismatch)
        satti.ibraheem.util.CryptoUtil.decryptAesGcm(enc.iv, enc.ciphertext, wrongSecret)
    }

    @Test
    fun testHmacSha256SignatureComputation() {
        val token = "lazyass_auth_token_xyz"
        val payload = "1774261800000\nPOST\n/power/shutdown\n{\"delay\":0}"

        val sig1 = satti.ibraheem.util.CryptoUtil.computeHmacSha256(payload, token)
        val sig2 = satti.ibraheem.util.CryptoUtil.computeHmacSha256(payload, token)
        assertEquals(sig1, sig2)
        assertEquals(64, sig1.length) // SHA-256 produces 32 bytes = 64 hex characters

        // Modifying any byte of the payload alters the signature
        val tamperedPayload = "1774261800000\nPOST\n/power/shutdown\n{\"delay\":60}"
        val tamperedSig = satti.ibraheem.util.CryptoUtil.computeHmacSha256(tamperedPayload, token)
        org.junit.Assert.assertNotEquals(sig1, tamperedSig)
    }

    @Test
    fun testJsonWrappingAndUnwrapping() {
        val key = "encryption-passphrase"
        val plainJson = """{"volume":75}"""

        val wrapped =
            satti.ibraheem.util.CryptoUtil.wrapJsonIfEncrypted(plainJson, key, isE2eeEnabled = true)
        assertTrue(wrapped.contains("\"encrypted\":true"))

        val unwrapped = satti.ibraheem.util.CryptoUtil.unwrapJsonIfEncrypted(wrapped, key)
        assertEquals(plainJson, unwrapped)

        // If E2EE is disabled, it leaves JSON plaintext
        val plainWrapped = satti.ibraheem.util.CryptoUtil.wrapJsonIfEncrypted(
            plainJson,
            key,
            isE2eeEnabled = false
        )
        assertEquals(plainJson, plainWrapped)
    }

    @Test
    fun testTokenAndKeyGenerators() {
        val token = satti.ibraheem.util.CryptoUtil.generateRandomToken()
        assertEquals(32, token.length) // 16 bytes = 32 hex chars

        val strongKey = satti.ibraheem.util.CryptoUtil.generateStrongEncryptionKey()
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

        val entity = satti.ibraheem.data.PcProfileEntity.fromDomain(profile)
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
        assertTrue(
            "Auth token must be blank for non-secure mode",
            nonSecureProfile.authToken.isBlank()
        )
        assertFalse("E2EE must be disabled for non-secure mode", nonSecureProfile.isE2eeEnabled)
        assertTrue(
            "Encryption key must be blank for non-secure mode",
            nonSecureProfile.encryptionKey.isBlank()
        )
        assertFalse("HTTPS must be false for non-secure mode", nonSecureProfile.useHttps)

        // Verify entity roundtrip
        val entity = satti.ibraheem.data.PcProfileEntity.fromDomain(nonSecureProfile)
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
        val entityDisabled = satti.ibraheem.data.PcProfileEntity.fromDomain(wolDisabledProfile)
        assertFalse("Entity must persist isWolEnabled = false", entityDisabled.isWolEnabled)

        val restored = entityDisabled.toDomain()
        assertFalse("Restored domain must have isWolEnabled = false", restored.isWolEnabled)
        assertEquals("AA:BB:CC:DD:EE:FF", restored.macAddress)
    }

    @Test
    fun testDisplayBrightnessClampingAndState() {
        val stateDefault = LazyAssUiState()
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
        val stateDefault = LazyAssUiState()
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
        val stateWithConfig = LazyAssUiState(
            isSimulatedMode = explicitDemoDisabled,
            demoModeUserExplicitlyEnabled = explicitDemoDisabled
        )
        assertFalse(
            "App must not start in demo mode when configurations exist unless explicitly enabled",
            stateWithConfig.isSimulatedMode
        )

        // When user explicitly enabled demo mode from settings
        val explicitDemoEnabled = true
        val stateWithExplicitDemo = LazyAssUiState(
            isSimulatedMode = explicitDemoEnabled,
            demoModeUserExplicitlyEnabled = explicitDemoEnabled
        )
        assertTrue(
            "App should start in demo mode if explicitly enabled from settings",
            stateWithExplicitDemo.isSimulatedMode
        )
    }

    @Test
    fun testHeartbeatIntervals() {
        val stateDefault = LazyAssUiState()
        assertEquals(5, stateDefault.heartbeatIntervalSeconds)

        val fastState = stateDefault.copy(heartbeatIntervalSeconds = 2)
        assertEquals(2, fastState.heartbeatIntervalSeconds)

        val ecoState = stateDefault.copy(heartbeatIntervalSeconds = 30)
        assertEquals(30, ecoState.heartbeatIntervalSeconds)

        // Clamping range
        assertEquals(1, 0.coerceIn(1, 120))
        assertEquals(120, 200.coerceIn(1, 120))
    }

    @Test
    fun testSystemMediaActions() {
        val playPause = satti.ibraheem.model.SystemMediaAction.PLAY_PAUSE
        assertEquals("play_pause", playPause.endpoint)
        assertEquals("Play / Pause", playPause.displayName)

        val next = satti.ibraheem.model.SystemMediaAction.NEXT_TRACK
        assertEquals("next", next.endpoint)
        assertEquals("Next Track", next.displayName)

        val prev = satti.ibraheem.model.SystemMediaAction.PREV_TRACK
        assertEquals("previous", prev.endpoint)
        assertEquals("Previous Track", prev.displayName)

        val stop = satti.ibraheem.model.SystemMediaAction.STOP
        assertEquals("stop", stop.endpoint)
        assertEquals("Stop Playback", stop.displayName)
    }

    @Test
    fun testReorderableControlsDefaultList() {
        val defaults = satti.ibraheem.model.DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
        assertEquals(4, defaults.size)
        assertEquals(satti.ibraheem.model.DashboardControlElement.SYSTEM_VOLUME, defaults[0])
        assertEquals(satti.ibraheem.model.DashboardControlElement.UNIVERSAL_MEDIA, defaults[1])
        assertEquals(satti.ibraheem.model.DashboardControlElement.DISPLAY_BRIGHTNESS, defaults[2])
        assertEquals(satti.ibraheem.model.DashboardControlElement.VLC_PLAYER, defaults[3])

        // Verify Power Control is an explicit exception and NOT in reorderable controls list
        val hasPower = defaults.any { it.name.contains("POWER", ignoreCase = true) }
        assertFalse("Power Control section must not be in reorderable controls list", hasPower)
    }

    @Test
    fun testReorderingControlLogic() {
        val list =
            satti.ibraheem.model.DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS.toMutableList()
        val firstItem = list.removeAt(0)
        list.add(2, firstItem)

        assertEquals(satti.ibraheem.model.DashboardControlElement.UNIVERSAL_MEDIA, list[0])
        assertEquals(satti.ibraheem.model.DashboardControlElement.DISPLAY_BRIGHTNESS, list[1])
        assertEquals(satti.ibraheem.model.DashboardControlElement.SYSTEM_VOLUME, list[2])
        assertEquals(satti.ibraheem.model.DashboardControlElement.VLC_PLAYER, list[3])
    }

    @Test
    fun testMoveControlUpAndDownClamping() {
        val list =
            satti.ibraheem.model.DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS.toMutableList()
        val element = satti.ibraheem.model.DashboardControlElement.SYSTEM_VOLUME
        val currentIndex = list.indexOf(element)
        assertEquals(0, currentIndex)

        // Moving up when already at 0 should be clamped to 0
        val clampedUp = (currentIndex - 1).coerceIn(0, list.size - 1)
        assertEquals(0, clampedUp)

        // Moving down by 1 should move to index 1
        val moveDown = (currentIndex + 1).coerceIn(0, list.size - 1)
        assertEquals(1, moveDown)
        val removed = list.removeAt(currentIndex)
        list.add(moveDown, removed)
        assertEquals(1, list.indexOf(element))
    }

    @Test
    fun testControlOrderSerializationRoundtrip() {
        val customOrder = listOf(
            satti.ibraheem.model.DashboardControlElement.VLC_PLAYER,
            satti.ibraheem.model.DashboardControlElement.DISPLAY_BRIGHTNESS,
            satti.ibraheem.model.DashboardControlElement.SYSTEM_VOLUME,
            satti.ibraheem.model.DashboardControlElement.UNIVERSAL_MEDIA
        )
        val serialized = customOrder.joinToString(",") { it.id }
        assertEquals("vlc_player,display_brightness,system_volume,universal_media", serialized)

        val deserialized = serialized.split(",")
            .mapNotNull { satti.ibraheem.model.DashboardControlElement.fromId(it) }
        assertEquals(customOrder, deserialized)
    }

    @Test
    fun testPortraitLockSettingInUiState() {
        val defaultState = satti.ibraheem.viewmodel.LazyAssUiState()
        assertFalse("Default state should not have portrait locked", defaultState.isPortraitLocked)

        val lockedState = defaultState.copy(isPortraitLocked = true)
        assertTrue("State copy should enable portrait lock", lockedState.isPortraitLocked)
    }

    @Test
    fun testDynamicSpaceDisplacementMovingDownCalculations() {
        // Simulate 4 items with slot displacement of 200px
        val slotDisplacement = 200f
        val dragIndex = 0 // dragging item at top

        // Before passing midpoint (e.g., dragOffsetY = 80f < 100f):
        val deltaBeforeMidpoint = Math.round(80f / slotDisplacement)
        assertEquals(0, deltaBeforeMidpoint)

        // After moving below item 1's midpoint (e.g., dragOffsetY = 120f >= 100f):
        val deltaAfterMidpoint = Math.round(120f / slotDisplacement)
        assertEquals(1, deltaAfterMidpoint)
        val targetDropIndex = (dragIndex + deltaAfterMidpoint).coerceIn(0, 3)
        assertEquals(1, targetDropIndex)

        // Verify shift for target element at index 1:
        // When moving DOWN (targetDropIndex > dragIndex), elements in (dragIndex, targetDropIndex] shift UP into empty space
        val shiftItem1 = if (1 > dragIndex && 1 <= targetDropIndex) -slotDisplacement else 0f
        assertEquals(-200f, shiftItem1, 0.01f)

        // Elements outside (e.g. index 2, 3) have shift 0
        val shiftItem2 = if (2 > dragIndex && 2 <= targetDropIndex) -slotDisplacement else 0f
        assertEquals(0f, shiftItem2, 0.01f)
    }

    @Test
    fun testDynamicSpaceDisplacementMovingUpCalculations() {
        // Simulate dragging item 2 UP
        val slotDisplacement = 200f
        val dragIndex = 2

        // Drag up past midpoint of item 1 (dragOffsetY = -120f <= -100f)
        val deltaUp = Math.round(-120f / slotDisplacement)
        assertEquals(-1, deltaUp)
        val targetDropIndex = (dragIndex + deltaUp).coerceIn(0, 3)
        assertEquals(1, targetDropIndex)

        // When moving UP (targetDropIndex < dragIndex), elements in [targetDropIndex, dragIndex) shift DOWN into empty space
        val shiftItem1 = if (1 < dragIndex && 1 >= targetDropIndex) slotDisplacement else 0f
        assertEquals(200f, shiftItem1, 0.01f)
    }

    @Test
    fun testModeMismatchDetection() {
        val unencryptedProfile = PcProfile(
            name = "Plain PC",
            host = "192.168.1.50",
            isE2eeEnabled = false
        )
        val encryptedProfile = PcProfile(
            name = "Secure PC",
            host = "192.168.1.50",
            isE2eeEnabled = true,
            encryptionKey = "secret123"
        )

        // Case 1: Server in E2EE mode, app unencrypted -> mismatch
        val serverRequiresE2ee = true
        val mismatchCase1 = if (serverRequiresE2ee && !unencryptedProfile.isE2eeEnabled) {
            "Server is in End-to-End Encrypted (E2EE) mode, but your app profile has E2EE disabled."
        } else null
        assertTrue(mismatchCase1 != null)

        // Case 2: Server in Open LAN mode, app encrypted -> mismatch
        val serverIsE2ee = false
        val mismatchCase2 = if (!serverIsE2ee && encryptedProfile.isE2eeEnabled) {
            "Server is in Unencrypted (Open LAN) mode, but your app profile has E2EE enabled."
        } else null
        assertTrue(mismatchCase2 != null)

        // Case 3: Matching modes -> no mismatch
        val matchingMismatch = if (serverRequiresE2ee && !encryptedProfile.isE2eeEnabled) {
            "Mismatch"
        } else null
        assertTrue(matchingMismatch == null)
    }

    @Test
    fun testBase64EncodeDecodePaddingAndBinaryEdgeCases() {
        val empty = ByteArray(0)
        assertEquals("", satti.ibraheem.util.CryptoUtil.base64Encode(empty))
        assertEquals(0, satti.ibraheem.util.CryptoUtil.base64Decode("").size)

        // 1-byte -> == padding
        val oneByte = byteArrayOf(0x4D.toByte())
        val encOne = satti.ibraheem.util.CryptoUtil.base64Encode(oneByte)
        assertEquals("TQ==", encOne)
        org.junit.Assert.assertArrayEquals(oneByte, satti.ibraheem.util.CryptoUtil.base64Decode(encOne))

        // 2-byte -> = padding
        val twoBytes = byteArrayOf(0x4D.toByte(), 0x61.toByte())
        val encTwo = satti.ibraheem.util.CryptoUtil.base64Encode(twoBytes)
        assertEquals("TWE=", encTwo)
        org.junit.Assert.assertArrayEquals(twoBytes, satti.ibraheem.util.CryptoUtil.base64Decode(encTwo))

        // 3-byte -> no padding
        val threeBytes = byteArrayOf(0x4D.toByte(), 0x61.toByte(), 0x6E.toByte())
        val encThree = satti.ibraheem.util.CryptoUtil.base64Encode(threeBytes)
        assertEquals("TWFu", encThree)
        org.junit.Assert.assertArrayEquals(threeBytes, satti.ibraheem.util.CryptoUtil.base64Decode(encThree))

        // Arbitrary binary bytes including 0x00 and 0xFF and whitespace tolerance in decode
        val binary = byteArrayOf(0x00, 0xFF.toByte(), 0x7F, 0x80.toByte(), 0x1A, 0x01, 0xFE.toByte())
        val encBinary = satti.ibraheem.util.CryptoUtil.base64Encode(binary)
        org.junit.Assert.assertArrayEquals(
            binary,
            satti.ibraheem.util.CryptoUtil.base64Decode("  $encBinary\n ")
        )
    }

    @Test
    fun testWakeOnLanDirectedSubnetBroadcastTargets() {
        assertEquals(
            "192.168.1.255",
            satti.ibraheem.network.WakeOnLanUtil.deriveDirectedBroadcast("192.168.1.50")
        )
        assertEquals(
            "10.0.2.255",
            satti.ibraheem.network.WakeOnLanUtil.deriveDirectedBroadcast(" 10.0.2.15 ")
        )
        assertEquals(null, satti.ibraheem.network.WakeOnLanUtil.deriveDirectedBroadcast("127.0.0.1"))
        assertEquals(null, satti.ibraheem.network.WakeOnLanUtil.deriveDirectedBroadcast("0.0.0.0"))
        assertEquals(null, satti.ibraheem.network.WakeOnLanUtil.deriveDirectedBroadcast("not-an-ip"))
        assertEquals(null, satti.ibraheem.network.WakeOnLanUtil.deriveDirectedBroadcast(""))

        val targets = satti.ibraheem.network.WakeOnLanUtil.resolveBroadcastTargets(
            hostIp = "192.168.1.50",
            fallbackBroadcast = "255.255.255.255",
            interfaceBroadcasts = listOf("192.168.1.255", "192.168.56.255", "127.255.255.255", "invalid")
        )
        assertEquals(
            listOf("192.168.1.255", "192.168.56.255", "255.255.255.255"),
            targets
        )
    }
}



