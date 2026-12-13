package satti.ibraheem

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.VlcClient
import satti.ibraheem.service.BackgroundTimerSyncRunner
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.service.PowerSyncForegroundService
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackgroundTimerSyncTest {

    private lateinit var app: Application
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        PowerScheduleRepository.getInstance(app).clearLocalTimer()
        VlcPlaybackRepository.getInstance(app).setActiveProfile(null, false)
        PowerScheduleNotificationManager.cancelScheduledPowerNotification(app)
        PowerScheduleNotificationManager.cancelVlcEndActionNotification(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        PowerScheduleRepository.getInstance(app).clearLocalTimer()
        VlcPlaybackRepository.getInstance(app).setActiveProfile(null, false)
        PowerScheduleNotificationManager.onBeforeCancelNotification = null
        PowerScheduleNotificationManager.cancelScheduledPowerNotification(app)
        PowerScheduleNotificationManager.cancelVlcEndActionNotification(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun backgroundRunner_sseCancelEvent_clearsTimerAndNotificationWhileBackgrounded() = runBlocking {
        val profile = PcProfile(id = 1L, name = "Desktop", host = "192.168.1.50", agentPort = 5000, useHttps = false)
        val shadowNm = Shadows.shadowOf(notificationManager)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (contentType, body) = when (req.url.encodedPath) {
                    "/status" -> "application/json" to """{"status":"online","device_role":"admin","scheduled_power":{"action":"shutdown","seconds_remaining":900}}"""
                    "/events" -> "text/event-stream" to (
                        "data: {\"version\":1,\"event\":\"initial_state\",\"data\":{\"scheduled_power\":{\"action\":\"shutdown\",\"seconds_remaining\":900}}}\n\n" +
                            "data: {\"version\":2,\"event\":\"power_action\",\"data\":{\"action\":\"cancel\"}}\n\n"
                        )
                    else -> "application/json" to "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()

        val systemRepo = PcSystemRepository(PcCompanionClient(client, client))
        val vlcMediaRepo = VlcMediaRepository(VlcClient(client, client))
        val scheduleRepo = PowerScheduleRepository(app, systemRepo)
        val vlcRepo = VlcPlaybackRepository(app, vlcMediaRepo)
        scheduleRepo.setForegroundUiActive(false)
        scheduleRepo.startScheduledTimer(PowerAction.SHUTDOWN, 900, profile, isSimulated = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))

        val runner = BackgroundTimerSyncRunner(
            powerScheduleRepo = scheduleRepo,
            vlcPlaybackRepo = vlcRepo,
            systemRepo = systemRepo,
            vlcMediaRepo = vlcMediaRepo,
            resolveProfile = { profile },
            resolveIdentity = { "dev-2" to "Second Phone" },
            reconcileIntervalMs = 500L
        )
        runner.runSyncLoop()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNull(scheduleRepo.scheduledState.value.secondsRemaining)
        assertFalse(runner.hasActiveLiveWork())
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
    }

    @Test
    fun backgroundRunner_missedSseCancel_clearsViaStatusReconciliationFallback() = runBlocking {
        val profile = PcProfile(id = 2L, name = "Desktop", host = "192.168.1.51", agentPort = 5000, useHttps = false)
        val shadowNm = Shadows.shadowOf(notificationManager)
        val serverCancelled = AtomicBoolean(false)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (contentType, body) = when (req.url.encodedPath) {
                    "/status" -> {
                        val json = if (serverCancelled.get()) {
                            """{"status":"online","device_role":"admin"}"""
                        } else {
                            """{"status":"online","device_role":"admin","scheduled_power":{"action":"shutdown","seconds_remaining":600}}"""
                        }
                        "application/json" to json
                    }
                    "/events" -> "text/event-stream" to "data: {\"version\":1,\"event\":\"initial_state\",\"data\":{\"scheduled_power\":{\"action\":\"shutdown\",\"seconds_remaining\":600}}}\n\n"
                    else -> "application/json" to "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()

        val systemRepo = PcSystemRepository(PcCompanionClient(client, client))
        val vlcMediaRepo = VlcMediaRepository(VlcClient(client, client))
        val scheduleRepo = PowerScheduleRepository(app, systemRepo)
        val vlcRepo = VlcPlaybackRepository(app, vlcMediaRepo)
        scheduleRepo.startScheduledTimer(PowerAction.SHUTDOWN, 600, profile, isSimulated = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val runner = BackgroundTimerSyncRunner(
            powerScheduleRepo = scheduleRepo,
            vlcPlaybackRepo = vlcRepo,
            systemRepo = systemRepo,
            vlcMediaRepo = vlcMediaRepo,
            resolveProfile = { profile },
            resolveIdentity = { "dev-2" to "Second Phone" },
            reconcileIntervalMs = 50L
        )

        // Simulate remote cancellation happening silently while SSE drops
        serverCancelled.set(true)
        runner.runSyncLoop()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNull(scheduleRepo.scheduledState.value.secondsRemaining)
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER))
    }

    @Test
    fun backgroundRunner_reconcilesCancelledVlcEndActionFromVlcStatus() = runBlocking {
        val profile = PcProfile(id = 3L, name = "Desktop", host = "192.168.1.52", agentPort = 5000, useHttps = false)
        val shadowNm = Shadows.shadowOf(notificationManager)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body = when {
                    req.url.encodedPath == "/status" -> """{"status":"online","device_role":"admin"}"""
                    req.url.encodedPath.startsWith("/vlc/status") -> """{"state":"playing","end_action":{"armed":false,"action":null,"mode":null,"grace_seconds":30}}"""
                    else -> "{}"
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

        val systemRepo = PcSystemRepository(PcCompanionClient(client, client))
        val vlcMediaRepo = VlcMediaRepository(VlcClient(client, client))
        val scheduleRepo = PowerScheduleRepository(app, systemRepo)
        val vlcRepo = VlcPlaybackRepository(app, vlcMediaRepo)
        vlcRepo.setActiveProfile(profile, simulated = false)
        vlcRepo.updateEndActionFromSystemEvent(
            satti.ibraheem.model.VlcEndActionState(
                armed = true,
                action = PowerAction.SLEEP,
                mode = VlcEndActionMode.AFTER_TRACK
            )
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION))

        val runner = BackgroundTimerSyncRunner(
            powerScheduleRepo = scheduleRepo,
            vlcPlaybackRepo = vlcRepo,
            systemRepo = systemRepo,
            vlcMediaRepo = vlcMediaRepo,
            resolveProfile = { profile },
            resolveIdentity = { "dev-2" to "Second Phone" }
        )
        runner.reconcileOnce(profile, "dev-2", "Second Phone")
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse(vlcRepo.vlcStatus.value.endAction.armed)
        assertNull(shadowNm.getNotification(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION))
    }

    @Test
    fun powerSyncForegroundService_attachesForLiveTimer_andDetachesStopsWhenCleared() {
        val profile = PcProfile(id = 5L, name = "Theater PC", host = "192.168.1.55", agentPort = 5000, useHttps = false)
        val sharedRepo = PowerScheduleRepository.getInstance(app)
        sharedRepo.setForegroundUiActive(true)
        sharedRepo.startScheduledTimer(PowerAction.SHUTDOWN, 900, profile, isSimulated = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val controller = Robolectric.buildService(PowerSyncForegroundService::class.java)
            .create()
            .startCommand(0, 0)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)
        assertNotNull(shadowService.lastForegroundNotification)
        assertFalse(shadowService.isStoppedBySelf)

        // Clearing timer (e.g. remote cancel) must detach foreground notification and stop service cleanly
        sharedRepo.clearRemoteTimerIfActive()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(shadowService.isForegroundStopped)
        assertTrue(shadowService.isStoppedBySelf)
        controller.destroy()
    }
}
