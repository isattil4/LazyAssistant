package satti.ibraheem.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus

internal class VlcPlaybackTicker(
    private val scope: CoroutineScope,
    private val currentStatus: () -> VlcStatus,
    private val advanceSecond: () -> Boolean,
    private val onPlaybackFinished: () -> Unit
) {
    private var tickerJob: Job? = null

    fun syncWithStatus(status: VlcStatus) {
        val shouldTick = status.isConnected &&
            status.state == PlaybackState.PLAYING &&
            status.lengthSeconds > 0

        if (!shouldTick) {
            tickerJob?.cancel()
            tickerJob = null
            return
        }

        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val s = currentStatus()
                if (!s.isConnected || s.state != PlaybackState.PLAYING || s.lengthSeconds <= 0) {
                    break
                }
                val finished = advanceSecond()
                if (finished) {
                    onPlaybackFinished()
                    break
                }
            }
        }
    }
}
