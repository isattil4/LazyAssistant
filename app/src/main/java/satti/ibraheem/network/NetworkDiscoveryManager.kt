package satti.ibraheem.network

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.OsType
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

class NetworkDiscoveryManager(private val context: Context) {

    companion object {
        const val DISCOVERY_PORT = 5001
        const val DISCOVERY_PROBE_MESSAGE = "LAZYASS_DISCOVERY_PING"
    }

    private fun getBroadcastAddresses(): List<InetAddress> {
        val broadcastList = mutableListOf<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                for (interfaceAddress in networkInterface.interfaceAddresses) {
                    val broadcast = interfaceAddress.broadcast
                    if (broadcast != null) {
                        broadcastList.add(broadcast)
                    }
                }
            }
        } catch (_: Exception) {
        }

        try {
            broadcastList.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }

        return broadcastList.distinct()
    }

    suspend fun scanForPcs(
        timeoutMs: Long = 3500L,
        onPcFound: (DiscoveredPc) -> Unit = {}
    ): List<DiscoveredPc> = withContext(Dispatchers.IO) {
        val foundPcs = mutableMapOf<String, DiscoveredPc>()
        val wifiManager =
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("lazyass_multicast_lock")?.apply {
            setReferenceCounted(true)
        }

        var socket: DatagramSocket? = null
        try {
            try {
                multicastLock?.acquire()
            } catch (_: Exception) {
            }

            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 350
            }

            val probeBytes = DISCOVERY_PROBE_MESSAGE.toByteArray(Charsets.UTF_8)
            val broadcastTargets = getBroadcastAddresses()

            val startTime = System.currentTimeMillis()
            var lastProbeSent = 0L

            val buffer = ByteArray(2048)
            val packet = DatagramPacket(buffer, buffer.size)

            while (isActive && System.currentTimeMillis() - startTime < timeoutMs) {
                val now = System.currentTimeMillis()
                // Periodically transmit UDP broadcast probe packets
                if (now - lastProbeSent >= 1000L) {
                    for (target in broadcastTargets) {
                        try {
                            val sendPacket =
                                DatagramPacket(probeBytes, probeBytes.size, target, DISCOVERY_PORT)
                            socket.send(sendPacket)
                        } catch (_: Exception) {
                        }
                    }
                    lastProbeSent = now
                }

                try {
                    socket.receive(packet)
                    val senderIp = packet.address?.hostAddress ?: continue
                    val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    parseDiscoveredPc(text, senderIp)?.let { pc ->
                        if (!foundPcs.containsKey(pc.ip)) {
                            foundPcs[pc.ip] = pc
                            withContext(Dispatchers.Main) {
                                onPcFound(pc)
                            }
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    // Timeout expected when waiting for UDP datagrams
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            try {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            } catch (_: Exception) {
            }
        }

        foundPcs.values.toList()
    }

    fun getActiveSubnetCandidateHosts(
        subnetPrefixLengthHint: Int = 24,
        excludeHost: String = ""
    ): List<String> {
        val candidates = linkedSetOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                for (ifAddr in iface.interfaceAddresses) {
                    val v4 = ifAddr.address as? Inet4Address ?: continue
                    if (v4.isLoopbackAddress || v4.isLinkLocalAddress) continue
                    val rawPrefix = ifAddr.networkPrefixLength.toInt()
                    val effectivePrefix = if (rawPrefix in 16..30) {
                        rawPrefix
                    } else {
                        subnetPrefixLengthHint.coerceIn(16, 30)
                    }
                    candidates.addAll(computeSubnetCandidateHosts(v4, effectivePrefix, excludeHost))
                }
            }
        } catch (_: Exception) {
        }
        return candidates.toList()
    }

    internal fun computeSubnetCandidateHosts(
        localIp: Inet4Address,
        subnetPrefixLength: Int,
        excludeHost: String = ""
    ): List<String> {
        val addrBytes = localIp.address
        val localInt = ((addrBytes[0].toInt() and 0xFF) shl 24) or
            ((addrBytes[1].toInt() and 0xFF) shl 16) or
            ((addrBytes[2].toInt() and 0xFF) shl 8) or
            (addrBytes[3].toInt() and 0xFF)

        // Cap scan span to at most a /24 neighborhood around localIp (up to 253 hosts)
        val effectivePrefix = subnetPrefixLength.coerceIn(24, 30)
        val hostBits = 32 - effectivePrefix
        val blockSize = 1 shl hostBits
        if (blockSize <= 2) return emptyList()

        val mask = -1 shl hostBits
        val network = localInt and mask
        val broadcast = network or (blockSize - 1)
        val excludeInt = parseIpv4IntOrNull(excludeHost)

        val candidateInts = ArrayList<Int>(blockSize)
        for (offset in 1 until blockSize - 1) {
            val ipInt = network + offset
            if (ipInt != localInt && ipInt != network && ipInt != broadcast && ipInt != excludeInt) {
                candidateInts.add(ipInt)
            }
        }

        // Prioritize DHCP router-adjacent low leases (.2..60) and addresses close to the phone's IP
        candidateInts.sortWith(
            compareBy<Int>(
                { ipInt ->
                    val lastOctet = ipInt and 0xFF
                    when {
                        lastOctet in 2..60 -> 0
                        kotlin.math.abs(ipInt - localInt) <= 32 -> 1
                        else -> 2
                    }
                },
                { ipInt -> kotlin.math.abs(ipInt - localInt) }
            )
        )
        return candidateInts.map { ipInt ->
            "${(ipInt ushr 24) and 0xFF}.${(ipInt ushr 16) and 0xFF}.${(ipInt ushr 8) and 0xFF}.${ipInt and 0xFF}"
        }
    }

    private fun parseIpv4IntOrNull(ip: String): Int? {
        if (ip.isBlank()) return null
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        var acc = 0
        for (part in parts) {
            val octet = part.toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            acc = (acc shl 8) or octet
        }
        return acc
    }

    internal fun parseDiscoveredPc(payload: String, senderIp: String): DiscoveredPc? {
        try {
            val json = JSONObject(payload)
            val service = json.optString("service", "").lowercase()
            val app = json.optString("app", "")
            val isRecognizedService = service == "lazyass" ||
                service == "lazyassistant" ||
                service == "deskpulse" ||
                app.contains("Lazy Assistant", ignoreCase = true)
            if (isRecognizedService) {
                val explicitIp = json.optString("ip", "").trim()
                val targetIp =
                    if (explicitIp.isNotBlank() && explicitIp != "127.0.0.1") explicitIp else senderIp
                val rawHostname = json.optString("hostname", json.optString("name", "")).trim()
                val hostname = if (rawHostname.isNotBlank()) rawHostname else "PC ($targetIp)"
                val osRaw = json.optString("os", "windows").lowercase()
                val osType = when {
                    osRaw.contains("mac") || osRaw.contains("darwin") -> OsType.MACOS
                    osRaw.contains("linux") -> OsType.LINUX
                    else -> OsType.WINDOWS
                }
                val port = json.optInt("port", 5000)
                val authenticated = json.optBoolean("authenticated", false)
                val rawPrefix = json.optInt("subnet_prefix", 24)
                val subnetPrefix = if (rawPrefix in 1..32) rawPrefix else 24
                val serverId = json.optString("server_id", "").trim()

                return DiscoveredPc(
                    ip = targetIp,
                    hostname = hostname,
                    osType = osType,
                    port = port,
                    isAuthenticated = authenticated,
                    subnetPrefixLength = subnetPrefix,
                    serverId = serverId
                )
            }
        } catch (_: Exception) {
        }
        return null
    }
}
