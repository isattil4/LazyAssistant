package satti.ibraheem

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.VlcClient
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.service.PowerScheduleReceiver
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PowerScheduleNotificationTest {

    private lateinit var app: Application
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        PowerScheduleNotificationManager.cancelScheduledPowerNotification(app)
        PowerScheduleNotificationManager.cancelVlcEndActionNotification(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        PowerScheduleNotificationManager.cancelScheduledPowerNotification(app)
        PowerScheduleNotificationManager.cancelVlcEndActionNotification(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun scheduledShutdownNotification_showsCancelButton_andDismissesOnCancel() {
        val shadowNm = Shadows.shadowOf(notificationManager)

        PowerScheduleNotificationManager.showScheduledPowerNotification(
            context = app,
            action = PowerAction.SHUTDOWN,
            secondsRemaining = 900,
            pcName = "Living Room PC"
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val posted = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER)
        assertNotNull("Expected scheduled shutdown notification", posted)
        assertEquals(
            "Shutdown Scheduled",
            posted!!.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )
        val content = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        assertTrue("Expected PC name and duration in body: $content", content.contains("Living Room PC") && content.contains("15m 00s"))

        val actions = posted.actions
        assertNotNull(actions)
        assertEquals(1, actions!!.size)
        assertEquals("Cancel", actions[0].title.toString())

        val cancelIntent = Shadows.shadowOf(actions[0].actionIntent).savedIntent
        assertEquals(PowerScheduleReceiver.ACTION_CANCEL_SHUTDOWN, cancelIntent.action)

        PowerScheduleNotificationManager.cancelScheduledPowerNotification(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
    }

    @Test
    fun vlcEndActionNotification_showsArmedAndCountdownStates_withCancelButton() {
        val shadowNm = Shadows.shadowOf(notificationManager)

        PowerScheduleNotificationManager.syncVlcEndActionNotification(
            context = app,
            endAction = VlcEndActionState(
                armed = true,
                action = PowerAction.SLEEP,
                mode = VlcEndActionMode.AFTER_PLAYLIST,
                warning = "Loop is enabled"
            ),
            pcName = "Bedroom PC"
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val armedNotif = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION)
        assertNotNull(armedNotif)
        assertEquals(
            "VLC Finish Timer: Sleep",
            armedNotif!!.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )
        val armedText = armedNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        assertTrue(armedText.contains("after playlist ends"))
        assertTrue(armedText.contains("Repeat/Loop active"))
        assertEquals("Cancel", armedNotif.actions!![0].title.toString())

        val cancelIntent = Shadows.shadowOf(armedNotif.actions!![0].actionIntent).savedIntent
        assertEquals(PowerScheduleReceiver.ACTION_CANCEL_VLC_END_ACTION, cancelIntent.action)

        PowerScheduleNotificationManager.syncVlcEndActionNotification(
            context = app,
            endAction = VlcEndActionState(
                armed = true,
                action = PowerAction.SHUTDOWN,
                mode = VlcEndActionMode.AFTER_TRACK,
                countdownSecondsRemaining = 24
            ),
            pcName = "Bedroom PC"
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val countdownNotif = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION)
        assertNotNull(countdownNotif)
        assertEquals(
            "VLC Finished: Shutdown in 24s",
            countdownNotif!!.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )

        PowerScheduleNotificationManager.syncVlcEndActionNotification(
            context = app,
            endAction = VlcEndActionState(armed = false),
            pcName = "Bedroom PC"
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION))
    }

    @Test
    fun repositoryNotificationCancel_hitsServerAndClearsNotifications() = runBlocking {
        val paths = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                paths.add(req.url.encodedPath)
                val body = when (req.url.encodedPath) {
                    "/vlc/end-action" -> """{"status":"armed","end_action":{"armed":true,"action":"sleep","mode":"after_track","grace_seconds":30,"countdown_remaining":null,"warning":""}}"""
                    "/vlc/end-action/cancel" -> """{"status":"cancelled","end_action":{"armed":false,"action":null,"mode":null,"grace_seconds":30,"countdown_remaining":null,"warning":""}}"""
                    else -> """{"result":"cancelled"}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val profile = PcProfile(
            id = 1L,
            name = "Media PC",
            host = "192.168.1.40",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "admin_tok",
            useHttps = false
        )

        val shadowNm = Shadows.shadowOf(notificationManager)

        // 1. Scheduled shutdown via PowerScheduleRepository -> cancel from notification
        val scheduleRepo = PowerScheduleRepository(app, PcSystemRepository(PcCompanionClient(client, client)))
        scheduleRepo.startScheduledTimer(PowerAction.SHUTDOWN, 1800, profile, isSimulated = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
        assertEquals(1800, scheduleRepo.scheduledState.value.secondsRemaining)

        var shutdownCancelled = false
        scheduleRepo.cancelFromNotification { shutdownCancelled = true }
        val deadline1 = System.currentTimeMillis() + 3000L
        while (!shutdownCancelled && System.currentTimeMillis() < deadline1) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(shutdownCancelled)
        assertNull(scheduleRepo.scheduledState.value.secondsRemaining)
        assertTrue(paths.contains("/power/cancel"))
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))

        // 2. Armed VLC end action via VlcPlaybackRepository -> cancel from notification
        val vlcRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client, client)))
        vlcRepo.setActiveProfile(profile, simulated = false)
        vlcRepo.armEndAction(PowerAction.SLEEP, VlcEndActionMode.AFTER_TRACK)
        val deadline2 = System.currentTimeMillis() + 3000L
        while (!vlcRepo.vlcStatus.value.endAction.armed && System.currentTimeMillis() < deadline2) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(vlcRepo.vlcStatus.value.endAction.armed)
        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION))

        var vlcEndCancelled = false
        vlcRepo.cancelEndActionFromNotification { vlcEndCancelled = true }
        val deadline3 = System.currentTimeMillis() + 3000L
        while (!vlcEndCancelled && System.currentTimeMillis() < deadline3) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(vlcEndCancelled)
        assertFalse(vlcRepo.vlcStatus.value.endAction.armed)
        assertTrue(paths.contains("/vlc/end-action/cancel"))
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION))
    }

    @Test
    fun receiver_dispatchesSimulatedCancelActionsCleanly() {
        val shadowNm = Shadows.shadowOf(notificationManager)
        val schedRepo = PowerScheduleRepository.getInstance(app)
        schedRepo.startScheduledTimer(PowerAction.SHUTDOWN, 900, null, isSimulated = true)

        val vlcRepo = VlcPlaybackRepository.getInstance(app)
        vlcRepo.setActiveProfile(null, simulated = true)
        vlcRepo.armEndAction(PowerAction.SLEEP, VlcEndActionMode.AFTER_PLAYLIST)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION))

        val receiver = PowerScheduleReceiver()
        receiver.onReceive(app, Intent(PowerScheduleReceiver.ACTION_CANCEL_SHUTDOWN))
        receiver.onReceive(app, Intent(PowerScheduleReceiver.ACTION_CANCEL_VLC_END_ACTION))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNull(schedRepo.scheduledState.value.secondsRemaining)
        assertFalse(vlcRepo.vlcStatus.value.endAction.armed)
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION))

        // Reset singleton simulation state
        vlcRepo.setActiveProfile(null, simulated = false)
    }

    @Test
    fun preExpirationWarningNotification_firesAtThresholdForLongTimers_andSkipsShortTimers() {
        val shadowNm = Shadows.shadowOf(notificationManager)
        val repo = PowerScheduleRepository(app, PcSystemRepository())

        var longWarningCount = 0
        repo.startScheduledTimer(
            action = PowerAction.SHUTDOWN,
            initialSeconds = 62,
            profile = null,
            isSimulated = true,
            preWarningThresholdSeconds = 60,
            tickIntervalMs = 15L,
            onPreExpirationWarning = { longWarningCount++ }
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_WARNING))

        val deadline = System.currentTimeMillis() + 3000L
        while (longWarningCount == 0 && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, longWarningCount)
        val warningNotif = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_WARNING)
        assertNotNull("Expected high-priority pre-expiration warning notification", warningNotif)
        assertEquals(
            "Shutdown in 1 minute",
            warningNotif!!.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )
        assertEquals("Cancel", warningNotif.actions!![0].title.toString())

        // Clearing timer must clear both scheduled and warning notifications
        repo.clearLocalTimer()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_WARNING))

        // Short timer (<= 60s) must not emit pre-expiration warning
        var shortWarningCount = 0
        var shortExpired = false
        repo.startScheduledTimer(
            action = PowerAction.RESTART,
            initialSeconds = 3,
            profile = null,
            isSimulated = true,
            preWarningThresholdSeconds = 60,
            tickIntervalMs = 10L,
            onPreExpirationWarning = { shortWarningCount++ },
            onExpired = { shortExpired = true }
        )
        val deadline2 = System.currentTimeMillis() + 3000L
        while (!shortExpired && System.currentTimeMillis() < deadline2) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(shortExpired)
        assertEquals(0, shortWarningCount)
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_WARNING))
    }

    @Test
    fun scheduledPowerNotification_whenGuestCannotCancel_omitsCancelActionAndPreservesTimer() {
        val shadowNm = Shadows.shadowOf(notificationManager)

        PowerScheduleNotificationManager.showScheduledPowerNotification(
            context = app,
            action = PowerAction.RESTART,
            secondsRemaining = 600,
            pcName = "Living Room PC",
            canCancel = false
        )
        PowerScheduleNotificationManager.showPreExpirationWarningNotification(
            context = app,
            action = PowerAction.RESTART,
            secondsRemaining = 60,
            pcName = "Living Room PC",
            canCancel = false
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val timerNotif = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER)
        assertNotNull(timerNotif)
        assertEquals("Restart Scheduled", timerNotif!!.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        val timerText = timerNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        assertFalse("Guest timer notification should not mention Cancel: $timerText", timerText.contains("Cancel"))
        assertTrue("Guest timer notification should have no action buttons", timerNotif.actions.isNullOrEmpty())

        val warnNotif = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_WARNING)
        assertNotNull(warnNotif)
        val warnText = warnNotif!!.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        assertFalse("Guest warning notification should not mention Cancel: $warnText", warnText.contains("Cancel"))
        assertTrue("Guest warning notification should have no action buttons", warnNotif.actions.isNullOrEmpty())

        val guestProfile = PcProfile(
            id = 2L,
            name = "Media PC",
            host = "192.168.1.40",
            agentPort = 5000,
            authToken = "guest_tok",
            role = "guest",
            useHttps = false
        )
        val repo = PowerScheduleRepository(app, PcSystemRepository())
        repo.startScheduledTimer(PowerAction.SHUTDOWN, 300, guestProfile, isSimulated = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse(repo.scheduledState.value.canCancel)
        var callbackInvoked = false
        repo.cancelFromNotification { callbackInvoked = true }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(callbackInvoked)
        assertNotNull("Guest cancel attempt must not clear local timer", repo.scheduledState.value.secondsRemaining)
        repo.clearLocalTimer()
    }

    @Test
    fun vlcEndActionNotification_whenGuestCannotCancel_omitsCancelActionAndPreservesArmedState() {
        val shadowNm = Shadows.shadowOf(notificationManager)

        PowerScheduleNotificationManager.syncVlcEndActionNotification(
            context = app,
            endAction = VlcEndActionState(
                armed = true,
                action = PowerAction.SHUTDOWN,
                mode = VlcEndActionMode.AFTER_TRACK,
                countdownSecondsRemaining = 19
            ),
            pcName = "Living Room PC",
            canCancel = false
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val notif = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION)
        assertNotNull(notif)
        val bodyText = notif!!.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        assertFalse("Guest VLC notification must not mention Cancel: $bodyText", bodyText.contains("Cancel"))
        assertTrue("Guest VLC notification must omit action buttons", notif.actions.isNullOrEmpty())

        val paths = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                paths.add(req.url.encodedPath)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val guestProfile = PcProfile(
            id = 9L,
            name = "Media PC",
            host = "192.168.1.40",
            agentPort = 5000,
            authToken = "guest_tok",
            role = "guest",
            useHttps = false
        )
        val vlcRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client, client)))
        vlcRepo.setActiveProfile(guestProfile, simulated = false)
        vlcRepo.updateEndActionFromSystemEvent(
            VlcEndActionState(
                armed = true,
                action = PowerAction.SHUTDOWN,
                mode = VlcEndActionMode.AFTER_TRACK,
                graceSeconds = 30
            )
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse(vlcRepo.canCancelEndAction)
        var callbackInvoked = false
        vlcRepo.cancelEndActionFromNotification { callbackInvoked = true }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(callbackInvoked)
        assertTrue("Guest cancel attempt must not clear armed VLC end action", vlcRepo.vlcStatus.value.endAction.armed)
        assertFalse("Guest cancel attempt must not call /vlc/end-action/cancel", paths.contains("/vlc/end-action/cancel"))
    }

    @Test
    fun consolidatedNotifications_postGroupSummaryWithLazyAssIcon_andDismissSummaryWhenSingleRemains() {
        val shadowNm = Shadows.shadowOf(notificationManager)

        PowerScheduleNotificationManager.showScheduledPowerNotification(
            context = app,
            action = PowerAction.SHUTDOWN,
            secondsRemaining = 900,
            pcName = "IT09"
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Single notification does not need a group summary
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_GROUP_SUMMARY))

        // Posting a second notification in the same group triggers explicit summary with ic_notif_lazyass
        PowerScheduleNotificationManager.showPreExpirationWarningNotification(
            context = app,
            action = PowerAction.SHUTDOWN,
            secondsRemaining = 60,
            pcName = "IT09"
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val summary = shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_GROUP_SUMMARY)
        assertNotNull("Expected consolidated group summary notification", summary)
        assertEquals(R.drawable.ic_notif_lazyass, summary!!.smallIcon.resId)
        assertEquals(PowerScheduleNotificationManager.GROUP_KEY_POWER_SCHEDULE, summary.group)
        assertTrue((summary.flags and Notification.FLAG_GROUP_SUMMARY) != 0)
        assertEquals("2 active timers & alerts", summary.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        // Cancelling scheduled notifications removes summary as well
        PowerScheduleNotificationManager.cancelScheduledPowerNotification(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_GROUP_SUMMARY))
    }

    @Test
    fun adaptiveIcon_monochromeIsVectorDrawable_andReconcileRemoteTimerClearsStaleNotification() {
        val launcherDrawable = app.getDrawable(R.mipmap.ic_launcher) as? android.graphics.drawable.AdaptiveIconDrawable
        val roundDrawable = app.getDrawable(R.mipmap.ic_launcher_round) as? android.graphics.drawable.AdaptiveIconDrawable
        assertNotNull("Expected AdaptiveIconDrawable for ic_launcher", launcherDrawable)
        assertNotNull("Expected AdaptiveIconDrawable for ic_launcher_round", roundDrawable)
        assertTrue(
            "Monochrome layer must be a transparent VectorDrawable so consolidated status-bar icons are not opaque rectangles",
            launcherDrawable!!.monochrome is android.graphics.drawable.VectorDrawable
        )
        assertTrue(
            "Round monochrome layer must be a VectorDrawable",
            roundDrawable!!.monochrome is android.graphics.drawable.VectorDrawable
        )

        val shadowNm = Shadows.shadowOf(notificationManager)
        val profile = PcProfile(id = 4L, name = "Desk PC", host = "192.168.1.44", agentPort = 5000, useHttps = false)
        val repo = PowerScheduleRepository(app, PcSystemRepository())

        repo.reconcileRemoteTimer(PowerAction.SHUTDOWN, 900, profile, canCancel = true)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(900, repo.scheduledState.value.secondsRemaining)
        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))

        // Within +/-3s drift for the same action preserves timer cleanly
        repo.reconcileRemoteTimer(PowerAction.SHUTDOWN, 898, profile, canCancel = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(900, repo.scheduledState.value.secondsRemaining)
        assertFalse(repo.scheduledState.value.canCancel)

        // Null from server /status clears stale local timer & notification
        repo.reconcileRemoteTimer(null, null, profile, canCancel = true)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(repo.scheduledState.value.secondsRemaining)
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
    }
}
