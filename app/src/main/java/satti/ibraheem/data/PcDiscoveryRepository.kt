package satti.ibraheem.data

import android.content.Context
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.NetworkDiscoveryManager

open class PcDiscoveryRepository(
    context: Context,
    private val discoveryManager: NetworkDiscoveryManager = NetworkDiscoveryManager(context.applicationContext)
) {
    open suspend fun findMovedPairedPc(
        profile: PcProfile,
        timeoutMs: Long = 2400L
    ): DiscoveredPc? {
        return discoveryManager.findMovedPairedPc(profile, timeoutMs)
    }

    open fun getSubnetCandidateHosts(
        subnetPrefixLengthHint: Int = 24,
        excludeHost: String = ""
    ): List<String> {
        return discoveryManager.getActiveSubnetCandidateHosts(subnetPrefixLengthHint, excludeHost)
    }
}
