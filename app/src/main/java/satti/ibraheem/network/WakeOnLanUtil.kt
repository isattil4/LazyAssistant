package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object WakeOnLanUtil {

    internal fun parseIpv4Octets(ip: String): IntArray? {
        val parts = ip.trim().split(".")
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val value = parts[i].toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }

    internal fun deriveDirectedBroadcast(
        hostIp: String,
        subnetPrefixLength: Int = 24
    ): String? {
        val octets = parseIpv4Octets(hostIp) ?: return null
        // Skip unspecified (0.x.x.x) and loopback (127.x.x.x) addresses
        if (octets[0] == 0 || octets[0] == 127) return null
        val prefix = if (subnetPrefixLength in 1..32) subnetPrefixLength else 24
        // /31 (point-to-point RFC 3021) and /32 (host route) have no directed broadcast address
        if (prefix >= 31) return null
        val ipInt = (octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]
        val hostMask = -1 ushr prefix
        val broadcastInt = ipInt or hostMask
        return "${(broadcastInt ushr 24) and 0xFF}.${(broadcastInt ushr 16) and 0xFF}.${(broadcastInt ushr 8) and 0xFF}.${broadcastInt and 0xFF}"
    }

    internal fun resolveBroadcastTargets(
        hostIp: String = "",
        subnetPrefixLength: Int = 24,
        fallbackBroadcast: String = "255.255.255.255",
        interfaceBroadcasts: List<String> = emptyList()
    ): List<String> {
        val targets = LinkedHashSet<String>()

        deriveDirectedBroadcast(hostIp, subnetPrefixLength)?.let { targets.add(it) }

        for (rawBcast in interfaceBroadcasts) {
            val cleaned = rawBcast.trim()
            val octets = parseIpv4Octets(cleaned) ?: continue
            if (octets[0] == 0 || octets[0] == 127) continue
            targets.add(cleaned)
        }

        val fallback = fallbackBroadcast.trim()
        if (fallback.isNotEmpty()) {
            targets.add(fallback)
        }

        return targets.toList()
    }

    private fun getActiveInterfaceBroadcasts(): List<String> {
        val broadcasts = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val netIf = interfaces.nextElement()
                if (!netIf.isUp || netIf.isLoopback) continue
                for (ifAddr in netIf.interfaceAddresses) {
                    val bcast = ifAddr.broadcast
                    if (bcast is Inet4Address) {
                        bcast.hostAddress?.let { broadcasts.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return broadcasts
    }

    suspend fun sendWakeOnLan(
        macAddress: String,
        broadcastIp: String = "255.255.255.255",
        port: Int = 9,
        hostIp: String = "",
        subnetPrefixLength: Int = 24
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanMac = macAddress.replace(":", "").replace("-", "").trim()
            if (cleanMac.length != 12) {
                return@withContext Result.failure(IllegalArgumentException("Invalid MAC address format (expected 12 hex digits)"))
            }

            val macBytes = ByteArray(6)
            for (i in 0 until 6) {
                macBytes[i] = cleanMac.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }

            // Magic Packet: 6 bytes of 0xFF followed by 16 repetitions of the 6-byte target MAC address
            val packetData = ByteArray(6 + 16 * macBytes.size)
            for (i in 0 until 6) {
                packetData[i] = 0xFF.toByte()
            }
            for (i in 0 until 16) {
                System.arraycopy(macBytes, 0, packetData, 6 + i * macBytes.size, macBytes.size)
            }

            val targets = resolveBroadcastTargets(
                hostIp = hostIp,
                subnetPrefixLength = subnetPrefixLength,
                fallbackBroadcast = broadcastIp,
                interfaceBroadcasts = getActiveInterfaceBroadcasts()
            )
            if (targets.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No broadcast targets available for Wake-on-LAN"))
            }

            val sentTargets = mutableListOf<String>()
            var lastException: Exception? = null
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for (target in targets) {
                    try {
                        val address = InetAddress.getByName(target)
                        val packet = DatagramPacket(packetData, packetData.size, address, port)
                        socket.send(packet)
                        sentTargets.add(target)
                    } catch (e: Exception) {
                        lastException = e
                    }
                }
            }

            if (sentTargets.isEmpty()) {
                Result.failure(lastException ?: IllegalStateException("Failed to send Wake-on-LAN packet"))
            } else {
                Result.success("Wake-on-LAN magic packet sent to $macAddress (${sentTargets.joinToString(", ")})")
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
