package satti.ibraheem

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.OsType

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiscoveryTest {

    @Test
    fun testParseWindowsBeaconPayload() {
        val payload = """
            {
                "service": "lazyass",
                "app": "Lazy Assistant",
                "hostname": "GAMING-RIG-PC",
                "os": "windows",
                "port": 5000,
                "authenticated": false,
                "e2ee_enabled": false,
                "version": "1.0"
            }
        """.trimIndent()

        val json = JSONObject(payload)
        val service = json.getString("service")
        assertEquals("lazyass", service)

        val hostname = json.getString("hostname")
        val osRaw = json.getString("os").lowercase()
        val osType = when {
            osRaw.contains("mac") || osRaw.contains("darwin") -> OsType.MACOS
            osRaw.contains("linux") -> OsType.LINUX
            else -> OsType.WINDOWS
        }
        val port = json.getInt("port")
        val auth = json.getBoolean("authenticated")
        val e2ee = json.getBoolean("e2ee_enabled")

        val discovered = DiscoveredPc(
            ip = "192.168.1.150",
            hostname = hostname,
            osType = osType,
            port = port,
            isAuthenticated = auth,
            isE2eeEnabled = e2ee
        )

        assertEquals("192.168.1.150", discovered.ip)
        assertEquals("GAMING-RIG-PC", discovered.hostname)
        assertEquals(OsType.WINDOWS, discovered.osType)
        assertEquals(5000, discovered.port)
        assertFalse(discovered.isAuthenticated)
        assertFalse(discovered.isE2eeEnabled)
    }

    @Test
    fun testParseMacBeaconPayload() {
        val payload = """
            {
                "service": "lazyass",
                "hostname": "John-MacBook-Pro",
                "os": "darwin",
                "port": 5000,
                "authenticated": true,
                "e2ee_enabled": true
            }
        """.trimIndent()

        val json = JSONObject(payload)
        val osRaw = json.getString("os").lowercase()
        val osType = when {
            osRaw.contains("mac") || osRaw.contains("darwin") -> OsType.MACOS
            osRaw.contains("linux") -> OsType.LINUX
            else -> OsType.WINDOWS
        }

        val discovered = DiscoveredPc(
            ip = "192.168.1.88",
            hostname = json.getString("hostname"),
            osType = osType,
            port = json.getInt("port"),
            isAuthenticated = json.getBoolean("authenticated"),
            isE2eeEnabled = json.getBoolean("e2ee_enabled")
        )

        assertEquals("192.168.1.88", discovered.ip)
        assertEquals("John-MacBook-Pro", discovered.hostname)
        assertEquals(OsType.MACOS, discovered.osType)
        assertTrue(discovered.isAuthenticated)
        assertTrue(discovered.isE2eeEnabled)
    }

    @Test
    fun testParseLinuxBeaconPayload() {
        val payload = """
            {
                "service": "lazyass",
                "hostname": "ubuntu-server",
                "os": "linux",
                "port": 5000,
                "authenticated": false,
                "e2ee_enabled": false
            }
        """.trimIndent()

        val json = JSONObject(payload)
        val osRaw = json.getString("os").lowercase()
        val osType = when {
            osRaw.contains("mac") || osRaw.contains("darwin") -> OsType.MACOS
            osRaw.contains("linux") -> OsType.LINUX
            else -> OsType.WINDOWS
        }

        val discovered = DiscoveredPc(
            ip = "192.168.1.200",
            hostname = json.getString("hostname"),
            osType = osType,
            port = json.getInt("port"),
            isAuthenticated = false,
            isE2eeEnabled = false
        )

        assertEquals(OsType.LINUX, discovered.osType)
        assertEquals("ubuntu-server", discovered.hostname)
    }

    @Test
    fun testParseBeaconWithExplicitAdapterIp() {
        val payload = """
            {
                "service": "lazyass",
                "hostname": "Office-PC",
                "os": "windows",
                "ip": "10.0.0.45",
                "port": 5000,
                "authenticated": false,
                "e2ee_enabled": false
            }
        """.trimIndent()

        val json = JSONObject(payload)
        val senderSocketIp = "10.0.0.255" // e.g. broadcast or relay IP
        val explicitIp = json.optString("ip", "").trim()
        val targetIp = if (explicitIp.isNotBlank() && explicitIp != "127.0.0.1") explicitIp else senderSocketIp

        val discovered = DiscoveredPc(
            ip = targetIp,
            hostname = json.getString("hostname"),
            osType = OsType.WINDOWS,
            port = json.getInt("port"),
            isAuthenticated = false,
            isE2eeEnabled = false
        )

        assertEquals("10.0.0.45", discovered.ip)
        assertEquals("Office-PC", discovered.hostname)
    }

    @Test
    fun testParseMinimalIpAndPortBeaconPayload() {
        val payload = """
            {
                "service": "lazyass",
                "ip": "192.168.1.100",
                "port": 5000
            }
        """.trimIndent()

        val json = JSONObject(payload)
        val senderSocketIp = "192.168.1.255"
        val explicitIp = json.optString("ip", "").trim()
        val targetIp = if (explicitIp.isNotBlank() && explicitIp != "127.0.0.1") explicitIp else senderSocketIp
        val rawHostname = json.optString("hostname", json.optString("name", "")).trim()
        val hostname = if (rawHostname.isNotBlank()) rawHostname else "PC ($targetIp)"

        val discovered = DiscoveredPc(
            ip = targetIp,
            hostname = hostname,
            osType = OsType.WINDOWS,
            port = json.getInt("port"),
            isAuthenticated = json.optBoolean("authenticated", false),
            isE2eeEnabled = json.optBoolean("e2ee_enabled", false)
        )

        assertEquals("192.168.1.100", discovered.ip)
        assertEquals("PC (192.168.1.100)", discovered.hostname)
        assertEquals(5000, discovered.port)
        assertFalse(discovered.isAuthenticated)
        assertFalse(discovered.isE2eeEnabled)
    }
}
