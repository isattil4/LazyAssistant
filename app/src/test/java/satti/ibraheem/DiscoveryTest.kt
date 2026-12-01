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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.NetworkDiscoveryManager
import satti.ibraheem.util.CryptoUtil
import satti.ibraheem.util.ProfileBackupUtil
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiscoveryTest {

    @Test
    fun testEncryptedDiscoveryProbeAndReplyRoundtripAndTamperRejection() {
        val keyHex = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff"
        val keyBytes = CryptoUtil.decodeDiscoveryKeyHex(keyHex)
        assertNotNull(keyBytes)

        val nowMs = 1_700_000_100_000L
        val explicitNonce = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
        val probe = CryptoUtil.buildEncryptedDiscoveryProbe(
            discoveryKeyHex = keyHex,
            nowMs = nowMs,
            explicitNonce = explicitNonce
        )
        assertNotNull(probe)
        val built = probe!!
        assertEquals(8, built.lookupId.size)
        assertEquals(12, built.nonce.size)
        assertTrue(built.packetBytes.size >= 8 + 12 + 16 + 2)

        // Verify probe lookup_id matches expected time bucket
        val expectedBucket = (nowMs / 1000L) / CryptoUtil.DISCOVERY_BUCKET_SECONDS
        assertTrue(
            built.lookupId.contentEquals(
                CryptoUtil.computeDiscoveryLookupId(keyBytes!!, expectedBucket)
            )
        )

        // Decrypt probe ciphertext just as server does
        val probeCipher = Cipher.getInstance("AES/GCM/NoPadding")
        probeCipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(128, built.packetBytes.copyOfRange(8, 20))
        )
        probeCipher.updateAAD("lazyass-udp-v1-probe:".toByteArray(Charsets.UTF_8) + built.lookupId)
        val probeJson = JSONObject(
            String(
                probeCipher.doFinal(built.packetBytes.copyOfRange(20, built.packetBytes.size)),
                Charsets.UTF_8
            )
        )
        assertEquals("probe", probeJson.getString("op"))
        assertEquals(nowMs, probeJson.getLong("ts"))

        // Build encrypted server reply and verify client parses it cleanly
        val replyNonce = byteArrayOf(21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32)
        val probeNonceHex = built.nonce.joinToString("") { "%02x".format(it) }
        val replyJson = """{"op":"pong","server_id":"srv-uuid-42","port":5443,"https":true,"subnet_prefix":22,"probe_nonce":"$probeNonceHex","ts":$nowMs}"""
        val replyCipher = Cipher.getInstance("AES/GCM/NoPadding")
        replyCipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(128, replyNonce)
        )
        replyCipher.updateAAD("lazyass-udp-v1-reply:".toByteArray(Charsets.UTF_8) + built.lookupId)
        val replyPacket = replyNonce + replyCipher.doFinal(replyJson.toByteArray(Charsets.UTF_8))

        val parsed = CryptoUtil.parseEncryptedDiscoveryReply(
            packetBytes = replyPacket,
            packetLength = replyPacket.size,
            discoveryKeyHex = keyHex,
            lookupId = built.lookupId,
            expectedProbeNonce = built.nonce,
            expectedServerId = "srv-uuid-42"
        )
        assertNotNull(parsed)
        assertEquals("srv-uuid-42", parsed!!.serverId)
        assertEquals(5443, parsed.port)
        assertTrue(parsed.useHttps)
        assertEquals(22, parsed.subnetPrefix)

        // Tampered ciphertext rejected
        val tampered = replyPacket.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        assertNull(
            CryptoUtil.parseEncryptedDiscoveryReply(
                packetBytes = tampered,
                packetLength = tampered.size,
                discoveryKeyHex = keyHex,
                lookupId = built.lookupId,
                expectedProbeNonce = built.nonce,
                expectedServerId = "srv-uuid-42"
            )
        )

        // Mismatched serverId rejected
        assertNull(
            CryptoUtil.parseEncryptedDiscoveryReply(
                packetBytes = replyPacket,
                packetLength = replyPacket.size,
                discoveryKeyHex = keyHex,
                lookupId = built.lookupId,
                expectedProbeNonce = built.nonce,
                expectedServerId = "srv-other-pc"
            )
        )

        // Mismatched probe nonce rejected
        val wrongNonce = built.nonce.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        assertNull(
            CryptoUtil.parseEncryptedDiscoveryReply(
                packetBytes = replyPacket,
                packetLength = replyPacket.size,
                discoveryKeyHex = keyHex,
                lookupId = built.lookupId,
                expectedProbeNonce = wrongNonce,
                expectedServerId = "srv-uuid-42"
            )
        )

        // Invalid key rejected when building probe
        assertNull(CryptoUtil.buildEncryptedDiscoveryProbe("not-valid-hex"))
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
            .addMigrations(AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7)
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
            assertEquals("", row.discoveryKey)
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
            .addMigrations(AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7)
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
            assertEquals("", row.discoveryKey)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun testRoomMigration6To7AddsDiscoveryKeyAndPreservesRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_6_7.db"
        context.deleteDatabase(dbName)

        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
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
                                `subnetPrefixLength` INTEGER NOT NULL DEFAULT 24,
                                `serverId` TEXT NOT NULL DEFAULT ''
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        openHelper.writableDatabase.use { v6Db ->
            v6Db.execSQL(
                """
                INSERT INTO `pc_profiles` (
                    `id`, `name`, `host`, `agentPort`, `vlcPort`, `vlcPassword`,
                    `macAddress`, `isWolEnabled`, `osType`, `isDefault`,
                    `authToken`, `useHttps`, `role`, `subnetPrefixLength`, `serverId`
                ) VALUES (
                    9, 'Office Rig', '10.0.5.50', 5000, 8080, 'pw',
                    'AA:BB:CC:DD:EE:11', 1, 'WINDOWS', 1,
                    'tok_v6', 1, 'admin', 24, 'srv-v6-99'
                )
                """.trimIndent()
            )
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()

        try {
            val allProfiles = kotlinx.coroutines.runBlocking {
                migratedDb.pcProfileDao().getAllProfiles().first()
            }
            assertEquals(1, allProfiles.size)
            val row = allProfiles.first()
            assertEquals(9L, row.id)
            assertEquals("Office Rig", row.name)
            assertEquals("srv-v6-99", row.serverId)
            assertEquals("", row.discoveryKey)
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
        assertEquals("", parsedLegacy[0].discoveryKey)

        // serverId & discoveryKey round-trip + snake_case fallback in backup JSON
        val dKey = "abcdef0123456789".repeat(4)
        val withIds = listOf(original.first().copy(serverId = "srv-uuid-roundtrip", discoveryKey = dKey))
        val exportedWithIds = ProfileBackupUtil.exportToJson(withIds)
        val parsedWithIds = ProfileBackupUtil.parseFromJson(exportedWithIds).getOrThrow()
        assertEquals("srv-uuid-roundtrip", parsedWithIds.first().serverId)
        assertEquals(dKey, parsedWithIds.first().discoveryKey)

        val snakeCaseBackup = legacyJson.replace(
            "\"useHttps\": true",
            "\"useHttps\": true,\n                  \"server_id\": \"srv-snake-case\",\n                  \"discovery_key\": \"$dKey\""
        )
        val parsedSnake = ProfileBackupUtil.parseFromJson(snakeCaseBackup).getOrThrow()
        assertEquals("srv-snake-case", parsedSnake.first().serverId)
        assertEquals(dKey, parsedSnake.first().discoveryKey)
    }

    @Test
    fun testServerIdInQrAndSubnetCandidatePrioritization() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = NetworkDiscoveryManager(context)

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
