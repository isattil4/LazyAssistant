package satti.ibraheem.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.network.NetworkClientProvider

class PowerScheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        NetworkClientProvider.init(appContext)
        val pendingResult = goAsync()

        fun finishSafely() {
            try {
                pendingResult.finish()
            } catch (_: Exception) {
            }
        }

        when (action) {
            ACTION_CANCEL_SHUTDOWN -> {
                PowerScheduleRepository.getInstance(appContext)
                    .cancelFromNotification { finishSafely() }
            }

            ACTION_CANCEL_VLC_END_ACTION -> {
                VlcPlaybackRepository.getInstance(appContext)
                    .cancelEndActionFromNotification { finishSafely() }
            }

            else -> finishSafely()
        }
    }

    companion object {
        const val ACTION_CANCEL_SHUTDOWN = "satti.ibraheem.action.CANCEL_SCHEDULED_SHUTDOWN"
        const val ACTION_CANCEL_VLC_END_ACTION = "satti.ibraheem.action.CANCEL_VLC_END_ACTION"
    }
}
