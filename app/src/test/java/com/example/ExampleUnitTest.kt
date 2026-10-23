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
}
