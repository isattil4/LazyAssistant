package satti.ibraheem

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.NetworkDiscoveryManager
import satti.ibraheem.util.ProfileBackupUtil

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiscoveryTest {

    @Test
    fun testParseWindowsBeaconPayload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = NetworkDiscoveryManager(context)
        val payload = """
            {
                "service": "lazyass",
                "app": "Lazy Assistant",
                "hostname": "GAMING-RIG-PC",
                "os": "windows",
                "port": 5000,
                "authenticated": false,
                "subnet_prefix": 24,
                "version": "1.0.4"
            }
        """.trimIndent()

        val discovered = manager.parseDiscoveredPc(payload, "192.168.1.150")
        assertNotNull(discovered)
        assertEquals("192.168.1.150", discovered!!.ip)
        assertEquals("GAMING-RIG-PC", discovered.hostname)
        assertEquals(OsType.WINDOWS, discovered.osType)
        assertEquals(5000, discovered.port)
        assertFalse(discovered.isAuthenticated)
        assertEquals(24, discovered.subnetPrefixLength)
    }

    @Test
    fun testParseMacBeaconPayloadWithCustomSubnetPrefix() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = NetworkDiscoveryManager(context)
        val payload = """
            {
                "service": "lazyass",
                "hostname": "John-MacBook-Pro",
                "os": "darwin",
                "port": 5000,
                "authenticated": true,
                "subnet_prefix": 22
            }
        """.trimIndent()

        val discovered = manager.parseDiscoveredPc(payload, "192.168.1.88")
        assertNotNull(discovered)
        assertEquals("192.168.1.88", discovered!!.ip)
        assertEquals("John-MacBook-Pro", discovered.hostname)
        assertEquals(OsType.MACOS, discovered.osType)
        assertTrue(discovered.isAuthenticated)
        assertEquals(22, discovered.subnetPrefixLength)
    }

    @Test
    fun testParseLinuxBeaconPayload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = NetworkDiscoveryManager(context)
        val payload = """
            {
                "service": "lazyass",
                "hostname": "ubuntu-server",
                "os": "linux",
                "port": 5000,
                "authenticated": false,
                "subnet_prefix": 16
            }
        """.trimIndent()

        val discovered = manager.parseDiscoveredPc(payload, "192.168.1.200")
        assertNotNull(discovered)
        assertEquals(OsType.LINUX, discovered!!.osType)
        assertEquals("ubuntu-server", discovered.hostname)
        assertEquals(16, discovered.subnetPrefixLength)
    }

    @Test
    fun testParseBeaconWithExplicitAdapterIpAndInvalidPrefixFallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = NetworkDiscoveryManager(context)
        val payload = """
            {
                "service": "lazyass",
                "hostname": "Office-PC",
                "os": "windows",
                "ip": "10.0.0.45",
                "port": 5000,
                "authenticated": false,
                "subnet_prefix": 99
            }
        """.trimIndent()

        val discovered = manager.parseDiscoveredPc(payload, "10.0.0.255")
        assertNotNull(discovered)
        assertEquals("10.0.0.45", discovered!!.ip)
        assertEquals("Office-PC", discovered.hostname)
        assertEquals(24, discovered.subnetPrefixLength)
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

        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = NetworkDiscoveryManager(context)
        val discovered = manager.parseDiscoveredPc(payload, "192.168.1.255")

        assertNotNull(discovered)
        assertEquals("192.168.1.100", discovered!!.ip)
        assertEquals("PC (192.168.1.100)", discovered.hostname)
        assertEquals(5000, discovered.port)
        assertFalse(discovered.isAuthenticated)
        assertEquals(24, discovered.subnetPrefixLength)
    }

    @Test
    fun testParseGuestAndAdminStandardQrPayloads() {
        val guestJson = """{"type":"lazyass_connection","v":1,"name":"IT09","host":"192.168.100.17","subnet_prefix":23,"port":5000,"https":true,"role":"guest","os":"WINDOWS","ts":1794479834209,"sig":"7a78e70bb442447b3547757ddc4f3c94d60fa243b9d5b25565553aeabfd0a8df"}"""
        val guestPayload = satti.ibraheem.util.QrConnectionPayload.fromString(guestJson)
        assertNotNull(guestPayload)
        assertEquals("IT09", guestPayload!!.name)
        assertEquals("192.168.100.17", guestPayload.host)
        assertEquals(23, guestPayload.subnetPrefixLength)
        assertEquals(5000, guestPayload.port)
        assertEquals("guest", guestPayload.role)
        assertTrue(guestPayload.useHttps)
        assertEquals("WINDOWS", guestPayload.osType)
        assertFalse(guestPayload.isAdmin)
        assertEquals(23, guestPayload.toDomainProfile().subnetPrefixLength)

        val adminJson = """{"type":"lazyass_connection","v":1,"name":"IT09","host":"192.168.100.17","port":5000,"vlc_port":8080,"https":true,"role":"admin","token":"9728deaef6b78923ea5f6cff48731daf6869761ddcb3d333","os":"WINDOWS","ts":1794479854644,"sig":"03191d69f94a40fa9222f3e6f138f92a97dc554a73310bed5e4924d71144142b"}"""
        val adminPayload = satti.ibraheem.util.QrConnectionPayload.fromString(adminJson)
        assertNotNull(adminPayload)
        assertEquals("IT09", adminPayload!!.name)
        assertEquals("192.168.100.17", adminPayload.host)
        assertEquals(24, adminPayload.subnetPrefixLength)
        assertEquals(5000, adminPayload.port)
        assertEquals(8080, adminPayload.vlcPort)
        assertEquals("admin", adminPayload.role)
        assertEquals("9728deaef6b78923ea5f6cff48731daf6869761ddcb3d333", adminPayload.token)
        assertTrue(adminPayload.isAdmin)

        // URI form also preserves subnet_prefix
        val uriPayload = satti.ibraheem.util.QrConnectionPayload.fromString(
            "lazyass://connect?host=10.10.0.5&port=5000&subnet_prefix=20&role=guest"
        )
        assertNotNull(uriPayload)
        assertEquals(20, uriPayload!!.subnetPrefixLength)
    }

    @Test
    fun testRoomMigration4To5PreservesRowsAndAddsSubnetPrefix() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_4_5.db"
        context.deleteDatabase(dbName)

        // Create version 4 schema with legacy isE2eeEnabled and encryptionKey columns
        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `pc_profiles` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `name` TEXT NOT NULL,
                                `host` TEXT NOT NULL,
                                `agentPort` INTEGER NOT NULL,
                                `vlcPort` INTEGER NOT NULL,
                                `vlcPassword` TEXT NOT NULL,
                                `macAddress` TEXT NOT NULL,
                                `isWolEnabled` INTEGER NOT NULL,
                                `osType` TEXT NOT NULL,
                                `isDefault` INTEGER NOT NULL,
                                `authToken` TEXT NOT NULL,
                                `isE2eeEnabled` INTEGER NOT NULL,
                                `encryptionKey` TEXT NOT NULL,
                                `useHttps` INTEGER NOT NULL,
                                `role` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        openHelper.writableDatabase.use { v4Db ->
            v4Db.execSQL(
                """
                INSERT INTO `pc_profiles` (
                    `id`, `name`, `host`, `agentPort`, `vlcPort`, `vlcPassword`,
                    `macAddress`, `isWolEnabled`, `osType`, `isDefault`,
                    `authToken`, `isE2eeEnabled`, `encryptionKey`, `useHttps`, `role`
                ) VALUES (
                    1, 'Studio Workstation', '192.168.10.42', 5000, 8080, 'vlcpass',
                    'AA:BB:CC:DD:EE:FF', 1, 'WINDOWS', 1,
                    'tok_migrated', 1, 'legacy_key', 1, 'admin'
                )
                """.trimIndent()
            )
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            val allProfiles = kotlinx.coroutines.runBlocking {
                migratedDb.pcProfileDao().getAllProfiles().first()
            }
            assertEquals(1, allProfiles.size)
            val row = allProfiles.first()
            assertEquals(1L, row.id)
            assertEquals("Studio Workstation", row.name)
            assertEquals("192.168.10.42", row.host)
            assertEquals("tok_migrated", row.authToken)
            assertEquals("AA:BB:CC:DD:EE:FF", row.macAddress)
            assertEquals(24, row.subnetPrefixLength)
            assertEquals("", row.serverId)
            assertTrue(row.useHttps)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun testRoomMigration5To6AddsServerIdAndPreservesRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_5_6.db"
        context.deleteDatabase(dbName)

        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `pc_profiles` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `name` TEXT NOT NULL,
                                `host` TEXT NOT NULL,
                                `agentPort` INTEGER NOT NULL,
                                `vlcPort` INTEGER NOT NULL,
                                `vlcPassword` TEXT NOT NULL,
                                `macAddress` TEXT NOT NULL,
                                `isWolEnabled` INTEGER NOT NULL,
                                `osType` TEXT NOT NULL,
                                `isDefault` INTEGER NOT NULL,
                                `authToken` TEXT NOT NULL,
                                `useHttps` INTEGER NOT NULL,
                                `role` TEXT NOT NULL,
                                `subnetPrefixLength` INTEGER NOT NULL DEFAULT 24
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        openHelper.writableDatabase.use { v5Db ->
            v5Db.execSQL(
                """
                INSERT INTO `pc_profiles` (
                    `id`, `name`, `host`, `agentPort`, `vlcPort`, `vlcPassword`,
                    `macAddress`, `isWolEnabled`, `osType`, `isDefault`,
                    `authToken`, `useHttps`, `role`, `subnetPrefixLength`
                ) VALUES (
                    7, 'Living Room HTPC', '10.0.1.25', 5000, 8080, 'pw',
                    '11:22:33:44:55:66', 1, 'LINUX', 1,
                    'tok_v5', 1, 'admin', 23
                )
                """.trimIndent()
            )
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            val allProfiles = kotlinx.coroutines.runBlocking {
                migratedDb.pcProfileDao().getAllProfiles().first()
            }
            assertEquals(1, allProfiles.size)
            val row = allProfiles.first()
            assertEquals(7L, row.id)
            assertEquals("Living Room HTPC", row.name)
            assertEquals("10.0.1.25", row.host)
            assertEquals(23, row.subnetPrefixLength)
            assertEquals("", row.serverId)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun testProfileBackupUtilRoundtripAndLegacyDefault() {
        val original = listOf(
            PcProfile(
                name = "Workstation",
                host = "192.168.12.34",
                agentPort = 5000,
                vlcPort = 8080,
                macAddress = "00:11:22:33:44:55",
                osType = OsType.WINDOWS,
                authToken = "tok_123",
                subnetPrefixLength = 22
            )
        )
        val exported = ProfileBackupUtil.exportToJson(original)
        assertFalse(exported.contains("isE2eeEnabled"))
        assertFalse(exported.contains("encryptionKey"))
        val parsed = ProfileBackupUtil.parseFromJson(exported).getOrThrow()
        assertEquals(1, parsed.size)
        assertEquals(22, parsed[0].subnetPrefixLength)
        assertEquals("tok_123", parsed[0].authToken)

        val legacyJson = """
            {
              "app": "Lazy Ass",
              "version": 1,
              "profiles": [
                {
                  "name": "Legacy HTPC",
                  "host": "192.168.1.99",
                  "agentPort": 5000,
                  "vlcPort": 8080,
                  "osType": "LINUX",
                  "authToken": "old_tok",
                  "isE2eeEnabled": true,
                  "encryptionKey": "ignored_key",
                  "useHttps": true
                }
              ]
            }
        """.trimIndent()
        val parsedLegacy = ProfileBackupUtil.parseFromJson(legacyJson).getOrThrow()
        assertEquals(1, parsedLegacy.size)
        assertEquals(24, parsedLegacy[0].subnetPrefixLength)
        assertEquals("Legacy HTPC", parsedLegacy[0].name)
        assertEquals(OsType.LINUX, parsedLegacy[0].osType)
        assertEquals("", parsedLegacy[0].serverId)

        // serverId round-trip + snake_case server_id fallback in backup JSON
        val withServerId = listOf(original.first().copy(serverId = "srv-uuid-roundtrip"))
        val exportedWithSid = ProfileBackupUtil.exportToJson(withServerId)
        val parsedWithSid = ProfileBackupUtil.parseFromJson(exportedWithSid).getOrThrow()
        assertEquals("srv-uuid-roundtrip", parsedWithSid.first().serverId)

        val snakeCaseBackup = legacyJson.replace(
            "\"useHttps\": true",
            "\"useHttps\": true,\n                  \"server_id\": \"srv-snake-case\""
        )
        val parsedSnake = ProfileBackupUtil.parseFromJson(snakeCaseBackup).getOrThrow()
        assertEquals("srv-snake-case", parsedSnake.first().serverId)
    }

    @Test
    fun testServerIdInBeaconQrAndSubnetCandidatePrioritization() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = NetworkDiscoveryManager(context)

        val beaconPayload = """
            {
                "service": "lazyass",
                "server_id": "pc-stable-uuid-99",
                "hostname": "Media-Center",
                "os": "windows",
                "ip": "172.20.10.4",
                "port": 5000,
                "authenticated": true,
                "subnet_prefix": 28
            }
        """.trimIndent()
        val discovered = manager.parseDiscoveredPc(beaconPayload, "172.20.10.15")
        assertNotNull(discovered)
        assertEquals("pc-stable-uuid-99", discovered!!.serverId)
        assertEquals("172.20.10.4", discovered.ip)

        val qrObj = satti.ibraheem.util.QrConnectionPayload(
            name = "Media-Center",
            host = "172.20.10.4",
            port = 5000,
            role = "admin",
            token = "tok_qr",
            serverId = "pc-stable-uuid-99"
        )
        val parsedJsonQr = satti.ibraheem.util.QrConnectionPayload.fromString(qrObj.toJson())
        assertNotNull(parsedJsonQr)
        assertEquals("pc-stable-uuid-99", parsedJsonQr!!.serverId)
        assertEquals("pc-stable-uuid-99", parsedJsonQr.toDomainProfile().serverId)

        val parsedUriQr = satti.ibraheem.util.QrConnectionPayload.fromString(
            "lazyass://connect?host=172.20.10.4&port=5000&role=guest&server_id=pc-uri-uuid"
        )
        assertNotNull(parsedUriQr)
        assertEquals("pc-uri-uuid", parsedUriQr!!.serverId)

        val localIp = java.net.InetAddress.getByName("192.168.50.105") as java.net.Inet4Address
        val candidates = manager.computeSubnetCandidateHosts(
            localIp = localIp,
            subnetPrefixLength = 24,
            excludeHost = "192.168.50.10"
        )
        assertEquals(252, candidates.size) // 254 usable - localIp - excludeHost
        assertFalse(candidates.contains("192.168.50.105"))
        assertFalse(candidates.contains("192.168.50.10"))
        assertFalse(candidates.contains("192.168.50.0"))
        assertFalse(candidates.contains("192.168.50.255"))
        // Low DHCP leases (.2..60) should be prioritized ahead of far upper addresses (.250)
        assertTrue(candidates.indexOf("192.168.50.2") < candidates.indexOf("192.168.50.250"))
        assertTrue(candidates.indexOf("192.168.50.104") < candidates.indexOf("192.168.50.250"))
    }
}
