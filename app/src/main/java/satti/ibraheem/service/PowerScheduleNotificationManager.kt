package satti.ibraheem.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import satti.ibraheem.MainActivity
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import java.util.Locale

/**
 * Manages cancellable Android system notifications for:
 * 1) Scheduled PC power timers (Shutdown / Restart with delay)
 * 2) Armed VLC end-of-playback actions (Sleep / Shutdown / Hibernate / Lock after track or playlist)
 */
object PowerScheduleNotificationManager {

    const val CHANNEL_ID = "power_schedule_channel"
    const val CHANNEL_WARNING_ID = "power_schedule_warning_channel"
    const val GROUP_KEY_POWER_SCHEDULE = "satti.ibraheem.GROUP_POWER_SCHEDULE"
    const val NOTIFICATION_ID_GROUP_SUMMARY = 2000
    const val NOTIFICATION_ID_POWER_TIMER = 2002
    const val NOTIFICATION_ID_VLC_END_ACTION = 2003
    const val NOTIFICATION_ID_POWER_WARNING = 2004

    @Volatile
    internal var onBeforeCancelNotification: ((Int) -> Unit)? = null

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            Handler(Looper.getMainLooper()).post(block)
        }
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannel(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_power_schedule),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Active countdowns for scheduled PC shutdowns and VLC finish timers"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun ensureWarningChannel(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_WARNING_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_WARNING_ID,
                context.getString(R.string.notif_channel_power_warning),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Urgent 1-minute warnings before scheduled PC shutdown or restart"
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildContentIntent(context: Context, requestCode: Int, targetExtra: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(targetExtra, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildCancelAction(
        context: Context,
        receiverAction: String,
        requestCode: Int
    ): Notification.Action {
        val intent = Intent(context, PowerScheduleReceiver::class.java).apply {
            action = receiverAction
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_notif_cancel),
            context.getString(R.string.notif_action_cancel),
            pendingIntent
        ).build()
    }

    internal fun formatRemainingDuration(seconds: Int): String {
        val clamped = seconds.coerceAtLeast(0)
        val hours = clamped / 3600
        val mins = (clamped % 3600) / 60
        val secs = clamped % 60
        return when {
            hours > 0 -> String.format(Locale.US, "%dh %02dm", hours, mins)
            mins > 0 -> String.format(Locale.US, "%dm %02ds", mins, secs)
            else -> "${secs}s"
        }
    }

    internal fun buildScheduledPowerNotification(
        context: Context,
        action: PowerAction,
        secondsRemaining: Int,
        pcName: String? = null,
        canCancel: Boolean = true
    ): Notification {
        val appContext = context.applicationContext
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannel(appContext, nm)

        val targetLabel = pcName?.takeIf { it.isNotBlank() } ?: "PC"
        val formatted = formatRemainingDuration(secondsRemaining)
        val title = "${action.title} Scheduled"
        val body = if (canCancel) {
            "$targetLabel • in $formatted — tap Cancel to abort"
        } else {
            "$targetLabel • in $formatted"
        }
        val triggerAtMs = System.currentTimeMillis() + (secondsRemaining * 1000L)

        return createNotificationBuilder(appContext, CHANNEL_ID).apply {
            setSmallIcon(smallIconForPowerAction(action))
            setContentTitle(title)
            setContentText(body)
            setWhen(triggerAtMs)
            setShowWhen(true)
            setUsesChronometer(true)
            setChronometerCountDown(true)
            setOngoing(true)
            setOnlyAlertOnce(true)
            setCategory(Notification.CATEGORY_ALARM)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setContentIntent(buildContentIntent(appContext, 300, "navigate_to_dashboard"))
            if (canCancel) {
                addAction(
                    buildCancelAction(
                        appContext,
                        PowerScheduleReceiver.ACTION_CANCEL_SHUTDOWN,
                        301
                    )
                )
            }
        }.build()
    }

    fun showScheduledPowerNotification(
        context: Context,
        action: PowerAction,
        secondsRemaining: Int,
        pcName: String? = null,
        canCancel: Boolean = true
    ) {
        if (secondsRemaining <= 0) {
            cancelScheduledPowerNotification(context)
            return
        }
        val appContext = context.applicationContext
        runOnMainThread {
            try {
                if (!hasNotificationPermission(appContext)) return@runOnMainThread
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return@runOnMainThread
                val notification = buildScheduledPowerNotification(
                    context = appContext,
                    action = action,
                    secondsRemaining = secondsRemaining,
                    pcName = pcName,
                    canCancel = canCancel
                )
                nm.notify(NOTIFICATION_ID_POWER_TIMER, notification)
                syncGroupSummary(appContext, nm)
            } catch (_: Exception) {
            }
        }
    }

    fun showPreExpirationWarningNotification(
        context: Context,
        action: PowerAction,
        secondsRemaining: Int = 60,
        pcName: String? = null,
        canCancel: Boolean = true
    ) {
        if (secondsRemaining <= 0) return
        val appContext = context.applicationContext
        runOnMainThread {
            try {
                if (!hasNotificationPermission(appContext)) return@runOnMainThread
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return@runOnMainThread
                ensureWarningChannel(appContext, nm)

                val targetLabel = pcName?.takeIf { it.isNotBlank() } ?: "PC"
                val timePhrase = if (secondsRemaining == 60) "1 minute" else formatRemainingDuration(secondsRemaining)
                val title = "${action.title} in $timePhrase"
                val body = if (canCancel) {
                    "$targetLabel will ${action.title.lowercase()} soon — tap Cancel to abort"
                } else {
                    "$targetLabel will ${action.title.lowercase()} soon"
                }
                val triggerAtMs = System.currentTimeMillis() + (secondsRemaining * 1000L)

                @Suppress("DEPRECATION")
                val builder = createNotificationBuilder(appContext, CHANNEL_WARNING_ID, Notification.PRIORITY_HIGH)

                val notification = builder.apply {
                    setSmallIcon(smallIconForPowerAction(action))
                    setContentTitle(title)
                    setContentText(body)
                    setWhen(triggerAtMs)
                    setShowWhen(true)
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                    setAutoCancel(true)
                    setCategory(Notification.CATEGORY_ALARM)
                    setVisibility(Notification.VISIBILITY_PUBLIC)
                    setContentIntent(buildContentIntent(appContext, 304, "navigate_to_dashboard"))
                    if (canCancel) {
                        addAction(
                            buildCancelAction(
                                appContext,
                                PowerScheduleReceiver.ACTION_CANCEL_SHUTDOWN,
                                305
                            )
                        )
                    }
                }.build()

                nm.notify(NOTIFICATION_ID_POWER_WARNING, notification)
                syncGroupSummary(appContext, nm)
            } catch (_: Exception) {
            }
        }
    }

    fun cancelScheduledPowerNotification(context: Context) {
        val appContext = context.applicationContext
        runOnMainThread {
            try {
                onBeforeCancelNotification?.invoke(NOTIFICATION_ID_POWER_TIMER)
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null) {
                    nm.cancel(NOTIFICATION_ID_POWER_TIMER)
                    nm.cancel(NOTIFICATION_ID_POWER_WARNING)
                    syncGroupSummary(appContext, nm)
                }
            } catch (_: Exception) {
            }
        }
    }

    internal fun buildVlcEndActionNotification(
        context: Context,
        endAction: VlcEndActionState,
        pcName: String? = null,
        canCancel: Boolean = true
    ): Notification {
        val appContext = context.applicationContext
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannel(appContext, nm)

        val powerTitle = endAction.action?.title ?: "Sleep"
        val targetLabel = pcName?.takeIf { it.isNotBlank() } ?: "PC"
        val modePhrase = when (endAction.mode) {
            VlcEndActionMode.AFTER_TRACK -> "after current track"
            VlcEndActionMode.AFTER_PLAYLIST -> "after playlist ends"
            null -> "when VLC finishes"
        }
        val countdown = endAction.countdownSecondsRemaining

        val title: String
        val body: String
        if (countdown != null && countdown > 0) {
            title = "VLC Finished: $powerTitle in ${countdown}s"
            body = if (canCancel) {
                "$targetLabel will ${powerTitle.lowercase()} soon — tap Cancel to abort"
            } else {
                "$targetLabel will ${powerTitle.lowercase()} soon"
            }
        } else {
            title = "VLC Finish Timer: $powerTitle"
            val repeatTag = if (!endAction.warning.isNullOrBlank()) " • Repeat/Loop active" else ""
            body = "$targetLabel will ${powerTitle.lowercase()} $modePhrase$repeatTag"
        }

        return createNotificationBuilder(appContext, CHANNEL_ID).apply {
            setSmallIcon(R.drawable.ic_vlc_notification)
            setContentTitle(title)
            setContentText(body)
            if (countdown != null && countdown > 0) {
                setWhen(System.currentTimeMillis() + (countdown * 1000L))
                setShowWhen(true)
                setUsesChronometer(true)
                setChronometerCountDown(true)
            } else {
                setShowWhen(false)
                setUsesChronometer(false)
            }
            setOngoing(true)
            setOnlyAlertOnce(true)
            setCategory(Notification.CATEGORY_STATUS)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setContentIntent(buildContentIntent(appContext, 302, "navigate_to_vlc"))
            if (canCancel) {
                addAction(
                    buildCancelAction(
                        appContext,
                        PowerScheduleReceiver.ACTION_CANCEL_VLC_END_ACTION,
                        303
                    )
                )
            }
        }.build()
    }

    internal fun buildSyncFallbackNotification(context: Context): Notification {
        val appContext = context.applicationContext
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannel(appContext, nm)
        return createNotificationBuilder(appContext, CHANNEL_ID).apply {
            setSmallIcon(R.drawable.ic_notif_lazyass)
            setContentTitle(appContext.getString(R.string.app_name))
            setContentText(appContext.getString(R.string.notif_sync_checking_text))
            setOnlyAlertOnce(true)
            setCategory(Notification.CATEGORY_STATUS)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setContentIntent(buildContentIntent(appContext, 298, "navigate_to_dashboard"))
        }.build()
    }

    fun syncVlcEndActionNotification(
        context: Context,
        endAction: VlcEndActionState,
        pcName: String? = null,
        canCancel: Boolean = true
    ) {
        if (!endAction.armed) {
            cancelVlcEndActionNotification(context)
            return
        }
        val appContext = context.applicationContext
        runOnMainThread {
            try {
                if (!hasNotificationPermission(appContext)) return@runOnMainThread
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return@runOnMainThread
                val notification = buildVlcEndActionNotification(
                    context = appContext,
                    endAction = endAction,
                    pcName = pcName,
                    canCancel = canCancel
                )
                nm.notify(NOTIFICATION_ID_VLC_END_ACTION, notification)
                syncGroupSummary(appContext, nm)
            } catch (_: Exception) {
            }
        }
    }

    fun cancelVlcEndActionNotification(context: Context) {
        val appContext = context.applicationContext
        runOnMainThread {
            try {
                onBeforeCancelNotification?.invoke(NOTIFICATION_ID_VLC_END_ACTION)
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null) {
                    nm.cancel(NOTIFICATION_ID_VLC_END_ACTION)
                    syncGroupSummary(appContext, nm)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun syncGroupSummary(context: Context, nm: NotificationManager) {
        val children = nm.activeNotifications.filter {
            it.id != NOTIFICATION_ID_GROUP_SUMMARY &&
                it.notification.group == GROUP_KEY_POWER_SCHEDULE
        }
        if (children.size < 2) {
            nm.cancel(NOTIFICATION_ID_GROUP_SUMMARY)
            return
        }
        val inbox = Notification.InboxStyle()
        children.sortedBy { it.id }.forEach { sbn ->
            val extras = sbn.notification.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            val line = listOf(title, text).filter { it.isNotEmpty() }.joinToString(" — ")
            if (line.isNotEmpty()) inbox.addLine(line)
        }
        val hasOngoing = children.any { (it.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 }
        val summary = createNotificationBuilder(context, CHANNEL_ID).apply {
            setSmallIcon(R.drawable.ic_notif_lazyass)
            setContentTitle(context.getString(R.string.app_name))
            setContentText(context.getString(R.string.notif_group_summary_text, children.size))
            setStyle(inbox)
            setGroupSummary(true)
            setOngoing(hasOngoing)
            setOnlyAlertOnce(true)
            setCategory(Notification.CATEGORY_STATUS)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setContentIntent(buildContentIntent(context, 299, "navigate_to_dashboard"))
        }.build()
        nm.notify(NOTIFICATION_ID_GROUP_SUMMARY, summary)
    }

    private fun smallIconForPowerAction(action: PowerAction): Int = when (action) {
        PowerAction.RESTART -> R.drawable.ic_qs_restart
        PowerAction.SLEEP -> R.drawable.ic_qs_sleep
        PowerAction.HIBERNATE -> R.drawable.ic_qs_hibernate
        PowerAction.LOCK -> R.drawable.ic_qs_lock
        else -> R.drawable.ic_qs_shutdown
    }

    private fun createNotificationBuilder(
        context: Context,
        channelId: String,
        legacyPriority: Int? = null
    ): Notification.Builder = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Notification.Builder(context, channelId)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
    } else {
        @Suppress("DEPRECATION")
        Notification.Builder(context).apply {
            if (legacyPriority != null) setPriority(legacyPriority)
        }
    }).setGroup(GROUP_KEY_POWER_SCHEDULE)
}
