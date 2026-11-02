package satti.ibraheem.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import satti.ibraheem.data.VlcPlaybackRepository

class VlcMediaReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val seekSeconds = intent.getIntExtra(EXTRA_SEEK_SECONDS, 10)
        val playbackRepo = VlcPlaybackRepository.getInstance(context.applicationContext)

        when (action) {
            ACTION_PLAY_PAUSE -> playbackRepo.togglePlayPause()
            ACTION_PREV -> playbackRepo.previous()
            ACTION_NEXT -> playbackRepo.next()
            ACTION_SEEK_BACK -> playbackRepo.seekDelta(-seekSeconds)
            ACTION_SEEK_FWD -> playbackRepo.seekDelta(seekSeconds)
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
