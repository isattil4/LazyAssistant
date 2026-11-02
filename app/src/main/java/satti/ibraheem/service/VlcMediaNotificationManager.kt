package satti.ibraheem.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import satti.ibraheem.MainActivity
import satti.ibraheem.R
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcClient
import satti.ibraheem.viewmodel.DeskPulseViewModel
import android.media.session.PlaybackState as AndroidPlaybackState

object VlcMediaNotificationManager {

    private const val CHANNEL_ID = "vlc_media_playback_channel"
    private const val NOTIFICATION_ID = 2001

    @Volatile
    private var mediaSession: MediaSession? = null

    private fun getOrCreateSession(context: Context): MediaSession {
        mediaSession?.let { return it }
        synchronized(this) {
            mediaSession?.let { return it }
            val session =
                MediaSession(context.applicationContext, "LazyAssistantVlcSession").apply {
                    val callback = object : MediaSession.Callback() {
                        override fun onPlay() {
                            triggerAction(context, VlcMediaReceiver.ACTION_PLAY_PAUSE)
                        }

                        override fun onPause() {
                            triggerAction(context, VlcMediaReceiver.ACTION_PLAY_PAUSE)
                        }

                        override fun onSkipToNext() {
                            triggerAction(context, VlcMediaReceiver.ACTION_NEXT)
                        }

                        override fun onSkipToPrevious() {
                            triggerAction(context, VlcMediaReceiver.ACTION_PREV)
                        }

                        override fun onFastForward() {
                            triggerAction(context, VlcMediaReceiver.ACTION_SEEK_FWD)
                        }

                        override fun onRewind() {
                            triggerAction(context, VlcMediaReceiver.ACTION_SEEK_BACK)
                        }

                        override fun onSeekTo(pos: Long) {
                            val sec = (pos / 1000L).toInt()
                            val vm = DeskPulseViewModel.activeInstance
                            if (vm != null) {
                                val total = vm.uiState.value.vlcStatus.lengthSeconds
                                if (total > 0) {
                                    val pct = (sec.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    vm.vlcSeekPosition(pct)
                                }
                            } else {
                                CoroutineScope(Dispatchers.IO).launch {
                                    try {
                                        val db = AppDatabase.getInstance(context.applicationContext)
                                        val profile =
                                            db.pcProfileDao().getDefaultProfile()?.toDomain()
                                        if (profile != null) {
                                            VlcClient().sendCommand(
                                                profile,
                                                "seek",
                                                mapOf("val" to "$sec")
                                            )
                                        }
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        }
                    }
                    setCallback(callback, Handler(Looper.getMainLooper()))
                    isActive = true
                }
            mediaSession = session
            return session
        }
    }

    private fun triggerAction(context: Context, action: String) {
        val intent = Intent(context, VlcMediaReceiver::class.java).apply {
            this.action = action
        }
        context.sendBroadcast(intent)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "VLC Media Controls",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Media controls for remote VLC media player playback"
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun updateNotification(
        context: Context,
        vlcStatus: VlcStatus,
        profile: PcProfile?,
        seekSeconds: Int
    ) {
        val runnable = Runnable {
            try {
                val nm =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        ?: return@Runnable

                // Stop and cancel notification when media playback is finished or connection is lost
                val isPlaybackFinished = vlcStatus.state == PlaybackState.STOPPED ||
                        (vlcStatus.lengthSeconds > 0 && vlcStatus.timeSeconds >= vlcStatus.lengthSeconds && vlcStatus.state != PlaybackState.PLAYING) ||
                        (vlcStatus.title.isBlank() && vlcStatus.filename.isBlank())

                val isMediaActive = vlcStatus.isConnected &&
                        (vlcStatus.state == PlaybackState.PLAYING || vlcStatus.state == PlaybackState.PAUSED) &&
                        !isPlaybackFinished

                if (!isMediaActive) {
                    cancelNotification(context)
                    return@Runnable
                }

                ensureChannel(context)
                val session = getOrCreateSession(context)
                val isPlaying = vlcStatus.state == PlaybackState.PLAYING

                val title = vlcStatus.title.ifBlank { "VLC Media Player" }
                val artist = when {
                    vlcStatus.artist.isNotBlank() -> vlcStatus.artist
                    profile != null -> "Playing on ${profile.name}"
                    else -> "Remote PC Playback"
                }
                val durationMs = (vlcStatus.lengthSeconds * 1000L).coerceAtLeast(0L)
                val positionMs = (vlcStatus.timeSeconds * 1000L).coerceAtLeast(0L)

                // Sync MediaSession Metadata & PlaybackState for native timeline scrubbing
                val metadata = MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, vlcStatus.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
                    .build()
                session.setMetadata(metadata)

                val stateCode =
                    if (isPlaying) AndroidPlaybackState.STATE_PLAYING else AndroidPlaybackState.STATE_PAUSED
                val playbackState = AndroidPlaybackState.Builder()
                    .setActions(
                        AndroidPlaybackState.ACTION_PLAY or
                                AndroidPlaybackState.ACTION_PAUSE or
                                AndroidPlaybackState.ACTION_PLAY_PAUSE or
                                AndroidPlaybackState.ACTION_SKIP_TO_NEXT or
                                AndroidPlaybackState.ACTION_SKIP_TO_PREVIOUS or
                                AndroidPlaybackState.ACTION_FAST_FORWARD or
                                AndroidPlaybackState.ACTION_REWIND or
                                AndroidPlaybackState.ACTION_SEEK_TO
                    )
                    .setState(
                        stateCode,
                        positionMs,
                        if (isPlaying) vlcStatus.playbackRate else 0f
                    )
                    .build()
                session.setPlaybackState(playbackState)

                // Launch app into VLC tab when user taps the notification
                val contentIntent = PendingIntent.getActivity(
                    context,
                    100,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("navigate_to_vlc", true)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                fun createActionPendingIntent(action: String, requestCode: Int): PendingIntent {
                    val intent = Intent(context, VlcMediaReceiver::class.java).apply {
                        this.action = action
                        putExtra(VlcMediaReceiver.EXTRA_SEEK_SECONDS, seekSeconds)
                    }
                    return PendingIntent.getBroadcast(
                        context,
                        requestCode,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                }

                val actionRewind = Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        context,
                        R.drawable.ic_notif_rewind
                    ),
                    "-${seekSeconds}s",
                    createActionPendingIntent(VlcMediaReceiver.ACTION_SEEK_BACK, 201)
                ).build()

                val actionPrev = Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        context,
                        R.drawable.ic_notif_prev
                    ),
                    "Previous",
                    createActionPendingIntent(VlcMediaReceiver.ACTION_PREV, 202)
                ).build()

                val playPauseIcon =
                    if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                val playPauseText = if (isPlaying) "Pause" else "Play"
                val actionPlayPause = Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(context, playPauseIcon),
                    playPauseText,
                    createActionPendingIntent(VlcMediaReceiver.ACTION_PLAY_PAUSE, 203)
                ).build()

                val actionNext = Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        context,
                        R.drawable.ic_notif_next
                    ),
                    "Next",
                    createActionPendingIntent(VlcMediaReceiver.ACTION_NEXT, 204)
                ).build()

                val actionForward = Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        context,
                        R.drawable.ic_notif_forward
                    ),
                    "+${seekSeconds}s",
                    createActionPendingIntent(VlcMediaReceiver.ACTION_SEEK_FWD, 205)
                ).build()

                val mediaStyle = Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3) // Compact view: Prev, Play/Pause, Next

                val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Notification.Builder(context, CHANNEL_ID)
                } else {
                    @Suppress("DEPRECATION")
                    Notification.Builder(context)
                }.apply {
                    setStyle(mediaStyle)
                    setSmallIcon(R.drawable.ic_vlc_notification)
                    setContentTitle(title)
                    setContentText(artist)
                    setContentIntent(contentIntent)
                    setOngoing(isPlaying)
                    setVisibility(Notification.VISIBILITY_PUBLIC)
                    addAction(actionRewind)
                    addAction(actionPrev)
                    addAction(actionPlayPause)
                    addAction(actionNext)
                    addAction(actionForward)
                }.build()

                nm.notify(NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            Handler(Looper.getMainLooper()).post(runnable)
        }
    }

    fun cancelNotification(context: Context) {
        val runnable = Runnable {
            try {
                val nm =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIFICATION_ID)
                mediaSession?.isActive = false
            } catch (_: Exception) {
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            Handler(Looper.getMainLooper()).post(runnable)
        }
    }
}
