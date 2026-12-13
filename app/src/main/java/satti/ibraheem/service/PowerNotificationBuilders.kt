package satti.ibraheem.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import satti.ibraheem.MainActivity
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import java.util.Locale

internal object PowerNotificationBuilders {

    fun ensureChannel(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            nm.getNotificationChannel(PowerScheduleNotificationManager.CHANNEL_ID) == null
        ) {
            val channel = NotificationChannel(
                PowerScheduleNotificationManager.CHANNEL_ID,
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

    fun ensureWarningChannel(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            nm.getNotificationChannel(PowerScheduleNotificationManager.CHANNEL_WARNING_ID) == null
        ) {
            val channel = NotificationChannel(
                PowerScheduleNotificationManager.CHANNEL_WARNING_ID,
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

    fun formatRemainingDuration(seconds: Int): String {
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

    fun buildScheduledPowerNotification(
        context: Context,
        action: PowerAction,
        secondsRemaining: Int,
        pcName: String?,
        canCancel: Boolean
    ): Notification {
        val appContext = context.applicationContext
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannel(appContext, nm)

        val targetLabel = pcName?.takeIf { it.isNotBlank() } ?: "PC"
        val formatted = formatRemainingDuration(secondsRemaining)
        val body = if (canCancel) {
            "$targetLabel • in $formatted — tap Cancel to abort"
        } else {
            "$targetLabel • in $formatted"
        }
        val triggerAtMs = System.currentTimeMillis() + (secondsRemaining * 1000L)

        return createNotificationBuilder(appContext, PowerScheduleNotificationManager.CHANNEL_ID).apply {
            setSmallIcon(smallIconForPowerAction(action))
            setContentTitle("${action.title} Scheduled")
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
                addAction(buildCancelAction(appContext, PowerScheduleReceiver.ACTION_CANCEL_SHUTDOWN, 301))
            }
        }.build()
    }

    fun buildPreExpirationWarningNotification(
        context: Context,
        action: PowerAction,
        secondsRemaining: Int,
        pcName: String?,
        canCancel: Boolean
    ): Notification {
        val targetLabel = pcName?.takeIf { it.isNotBlank() } ?: "PC"
        val timePhrase = if (secondsRemaining == 60) "1 minute" else formatRemainingDuration(secondsRemaining)
        val body = if (canCancel) {
            "$targetLabel will ${action.title.lowercase()} soon — tap Cancel to abort"
        } else {
            "$targetLabel will ${action.title.lowercase()} soon"
        }
        val triggerAtMs = System.currentTimeMillis() + (secondsRemaining * 1000L)

        @Suppress("DEPRECATION")
        val builder = createNotificationBuilder(
            context,
            PowerScheduleNotificationManager.CHANNEL_WARNING_ID,
            Notification.PRIORITY_HIGH
        )
        return builder.apply {
            setSmallIcon(smallIconForPowerAction(action))
            setContentTitle("${action.title} in $timePhrase")
            setContentText(body)
            setWhen(triggerAtMs)
            setShowWhen(true)
            setUsesChronometer(true)
            setChronometerCountDown(true)
            setAutoCancel(true)
            setCategory(Notification.CATEGORY_ALARM)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setContentIntent(buildContentIntent(context, 304, "navigate_to_dashboard"))
            if (canCancel) {
                addAction(buildCancelAction(context, PowerScheduleReceiver.ACTION_CANCEL_SHUTDOWN, 305))
            }
        }.build()
    }

    fun buildVlcEndActionNotification(
        context: Context,
        endAction: VlcEndActionState,
        pcName: String?,
        canCancel: Boolean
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

        return createNotificationBuilder(appContext, PowerScheduleNotificationManager.CHANNEL_ID).apply {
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
                addAction(buildCancelAction(appContext, PowerScheduleReceiver.ACTION_CANCEL_VLC_END_ACTION, 303))
            }
        }.build()
    }

    fun buildSyncFallbackNotification(context: Context): Notification {
        val appContext = context.applicationContext
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) ensureChannel(appContext, nm)
        return createNotificationBuilder(appContext, PowerScheduleNotificationManager.CHANNEL_ID).apply {
            setSmallIcon(R.drawable.ic_notif_lazyass)
            setContentTitle(appContext.getString(R.string.app_name))
            setContentText(appContext.getString(R.string.notif_sync_checking_text))
            setOnlyAlertOnce(true)
            setCategory(Notification.CATEGORY_STATUS)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setContentIntent(buildContentIntent(appContext, 298, "navigate_to_dashboard"))
        }.build()
    }

    fun syncGroupSummary(context: Context, nm: NotificationManager) {
        val children = nm.activeNotifications.filter {
            it.id != PowerScheduleNotificationManager.NOTIFICATION_ID_GROUP_SUMMARY &&
                it.notification.group == PowerScheduleNotificationManager.GROUP_KEY_POWER_SCHEDULE
        }
        if (children.size < 2) {
            nm.cancel(PowerScheduleNotificationManager.NOTIFICATION_ID_GROUP_SUMMARY)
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
        val summary = createNotificationBuilder(context, PowerScheduleNotificationManager.CHANNEL_ID).apply {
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
        nm.notify(PowerScheduleNotificationManager.NOTIFICATION_ID_GROUP_SUMMARY, summary)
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
    }).setGroup(PowerScheduleNotificationManager.GROUP_KEY_POWER_SCHEDULE)
}
