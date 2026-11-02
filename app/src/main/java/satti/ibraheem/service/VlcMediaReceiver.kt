package satti.ibraheem.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.network.VlcClient
import satti.ibraheem.viewmodel.DeskPulseViewModel

class VlcMediaReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val seekSeconds = intent.getIntExtra(EXTRA_SEEK_SECONDS, 10)

        val vm = DeskPulseViewModel.activeInstance
        if (vm != null) {
            when (action) {
                ACTION_PLAY_PAUSE -> vm.vlcTogglePlayPause()
                ACTION_PREV -> vm.vlcPrevious()
                ACTION_NEXT -> vm.vlcNext()
                ACTION_SEEK_BACK -> vm.vlcSeekDelta(-seekSeconds)
                ACTION_SEEK_FWD -> vm.vlcSeekDelta(seekSeconds)
            }
            return
        }

        // App is not in memory; handle action in background
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getInstance(context.applicationContext)
                val profile = db.pcProfileDao().getDefaultProfile()?.toDomain()
                if (profile != null) {
                    val client = VlcClient()
                    when (action) {
                        ACTION_PLAY_PAUSE -> client.sendCommand(profile, "pl_pause")
                        ACTION_PREV -> client.sendCommand(profile, "pl_previous")
                        ACTION_NEXT -> client.sendCommand(profile, "pl_next")
                        ACTION_SEEK_BACK -> client.sendCommand(
                            profile,
                            "seek",
                            mapOf("val" to "-${seekSeconds}S")
                        )

                        ACTION_SEEK_FWD -> client.sendCommand(
                            profile,
                            "seek",
                            mapOf("val" to "+${seekSeconds}S")
                        )
                    }
                }
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "satti.ibraheem.action.VLC_PLAY_PAUSE"
        const val ACTION_PREV = "satti.ibraheem.action.VLC_PREV"
        const val ACTION_NEXT = "satti.ibraheem.action.VLC_NEXT"
        const val ACTION_SEEK_BACK = "satti.ibraheem.action.VLC_SEEK_BACK"
        const val ACTION_SEEK_FWD = "satti.ibraheem.action.VLC_SEEK_FWD"
        const val EXTRA_SEEK_SECONDS = "extra_seek_seconds"
    }
}
