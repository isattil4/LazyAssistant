package satti.ibraheem.data

import android.content.Context
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.network.NetworkDiscoveryManager

class PcDiscoveryRepository(
    context: Context,
    private val discoveryManager: NetworkDiscoveryManager = NetworkDiscoveryManager(context.applicationContext)
) {
    suspend fun scanForPcs(
        timeoutMs: Long = 3500L,
        onPcFound: (DiscoveredPc) -> Unit = {}
    ): List<DiscoveredPc> {
        return discoveryManager.scanForPcs(timeoutMs, onPcFound)
    }
}
