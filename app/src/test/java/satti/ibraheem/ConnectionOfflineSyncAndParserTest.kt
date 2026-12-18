package satti.ibraheem

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcCommandDispatcher
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.data.VlcSessionHost
import satti.ibraheem.data.VlcStatusMerger
import satti.ibraheem.data.VlcStreamManager
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.SystemBroadcastEvent
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.CompanionStatusResult
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.VlcClient
import satti.ibraheem.network.VlcJsonParser
import satti.ibraheem.viewmodel.DemoTelemetryCoordinator
import satti.ibraheem.viewmodel.DevicePairingCoordinator
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus
import satti.ibraheem.viewmodel.SystemStreamController
import satti.ibraheem.viewmodel.applyConnectionStatusResult
import satti.ibraheem.viewmodel.applySystemEventToState
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConnectionOfflineSyncAndParserTest {

    private val testProfile = PcProfile(
        id = 10L,
        name = "Desktop",
        host = "192.168.100.32",
        agentPort = 5000,
        vlcPort = 8080,
        authToken = "tok-1",
        useHttps = true
    )

    @Test
    fun applyConnectionStatusResult_marksVlcOfflineImmediately_whenCompanionIsOffline() {
        val current = LazyAssUiState(
            selectedProfile = testProfile,
            isCompanionOnline = true,
            isVlcOnline = true,
            vlcLatencyMs = 108L,
            vlcStatus = VlcStatus(
                isConnected = true,
                latencyMs = 108L,
                state = PlaybackState.PLAYING,
                title = "Movie.mkv"
            )
        )
        val offlineCompanion = CompanionStatusResult(isOnline = false)
        val staleOnlineVlc = VlcStatus(isConnected = true, latencyMs = 108L, state = PlaybackState.PLAYING)

        val updated = applyConnectionStatusResult(
            current = current,
            targetProfile = testProfile,
            statusResult = offlineCompanion,
            vlcRes = staleOnlineVlc,
            vlcStreamAlreadyActive = true
        )

        assertFalse(updated.isCompanionOnline)
        assertFalse(updated.isVlcOnline)
        assertFalse(updated.vlcStatus.isConnected)
        assertNull(updated.vlcLatencyMs)
        assertNull(updated.vlcStatus.latencyMs)
        assertEquals(OverallConnectionStatus.OFFLINE, updated.overallStatus)
    }

    @Test
    fun applySystemEventToState_triggersImmediatePowerOff_onHibernateSleepAndImmediateShutdown() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = VlcPlaybackRepository(app)
        val uiState = MutableStateFlow(LazyAssUiState(selectedProfile = testProfile, isCompanionOnline = true))

        var immediateOffCalls = 0
        var scheduledCalls = 0
        var cancelledCalls = 0

        listOf("hibernate", "sleep", "shutdown", "restart").forEach { actionName ->
            applySystemEventToState(
                event = SystemBroadcastEvent(
                    version = 10L + immediateOffCalls,
                    event = "power_action",
                    powerAction = actionName,
                    powerDelaySeconds = 0
                ),
                lastKnownStateVersion = 0L,
                uiState = uiState,
                vlcPlaybackRepo = repo,
                onPowerTimerScheduled = { _, _ -> scheduledCalls++ },
                onPowerTimerCancelled = { cancelledCalls++ },
                onRefreshConnectedClients = {},
                onImmediatePowerOff = { immediateOffCalls++ }
            )
        }
        assertEquals(4, immediateOffCalls)
        assertEquals(0, scheduledCalls)
        assertEquals(0, cancelledCalls)

        // Delayed shutdown schedules countdown instead of forcing immediate offline
        applySystemEventToState(
            event = SystemBroadcastEvent(
                version = 20L,
                event = "power_action",
                powerAction = "shutdown",
                powerDelaySeconds = 60
            ),
            lastKnownStateVersion = 13L,
            uiState = uiState,
            vlcPlaybackRepo = repo,
            onPowerTimerScheduled = { _, _ -> scheduledCalls++ },
            onPowerTimerCancelled = { cancelledCalls++ },
            onRefreshConnectedClients = {},
            onImmediatePowerOff = { immediateOffCalls++ }
        )
        assertEquals(4, immediateOffCalls)
        assertEquals(1, scheduledCalls)

        // initial_state should not misfire immediate power-off
        applySystemEventToState(
            event = SystemBroadcastEvent(
                version = 21L,
                event = "initial_state",
                powerAction = "hibernate",
                powerDelaySeconds = 0
            ),
            lastKnownStateVersion = 20L,
            uiState = uiState,
            vlcPlaybackRepo = repo,
            onPowerTimerScheduled = { _, _ -> scheduledCalls++ },
            onPowerTimerCancelled = { cancelledCalls++ },
            onRefreshConnectedClients = {},
            onImmediatePowerOff = { immediateOffCalls++ }
        )
        assertEquals(4, immediateOffCalls)
    }

    @Test
    fun vlcPlaybackRepository_markDisconnected_clearsConnectedAndLatency() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = VlcPlaybackRepository(app)
        repo.updateStatus(
            VlcStatus(
                isConnected = true,
                latencyMs = 42L,
                state = PlaybackState.PLAYING,
                title = "Active Video"
            )
        )
        assertTrue(repo.vlcStatus.value.isConnected)
        assertEquals(42L, repo.vlcStatus.value.latencyMs)

        repo.markDisconnected()

        assertFalse(repo.vlcStatus.value.isConnected)
        assertNull(repo.vlcStatus.value.latencyMs)
    }

    @Test
    fun vlcJsonParser_parseStreamKeyNumber_fastPathMatchesExpectedPatterns() {
        assertEquals(0, VlcJsonParser.parseStreamKeyNumber("Stream 0"))
        assertEquals(12, VlcJsonParser.parseStreamKeyNumber("stream12"))
        assertEquals(3, VlcJsonParser.parseStreamKeyNumber("  Stream   3  "))
        assertNull(VlcJsonParser.parseStreamKeyNumber("Stream"))
        assertNull(VlcJsonParser.parseStreamKeyNumber("Stream -1"))
        assertNull(VlcJsonParser.parseStreamKeyNumber("Stream 1a"))
        assertNull(VlcJsonParser.parseStreamKeyNumber("Streams 2"))
        assertNull(VlcJsonParser.parseStreamKeyNumber("Stream 99999999999"))

        val parsed = VlcJsonParser.parseVlcStatusJson(
            """
            {
              "state": "playing",
              "information": {
                "category": {
                  "meta": { "filename": "Episode.mkv" },
                  "Stream 2": { "Type": "Subtitle", "Language": "English" },
                  "Stream 10": { "Type": "Audio", "Language": "Japanese", "Selected": true },
                  "Stream 1": { "Type": "Audio", "Language": "English" }
                }
              }
            }
            """.trimIndent()
        )
        assertEquals(listOf(1, 10), parsed.audioTracks.map { it.id })
        assertEquals(10, parsed.currentAudioTrackId)
        assertEquals(listOf(2), parsed.subtitleTracks.map { it.id })
    }

    @Test
    fun companionHttpHelper_streamSse_emitsOnFailureOnUnexpectedEofAndTimeout() = runBlocking {
        // 1) Unexpected EOF after one SSE event triggers onFailure
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val localProfile = testProfile.copy(host = "127.0.0.1", agentPort = server.localPort, useHttps = false)
            val serverThread = thread(isDaemon = true) {
                server.accept().use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    while (true) {
                        val line = reader.readLine()
                        if (line.isNullOrEmpty()) break
                    }
                    val out = sock.getOutputStream()
                    val body = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\ndata: hello\n\n"
                    out.write(body.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
            val sseClient = OkHttpClient.Builder().readTimeout(2, TimeUnit.SECONDS).build()
            val items = CompanionHttpHelper.streamSse(
                sseClient = sseClient,
                profile = localProfile,
                path = "/events",
                parseData = { "data:$it" },
                onFailure = { "fail:$it" }
            ).toList()
            serverThread.join(1000)

            assertEquals(listOf("data:hello", "fail:Stream closed by 127.0.0.1"), items)
        }

        // 2) Read timeout exception triggers onFailure cleanly
        val releaseLatch = CountDownLatch(1)
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val localProfile = testProfile.copy(host = "127.0.0.1", agentPort = server.localPort, useHttps = false)
            val serverThread = thread(isDaemon = true) {
                server.accept().use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    while (true) {
                        val line = reader.readLine()
                        if (line.isNullOrEmpty()) break
                    }
                    val out = sock.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                    releaseLatch.await(3, TimeUnit.SECONDS)
                }
            }
            try {
                val fastTimeoutClient = OkHttpClient.Builder().readTimeout(120, TimeUnit.MILLISECONDS).build()
                val items = CompanionHttpHelper.streamSse(
                    sseClient = fastTimeoutClient,
                    profile = localProfile,
                    path = "/events",
                    parseData = { "data:$it" },
                    onFailure = { "fail:$it" }
                ).toList()
                assertEquals(1, items.size)
                assertTrue(items.single().startsWith("fail:"))
            } finally {
                releaseLatch.countDown()
                serverThread.join(1000)
            }
        }
    }

    @Test
    fun vlcStreamManager_shortCircuitsImmediately_whenCompanionIsOffline() = runBlocking {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val localProfile = testProfile.copy(host = "127.0.0.1", agentPort = server.localPort, useHttps = false)
            val serverThread = thread(isDaemon = true) {
                server.accept().use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    while (true) {
                        val line = reader.readLine()
                        if (line.isNullOrEmpty()) break
                    }
                    val out = sock.getOutputStream()
                    out.write(
                        ("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}").toByteArray(
                            Charsets.UTF_8
                        )
                    )
                    out.flush()
                }
            }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val okHttp = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
                val mediaRepo = VlcMediaRepository(VlcClient(client = okHttp, sseClient = okHttp))
                val statusFlow = MutableStateFlow(VlcStatus(isConnected = true))
                val host = object : VlcSessionHost {
                    override val scope: CoroutineScope = scope
                    override val mediaRepo: VlcMediaRepository = mediaRepo
                    override val statusFlow = statusFlow
                    override val playlistFlow = MutableStateFlow<List<VlcPlaylistItem>>(emptyList())
                    override val isLoadingPlaylist = MutableStateFlow(false)
                    override val mediaBrowseResult = MutableStateFlow(VlcMediaBrowseResult())
                    override val isBrowsingMedia = MutableStateFlow(false)
                    override val isLaunchingVlc = MutableStateFlow(false)
                    override val commandErrors = MutableSharedFlow<String>(extraBufferCapacity = 4)
                    override val clockMs: () -> Long = { System.currentTimeMillis() }
                    override val activeProfile: PcProfile? = localProfile
                    override val isSimulatedMode: Boolean = false
                    override val isCompanionOnline: Boolean = false
                    override val isStreamActive: Boolean = false
                    override val seekSeconds: Int = 10
                    override val canCancelEndAction: Boolean = false
                    override fun cacheActiveProfile(profile: PcProfile) {}
                    override fun getIdentity(): Pair<String, String> = "dev-1" to "Phone"
                    override fun setIdentity(id: String, name: String) {}
                    override suspend fun resolveDefaultProfile(): PcProfile? = localProfile
                    override suspend fun ensureDeviceIdentity(): Pair<String, String> = "dev-1" to "Phone"
                    override fun updateStatus(status: VlcStatus) { statusFlow.value = status }
                    override fun mutateStatus(transform: (VlcStatus) -> VlcStatus) { statusFlow.value = transform(statusFlow.value) }
                    override fun syncEndActionNotification(endAction: VlcEndActionState) {}
                    override fun syncNotification() {}
                    override fun clearMediaNotification() {}
                    override fun ensureTickerState() {}
                    override fun fetchPlaylist() {}
                    override fun emitCommandError(message: String) {}
                    override fun reportMissingProfile(command: String) {}
                    override fun reportVlcCommandFailure(command: String, profile: PcProfile, err: Throwable) {}
                    override fun dispatchVlcCommand(
                        command: String,
                        params: Map<String, String>,
                        forceApplyStatus: Boolean,
                        onComplete: (() -> Unit)?,
                        afterSend: (suspend (PcProfile) -> Unit)?
                    ) {}
                    override suspend fun refreshStatusAfterCommand(
                        profile: PcProfile,
                        delayMs: Long,
                        refreshPlaylist: Boolean,
                        onlyIfNoError: Boolean
                    ) {}
                    override fun withDefaultProfile(
                        emitMissingError: Boolean,
                        onMissingProfile: (suspend (String) -> Unit)?,
                        block: suspend (PcProfile, String, String) -> Unit
                    ) {}
                    override fun markSeekCooldown() {}
                    override fun clearRateCooldown() {}
                }

                val manager = VlcStreamManager(host)
                val errorDeferred = CompletableDeferred<String>()
                manager.startStream(
                    profile = localProfile,
                    isSimulatedMode = false,
                    onStatus = {},
                    onError = { err -> errorDeferred.complete(err) }
                )

                val errMsg = withTimeout(1500L) { errorDeferred.await() }
                assertTrue(errMsg.isNotBlank())
                assertEquals(ReconnectionState(), manager.reconnectionState.value)
                assertFalse(statusFlow.value.isConnected)
                serverThread.join(1000)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun vlcStatusMerger_reusesSameTrackListInstances_whenTracksAreUnchanged() {
        val current = VlcStatus(
            isConnected = true,
            title = "Movie.mkv",
            filename = "Movie.mkv",
            lengthSeconds = 1200L,
            currentAudioTrackId = 1,
            hasReportedAudioTrack = true,
            currentSubtitleTrackId = 2,
            hasReportedSubtitleTrack = true,
            audioTracks = listOf(VlcTrackInfo(id = 1, name = "English", isSelected = true)),
            subtitleTracks = listOf(VlcTrackInfo(id = 2, name = "Subtitles", isSelected = true))
        )
        val incoming = VlcStatus(
            isConnected = true,
            title = "Movie.mkv",
            filename = "Movie.mkv",
            lengthSeconds = 1200L,
            currentAudioTrackId = 1,
            hasReportedAudioTrack = true,
            currentSubtitleTrackId = 2,
            hasReportedSubtitleTrack = true,
            audioTracks = listOf(VlcTrackInfo(id = 1, name = "English", isSelected = true)),
            subtitleTracks = listOf(VlcTrackInfo(id = 2, name = "Subtitles", isSelected = true))
        )

        val merged = VlcStatusMerger.merge(
            current = current,
            incoming = incoming,
            keepPendingVideoTools = false
        )

        assertSame(current.audioTracks, merged.audioTracks)
        assertSame(current.subtitleTracks, merged.subtitleTracks)
    }

    @Test
    fun systemStreamController_invokesOnStreamDisconnected_onlyWhenForegroundAndOnline() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        try {
            val prefsRepo = LazyAssPreferencesRepository.getInstance(app)
            prefsRepo.getDeviceId()
            prefsRepo.setDeviceName("TestPhone")
            val okHttp = OkHttpClient.Builder().readTimeout(2, TimeUnit.SECONDS).build()
            val systemRepo = PcSystemRepository(PcCompanionClient(client = okHttp, sseClient = okHttp))
            val vlcRepo = VlcPlaybackRepository(app)

            val runDisconnectCase: (Boolean) -> Int = { companionOnline ->
                ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
                    val localProfile = testProfile.copy(
                        host = "127.0.0.1",
                        agentPort = server.localPort,
                        useHttps = false
                    )
                    val serverThread = thread(isDaemon = true) {
                        server.accept().use { sock ->
                            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                            while (true) {
                                val line = reader.readLine()
                                if (line.isNullOrEmpty()) break
                            }
                            val out = sock.getOutputStream()
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n"
                                    .toByteArray(Charsets.UTF_8)
                            )
                            out.flush()
                        }
                    }

                    val uiState = MutableStateFlow(
                        LazyAssUiState(
                            selectedProfile = localProfile,
                            isCompanionOnline = companionOnline
                        )
                    )
                    val isForeground = MutableStateFlow(true)
                    val disconnectedCalls = AtomicInteger(0)
                    val completedLatch = CountDownLatch(1)

                    val demoCoordinator = DemoTelemetryCoordinator(
                        scope = scope,
                        uiState = uiState,
                        vlcPlaybackRepo = vlcRepo,
                        nextStateVersion = { 1L },
                        resetStateVersionToOne = {},
                        onTriggerClickHaptic = {},
                        onTriggerSuccessHaptic = {},
                        onTriggerErrorHaptic = {},
                        onShowNotification = { _, _ -> },
                        onPowerTimerCancelled = {}
                    )
                    val pairingCoordinator = DevicePairingCoordinator(
                        scope = scope,
                        uiState = uiState,
                        prefsRepo = prefsRepo,
                        systemRepo = systemRepo,
                        vlcPlaybackRepo = vlcRepo,
                        dao = db.pcProfileDao(),
                        demoCoordinator = demoCoordinator,
                        onResetTrackingForProfileSwitch = {},
                        onStopStreams = {},
                        onRefreshConnectionStatus = {},
                        onHandleRejectionError = {},
                        onSyncDemoOverride = {},
                        onTriggerClickHaptic = {},
                        onTriggerSuccessHaptic = {},
                        onTriggerErrorHaptic = {},
                        onShowNotification = { _, _ -> }
                    )
                    val controller = SystemStreamController(
                        scope = scope,
                        uiState = uiState,
                        isAppInForeground = isForeground,
                        prefsRepo = prefsRepo,
                        systemRepo = systemRepo,
                        vlcPlaybackRepo = vlcRepo,
                        pairingCoordinator = pairingCoordinator,
                        profileStreamKey = { "${it.id}:${it.host}" },
                        getLastKnownStateVersion = { 0L },
                        updateLastKnownStateVersion = {},
                        onHandleRejectionError = {},
                        onPowerTimerScheduled = { _, _ -> },
                        onPowerTimerCancelled = {},
                        onRefreshConnectedClients = {},
                        onTriggerClickHaptic = {},
                        onTriggerSuccessHaptic = {},
                        onTriggerErrorHaptic = {},
                        onShowNotification = { _, _ -> },
                        onImmediatePowerOff = {},
                        onStreamDisconnected = {
                            disconnectedCalls.incrementAndGet()
                            completedLatch.countDown()
                        },
                        appContext = app
                    )

                    controller.startSystemEventStream(localProfile, forceRestart = true)
                    serverThread.join(1500)
                    completedLatch.await(if (companionOnline) 1500L else 200L, TimeUnit.MILLISECONDS)
                    controller.stopAllStreams()
                    disconnectedCalls.get()
                }
            }

            assertEquals(1, runDisconnectCase(true))
            assertEquals(0, runDisconnectCase(false))
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
