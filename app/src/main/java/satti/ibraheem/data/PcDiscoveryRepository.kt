package satti.ibraheem.data

import android.content.Context
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.network.NetworkDiscoveryManager

open class PcDiscoveryRepository(
    context: Context,
    private val discoveryManager: NetworkDiscoveryManager = NetworkDiscoveryManager(context.applicationContext)
) {
    open suspend fun scanForPcs(
        timeoutMs: Long = 3500L,
        onPcFound: (DiscoveredPc) -> Unit = {}
    ): List<DiscoveredPc> {
        return discoveryManager.scanForPcs(timeoutMs, onPcFound)
    }

    open fun getSubnetCandidateHosts(
        subnetPrefixLengthHint: Int = 24,
        excludeHost: String = ""
    ): List<String> {
        return discoveryManager.getActiveSubnetCandidateHosts(subnetPrefixLengthHint, excludeHost)
    }
}
