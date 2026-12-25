package satti.ibraheem.network

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.PcProfile
import satti.ibraheem.util.AppLogger
import satti.ibraheem.util.CryptoUtil
import satti.ibraheem.util.EncryptedDiscoveryProbe
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

class NetworkDiscoveryManager(private val context: Context) {

    companion object {
        private const val TAG = "NetworkDiscovery"
        const val DISCOVERY_PORT = 5001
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
        } catch (e: Exception) {
            AppLogger.d(TAG, "Failed enumerating broadcast interfaces: ${e.message}")
        }

        try {
            broadcastList.add(InetAddress.getByName("255.255.255.255"))
        } catch (e: Exception) {
            AppLogger.d(TAG, "Failed resolving limited broadcast address: ${e.message}")
        }

        return broadcastList.distinct()
    }

    suspend fun findMovedPairedPc(
        profile: PcProfile,
        timeoutMs: Long = 2400L
    ): DiscoveredPc? = withContext(Dispatchers.IO) {
        if (profile.discoveryKey.isBlank()) return@withContext null

        val wifiManager =
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("lazyass_multicast_lock")?.apply {
            setReferenceCounted(true)
        }

        var socket: DatagramSocket? = null
        try {
            try {
                multicastLock?.acquire()
            } catch (e: Exception) {
                AppLogger.d(TAG, "Could not acquire multicast lock: ${e.message}")
            }

            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 350
            }

            val broadcastTargets = getBroadcastAddresses()
            if (broadcastTargets.isEmpty()) return@withContext null

            val sentProbes = mutableListOf<EncryptedDiscoveryProbe>()
            val startTime = System.currentTimeMillis()
            var lastProbeSent = 0L

            val buffer = ByteArray(2048)
            val packet = DatagramPacket(buffer, buffer.size)

            while (isActive && System.currentTimeMillis() - startTime < timeoutMs) {
                val now = System.currentTimeMillis()
                if (now - lastProbeSent >= 900L) {
                    val probe = CryptoUtil.buildEncryptedDiscoveryProbe(
                        discoveryKeyHex = profile.discoveryKey,
                        nowMs = now
                    ) ?: return@withContext null
                    sentProbes.add(probe)
                    if (sentProbes.size > 4) {
                        sentProbes.removeAt(0)
                    }
                    for (target in broadcastTargets) {
                        try {
                            val sendPacket = DatagramPacket(
                                probe.packetBytes,
                                probe.packetBytes.size,
                                target,
                                DISCOVERY_PORT
                            )
                            socket.send(sendPacket)
                        } catch (e: Exception) {
                            AppLogger.d(TAG, "UDP discovery send to $target failed: ${e.message}")
                        }
                    }
                    lastProbeSent = now
                }

                try {
                    socket.receive(packet)
                    val senderAddr = packet.address ?: continue
                    if (senderAddr.isAnyLocalAddress ||
                        senderAddr.isLoopbackAddress ||
                        senderAddr.isMulticastAddress
                    ) {
                        continue
                    }
                    val senderIp = senderAddr.hostAddress
                        ?.substringBefore('%')
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && it != "0.0.0.0" && it != "127.0.0.1" }
                        ?: continue

                    for (idx in sentProbes.indices.reversed()) {
                        val probe = sentProbes[idx]
                        val reply = CryptoUtil.parseEncryptedDiscoveryReply(
                            packetBytes = packet.data,
                            packetLength = packet.length,
                            discoveryKeyHex = profile.discoveryKey,
                            lookupId = probe.lookupId,
                            expectedProbeNonce = probe.nonce,
                            expectedServerId = profile.serverId
                        )
                        if (reply != null) {
                            return@withContext DiscoveredPc(
                                ip = senderIp,
                                hostname = profile.name,
                                osType = profile.osType,
                                port = reply.port,
                                isAuthenticated = true,
                                subnetPrefixLength = reply.subnetPrefix,
                                serverId = reply.serverId,
                                useHttps = reply.useHttps
                            )
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    // Timeout expected while waiting for unicast reply
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    AppLogger.d(TAG, "UDP discovery receive error: ${e.message}")
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppLogger.d(TAG, "UDP discovery aborted: ${e.message}")
        } finally {
            try {
                socket?.close()
            } catch (e: Exception) {
                AppLogger.d(TAG, "UDP socket close error: ${e.message}")
            }
            try {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            } catch (e: Exception) {
                AppLogger.d(TAG, "Multicast lock release error: ${e.message}")
            }
        }

        null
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
        } catch (e: Exception) {
            AppLogger.d(TAG, "Subnet interface scan failed: ${e.message}")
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
}
