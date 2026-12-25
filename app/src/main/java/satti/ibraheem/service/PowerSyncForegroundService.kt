package satti.ibraheem.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.ScheduledPowerState
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.network.TofuCertStore
import satti.ibraheem.util.AppLogger

/**
 * Timer-scoped Foreground Service that keeps SSE + /status reconciliation active ONLY while
 * a live scheduled power action or armed VLC finish timer exists and the UI is backgrounded or
 * closed, stopping itself automatically once no active timer remains.
 */
class PowerSyncForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var powerScheduleRepo: PowerScheduleRepository
    private lateinit var vlcPlaybackRepo: VlcPlaybackRepository
    private lateinit var syncRunner: BackgroundTimerSyncRunner

    private var observerJob: Job? = null
    private var backgroundSyncJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var currentForegroundNotificationId: Int? = null

    override fun onCreate() {
        super.onCreate()
        NetworkClientProvider.init(applicationContext)
        TofuCertStore.init(applicationContext)

        powerScheduleRepo = PowerScheduleRepository.getInstance(applicationContext)
        vlcPlaybackRepo = VlcPlaybackRepository.getInstance(applicationContext)

        syncRunner = BackgroundTimerSyncRunner(
            powerScheduleRepo = powerScheduleRepo,
            vlcPlaybackRepo = vlcPlaybackRepo,
            systemRepo = PcSystemRepository(),
            vlcMediaRepo = VlcMediaRepository(),
            resolveProfile = ::resolveTargetProfile,
            resolveIdentity = {
                val prefs = LazyAssPreferencesRepository.getInstance(applicationContext)
                prefs.getDeviceId() to prefs.getDeviceName()
            }
        )

        PowerScheduleNotificationManager.onBeforeCancelNotification = { cancelingId ->
            if (currentForegroundNotificationId == cancelingId) {
                detachForegroundLocked()
            }
        }

        startObservingState()
        registerNetworkObserver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sched = powerScheduleRepo.scheduledState.value
        val vlc = vlcPlaybackRepo.vlcStatus.value
        val attached = attachForegroundForCurrentState(sched, vlc)
        if (!attached) {
            // Satisfy Android's FGS startForeground contract before stopping if state cleared in transit.
            val fallback = PowerScheduleNotificationManager.buildSyncFallbackNotification(applicationContext)
            startForegroundWithType(NOTIFICATION_ID_SYNC_FALLBACK, fallback)
            detachForegroundAndStop()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLogger.w(TAG, "Foreground service dataSync timeout reached; stopping background sync.")
        detachForegroundAndStop()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterNetworkObserver()
        backgroundSyncJob?.cancel()
        backgroundSyncJob = null
        observerJob?.cancel()
        observerJob = null
        detachForegroundLocked()
        if (PowerScheduleNotificationManager.onBeforeCancelNotification != null) {
            PowerScheduleNotificationManager.onBeforeCancelNotification = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private data class SyncObservation(
        val isUiForeground: Boolean,
        val sched: ScheduledPowerState,
        val endAction: VlcEndActionState,
        val isVlcSimulated: Boolean
    )

    private fun startObservingState() {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            combine(
                powerScheduleRepo.isForegroundUiActive,
                powerScheduleRepo.scheduledState,
                vlcPlaybackRepo.vlcStatus
            ) { isUiForeground, sched, vlc ->
                SyncObservation(
                    isUiForeground = isUiForeground,
                    sched = sched,
                    endAction = vlc.endAction,
                    isVlcSimulated = vlcPlaybackRepo.isSimulatedMode
                )
            }
                .distinctUntilChanged()
                .collectLatest { (isUiForeground, sched, endAction, isVlcSimulated) ->
                    val hasPower = sched.secondsRemaining != null && !sched.isSimulated
                    val hasVlcEnd = endAction.armed && !isVlcSimulated
                    if (!hasPower && !hasVlcEnd) {
                        backgroundSyncJob?.cancel()
                        backgroundSyncJob = null
                        detachForegroundAndStop()
                        return@collectLatest
                    }

                    attachForegroundForCurrentState(sched, endAction, isVlcSimulated)

                    if (isUiForeground) {
                        // Foreground UI owns SSE + heartbeat; pause duplicate background sync.
                        backgroundSyncJob?.cancel()
                        backgroundSyncJob = null
                    } else if (backgroundSyncJob?.isActive != true) {
                        backgroundSyncJob = serviceScope.launch(Dispatchers.IO) {
                            syncRunner.runSyncLoop()
                        }
                    }
                }
        }
    }

    private fun attachForegroundForCurrentState(
        sched: ScheduledPowerState,
        vlc: VlcStatus
    ): Boolean = attachForegroundForCurrentState(sched, vlc.endAction, vlcPlaybackRepo.isSimulatedMode)

    private fun attachForegroundForCurrentState(
        sched: ScheduledPowerState,
        endAction: VlcEndActionState,
        isVlcSimulated: Boolean
    ): Boolean {
        val hasPower = sched.secondsRemaining != null && !sched.isSimulated
        val hasVlcEnd = endAction.armed && !isVlcSimulated
        return when {
            hasPower -> {
                val secs = sched.secondsRemaining ?: return false
                val pcName = sched.profile?.name
                val notification = PowerScheduleNotificationManager.buildScheduledPowerNotification(
                    context = applicationContext,
                    action = sched.action,
                    secondsRemaining = secs,
                    pcName = pcName,
                    canCancel = sched.canCancel
                )
                if (currentForegroundNotificationId != PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER) {
                    startForegroundWithType(PowerScheduleNotificationManager.NOTIFICATION_ID_POWER_TIMER, notification)
                }
                true
            }
            hasVlcEnd -> {
                val pcName = vlcPlaybackRepo.activeProfile?.name
                val notification = PowerScheduleNotificationManager.buildVlcEndActionNotification(
                    context = applicationContext,
                    endAction = endAction,
                    pcName = pcName,
                    canCancel = vlcPlaybackRepo.canCancelEndAction
                )
                if (currentForegroundNotificationId != PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION) {
                    startForegroundWithType(PowerScheduleNotificationManager.NOTIFICATION_ID_VLC_END_ACTION, notification)
                }
                true
            }
            else -> false
        }
    }

    private fun startForegroundWithType(notificationId: Int, notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, notificationId, notification, fgsType)
        currentForegroundNotificationId = notificationId
    }

    private fun detachForegroundLocked() {
        if (currentForegroundNotificationId != null) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            currentForegroundNotificationId = null
        }
    }

    private fun detachForegroundAndStop() {
        detachForegroundLocked()
        stopSelf()
    }

    private suspend fun resolveTargetProfile(): PcProfile? {
        powerScheduleRepo.scheduledState.value.profile?.let { return it }
        return vlcPlaybackRepo.resolveActiveOrDefaultProfile()
    }

    private fun registerNetworkObserver() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!powerScheduleRepo.isForegroundUiActive.value && syncRunner.hasActiveLiveWork()) {
                        serviceScope.launch(Dispatchers.IO) {
                            syncRunner.triggerNetworkReconcile()
                        }
                    }
                }
            }
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            AppLogger.d(TAG, "Failed registering Wi-Fi network callback: ${e.message}")
        }
    }

    private fun unregisterNetworkObserver() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (e: Exception) {
            AppLogger.d(TAG, "Failed unregistering Wi-Fi network callback: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "PowerSyncService"
        private const val NOTIFICATION_ID_SYNC_FALLBACK = 2005

        fun syncServiceState(context: Context) {
            val appContext = context.applicationContext
            val sched = PowerScheduleRepository.getInstance(appContext).scheduledState.value
            val vlcRepo = VlcPlaybackRepository.getInstance(appContext)
            val hasLiveWork = (sched.secondsRemaining != null && !sched.isSimulated) ||
                (vlcRepo.vlcStatus.value.endAction.armed && !vlcRepo.isSimulatedMode)
            val intent = Intent(appContext, PowerSyncForegroundService::class.java)
            try {
                if (hasLiveWork) {
                    ContextCompat.startForegroundService(appContext, intent)
                } else {
                    appContext.stopService(intent)
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Unable to transition PowerSyncForegroundService: ${e.message}")
            }
        }
    }
}
