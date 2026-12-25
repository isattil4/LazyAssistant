package satti.ibraheem.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.util.AppLogger

/**
 * Manages cancellable Android system notifications for:
 * 1) Scheduled PC power timers (Shutdown / Restart with delay)
 * 2) Armed VLC end-of-playback actions (Sleep / Shutdown / Hibernate / Lock after track or playlist)
 */
object PowerScheduleNotificationManager {

    private const val TAG = "PowerScheduleNotif"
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

    internal fun formatRemainingDuration(seconds: Int): String =
        PowerNotificationBuilders.formatRemainingDuration(seconds)

    internal fun buildScheduledPowerNotification(
        context: Context,
        action: PowerAction,
        secondsRemaining: Int,
        pcName: String? = null,
        canCancel: Boolean = true
    ): Notification = PowerNotificationBuilders.buildScheduledPowerNotification(
        context = context,
        action = action,
        secondsRemaining = secondsRemaining,
        pcName = pcName,
        canCancel = canCancel
    )

    internal fun buildVlcEndActionNotification(
        context: Context,
        endAction: VlcEndActionState,
        pcName: String? = null,
        canCancel: Boolean = true
    ): Notification = PowerNotificationBuilders.buildVlcEndActionNotification(
        context = context,
        endAction = endAction,
        pcName = pcName,
        canCancel = canCancel
    )

    internal fun buildSyncFallbackNotification(context: Context): Notification =
        PowerNotificationBuilders.buildSyncFallbackNotification(context)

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
                PowerNotificationBuilders.syncGroupSummary(appContext, nm)
            } catch (e: Exception) {
                AppLogger.d(TAG, "Failed showing scheduled power notification: ${e.message}")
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
                PowerNotificationBuilders.ensureWarningChannel(appContext, nm)
                val notification = PowerNotificationBuilders.buildPreExpirationWarningNotification(
                    context = appContext,
                    action = action,
                    secondsRemaining = secondsRemaining,
                    pcName = pcName,
                    canCancel = canCancel
                )
                nm.notify(NOTIFICATION_ID_POWER_WARNING, notification)
                PowerNotificationBuilders.syncGroupSummary(appContext, nm)
            } catch (e: Exception) {
                AppLogger.d(TAG, "Failed showing pre-expiration warning notification: ${e.message}")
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
                    PowerNotificationBuilders.syncGroupSummary(appContext, nm)
                }
            } catch (e: Exception) {
                AppLogger.d(TAG, "Failed cancelling scheduled power notification: ${e.message}")
            }
        }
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
                PowerNotificationBuilders.syncGroupSummary(appContext, nm)
            } catch (e: Exception) {
                AppLogger.d(TAG, "Failed syncing VLC end-action notification: ${e.message}")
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
                    PowerNotificationBuilders.syncGroupSummary(appContext, nm)
                }
            } catch (e: Exception) {
                AppLogger.d(TAG, "Failed cancelling VLC end-action notification: ${e.message}")
            }
        }
    }
}
