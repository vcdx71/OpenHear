package com.openhear.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.openhear.app.MainActivity
import com.openhear.app.QuickSceneActivity
import com.openhear.app.R
import com.openhear.app.ble.AidFilter
import com.openhear.app.ble.BondStore
import com.openhear.app.ble.GattClient
import com.openhear.app.ble.GattPolicy
import com.openhear.app.ble.GattStatusException
import com.openhear.app.ble.GnSession
import com.openhear.app.ble.HandleInspector
import com.openhear.app.ble.HandleReadEntry
import com.openhear.app.data.AppSettings
import com.openhear.app.data.ButtonMappingStore
import com.openhear.app.data.FavoriteScene
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.LastSeenRecord
import com.openhear.app.data.LiveChipMode
import com.openhear.app.data.LivePrimaryAction
import com.openhear.app.data.PreferencesStore
import com.openhear.app.data.SceneApplyProgress
import com.openhear.app.data.ScenePart
import com.openhear.app.data.ScenePartStatus
import com.openhear.app.data.TelemetryDb
import com.openhear.app.extras.AutomationEngine
import com.openhear.app.extras.ControlReceiver
import com.openhear.app.extras.HomeAssistantPublisher
import com.openhear.app.extras.LiveListenEngine
import com.openhear.app.extras.LocationHelper
import com.openhear.app.extras.MediaBridgeService
import com.openhear.app.widget.OpenHearWidget
import com.openhear.protocol.Auracast
import com.openhear.protocol.BatteryEstimator
import com.openhear.protocol.ButtonEngine
import com.openhear.protocol.ButtonGesture
import com.openhear.protocol.Compensation
import com.openhear.protocol.Eq
import com.openhear.protocol.Frames
import com.openhear.protocol.Gn
import com.openhear.protocol.Handles
import com.openhear.protocol.MappedAction
import com.openhear.protocol.MixInButtons
import com.openhear.protocol.ProgramNames
import com.openhear.protocol.ReceiverCheck
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import com.openhear.protocol.StandardFeatures
import com.openhear.protocol.StreamVolume
import java.io.IOException
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

enum class LinkPhase(val label: String) {
    CONNECTING("Connecting"),
    LINKED("Connected"),
    NEEDS_PAIRING("Needs bond"),
    BLOCKED("Auth blocked"),
    TAKEN_OVER("Other app active"),
    UNSUPPORTED("Unsupported"),
    BLUETOOTH_OFF("Bluetooth off"),
}

data class LinkState(
    val phase: LinkPhase,
    val detail: String? = null,
    val recovering: Boolean = false,
    val stalledLink: Boolean = false,
)

data class AidDeviceInfo(
    val manufacturer: String? = null,
    val model: String? = null,
    val firmware: String? = null,
    val hardware: String? = null,
    val serial: String? = null,
    val protocolLabel: String? = null,
    val protocolRaw: String? = null,
    val tier: String? = null,
    val productString: String? = null,
    val cros: Boolean = false,
    val readOnly: Boolean = false,
    val supportsSound: Boolean = true,
    val supportsStream: Boolean = true,
    val supportsChirp: Boolean = true,
    val supportsPushButton: Boolean = true,
    val supportsReceiverCheck: Boolean = true,
    val gattServices: List<String> = emptyList(),
)

data class AidUiState(
    val batteryCoarse: Int? = null,
    val batteryExact: Int? = null,
    val estimatedHoursLeft: Float? = null,
    val hiState: Int? = null,
    val program: Int? = null,
    val programName: String? = null,
    val programs: List<Pair<Int, String>> = emptyList(),
    val volume: Int? = null,
    val tap: Int? = null,
    val streamStatus: Int? = null,
    val streamType: Int? = null,
    val rssi: Int? = null,
    val features: List<StandardFeatures.Feature> = emptyList(),
    val confirmedAt: Long = 0L,
    val sound: SoundUiState? = null,
    val streamControl: Boolean = false,
    val streamAttenuation: Int? = null,
    val micDefault: Int? = null,
    val streamDefault: Int? = null,
    val programCategories: Map<Int, Int> = emptyMap(),
    val environments: List<Int> = emptyList(),
    val tinnitusPrograms: Set<Int>? = null,
    val receiver: ReceiverCheck.Status? = null,
    val streamFailed: Boolean = false,
    val hasBass: Boolean? = null,
    val bassStates: List<Auracast.ReceiveState> = emptyList(),
) {
    val displayBatteryPercent: Int?
        get() = BatteryEstimator.resolvePercent(batteryExact, batteryCoarse)
}

sealed class Cmd {
    data class SelectProgram(val address: String, val index: Int) : Cmd()
    data class SelectProgramAll(val index: Int) : Cmd()
    data object NextProgram : Cmd()
    data class SetVolume(val address: String, val value: Int) : Cmd()
    data class SetVolumeStepAll(val step: Int) : Cmd()
    data class VolumeAll(val steps: Int) : Cmd()
    data class Mute(val address: String? = null, val on: Boolean? = null) : Cmd()
    data class RefreshRssi(val address: String? = null) : Cmd()
    data class RefreshBass(val address: String? = null) : Cmd()
    data class Tap(val address: String, val calls: Boolean? = null, val program: Boolean? = null) : Cmd()
    data class Forget(val address: String) : Cmd()
    data class SoundPreset(val program: Int, val kind: SoundPresets.Kind, val targetAddress: String? = null) : Cmd()
    data class SoundEq(val program: Int, val eq: Eq, val targetAddress: String? = null) : Cmd()
    data class SoundProGain(
        val program: Int,
        val crossoverLow: Int? = null,
        val crossoverHigh: Int? = null,
        val bands: List<Int>? = null,
        val targetAddress: String? = null,
    ) : Cmd()
    data class SoundReset(val program: Int, val targetAddress: String? = null) : Cmd()
    data class SoundFeature(val program: Int, val position: SoundEnhancer.Position, val targetAddress: String? = null) : Cmd()
    data class TinnitusSet(val program: Int, val change: TinnitusChange, val targetAddress: String? = null) : Cmd()
    data class StreamLevel(val value: Int, val tinnitus: Boolean = false) : Cmd()
    data class StreamMute(val on: Boolean, val tinnitus: Boolean = false) : Cmd()
    data class MixIn(val kind: MixInButtons.Kind) : Cmd()
    data class ApplyScene(
        val scene: FavoriteScene,
        val silent: Boolean = false,
        val targetAddresses: Set<String>? = null,
        val reason: String? = null,
    ) : Cmd()
    data class ReadRawHandle(val address: String, val handle: Int) : Cmd()
    data class ScanHandles(
        val address: String,
        val startHandle: Int = 1,
        val maxHandle: Int = 96,
        val handles: List<Int>? = null,
    ) : Cmd()
    data object CancelScanHandles : Cmd()
    data class Chirp(val side: Side? = null, val repeat: Int = 1) : Cmd()
    data object RefreshSoundUi : Cmd()
    data class SetDemoMode(val enabled: Boolean) : Cmd()
    data object ToggleDemoStream : Cmd()
    data class ResetBluetoothLink(val addresses: List<String>? = null) : Cmd()
}

@SuppressLint("MissingPermission")
class OpenHearService : Service() {

    companion object {
        private const val CH_ONGOING = "openhear_ongoing"
        private const val CH_LIVE_UPDATE = "openhear_live_update"
        private const val CH_ALERTS = "openhear_alerts"
        private const val NOTIF_ONGOING = 1001
        private const val NOTIF_ALERT_BASE = 2000

        val log = MutableStateFlow<List<String>>(emptyList())
        val connected = MutableStateFlow(0)
        val liveUpdatePromoted = MutableStateFlow(false)
        val activeSceneId = MutableStateFlow<String?>(null)
        val sides = MutableStateFlow<Map<String, Side>>(emptyMap())
        val info = MutableStateFlow<Map<String, AidDeviceInfo>>(emptyMap())
        val ui = MutableStateFlow<Map<String, AidUiState>>(emptyMap())
        val links = MutableStateFlow<Map<String, LinkState>>(emptyMap())
        val sceneProgress = MutableStateFlow<SceneApplyProgress?>(null)
        val rawHandleReads = MutableStateFlow<Map<String, Map<Int, HandleReadEntry>>>(emptyMap())
        val handleScanProgress = MutableStateFlow<String?>(null)
        val handleScanAddress = MutableStateFlow<String?>(null)
        val rssiHistory = MutableStateFlow<Map<String, List<Int>>>(emptyMap())
        val serviceRunning = MutableStateFlow(false)
        val bluetoothLinkResetting = MutableStateFlow(false)

        fun clearHandleReads(address: String? = null) {
            if (address == null) {
                rawHandleReads.value = emptyMap()
            } else {
                rawHandleReads.update { it - address }
            }
        }

        val bondsChanged = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val takeBack = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
        val kick = MutableSharedFlow<String?>(extraBufferCapacity = 8)
        val requestSyncNow = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        val commands = Channel<Cmd>(256)

        private val RECONNECT_PATIENCE_MS = listOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L, 480_000L)
        private val lastKick = ConcurrentHashMap<String, Long>()

        fun send(cmd: Cmd) {
            if (links.value.keys.any { it.startsWith("DEMO:") } && cmd !is Cmd.SetDemoMode && cmd !is Cmd.Forget) {
                DemoController.handle(cmd)
                requestSyncNow.tryEmit(Unit)
                return
            }
            if (cmd is Cmd.ToggleDemoStream) {
                DemoController.toggleSimulatedStream()
                requestSyncNow.tryEmit(Unit)
                return
            }
            commands.trySend(cmd)
        }

        fun kickReconnect(address: String? = null, force: Boolean = false) {
            val key = address?.uppercase() ?: "*"
            val now = SystemClock.elapsedRealtime()
            val last = lastKick[key]
            if (!force && last != null && now - last < 25_000L) return
            lastKick[key] = now
            kick.tryEmit(address)
        }

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, OpenHearService::class.java))
            }.onFailure {
                addLog("service start deferred: ${it.message}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OpenHearService::class.java))
        }

        fun addLog(line: String) {
            val stamped = "${LocalTime.now().withNano(0)}  $line"
            Log.i("OpenHear", stamped)
            log.update { (it + stamped).takeLast(400) }
        }
    }

    private data class AidState(val program: Int? = null, val attenuation: ByteArray? = null)
    private data class Sample(val ts: Long, val program: Int?, val attenuation: ByteArray?)
    private data class NotifSnapshot(
        val links: Map<String, LinkState>,
        val ui: Map<String, AidUiState>,
        val settings: AppSettings,
        val favorites: List<FavoriteScene>,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clients = mutableListOf<GattClient>()
    private val sessions = ConcurrentHashMap<String, GnSession>()
    private val gatts = ConcurrentHashMap<String, GattClient>()
    private val supervised = ConcurrentHashMap.newKeySet<String>()
    private val lastDesync = ConcurrentHashMap<String, Long>()
    private val states = ConcurrentHashMap<String, AidState>()
    private val preGesture = ConcurrentHashMap<String, AidState>()
    private val partnersPre = ConcurrentHashMap<String, Map<String, AidState>>()
    private val history = ConcurrentHashMap<String, ArrayDeque<Sample>>()
    private val pendingUntil = ConcurrentHashMap<String, Long>()
    private val target = ConcurrentHashMap<String, AidState>()
    private val revertInFlight = ConcurrentHashMap.newKeySet<String>()
    private val lastAudible = ConcurrentHashMap<String, Int>()
    private val lowBatteryNotified = ConcurrentHashMap.newKeySet<String>()
    private val lastDisconnectedAt = ConcurrentHashMap<String, Long>()
    private val lastDisconnectCode = ConcurrentHashMap<String, Int>()
    private val pendingStartupAddrs = ConcurrentHashMap.newKeySet<String>()
    private var startupApplyJob: Job? = null
    private var handleScanJob: Job? = null
    @Volatile private var handleScanGeneration = 0L
    private var lastDropAlertMs = 0L
    private var activeProgramSpan: Triple<Long, Int, String>? = null
    private val haPublishLock = Any()
    private var lastHaPublishMs = 0L
    private var lastHaStateSig: String? = null
    private var haPublishJob: Job? = null
    private var favCycleIndex = 0
    @Volatile private var lastAppliedSceneId: String? = null
    private val btResetMutex = Mutex()
    @Volatile private var lastAutoBtResetMs = 0L

    private class StalledLinkException(val detail: String, cause: Throwable) : IOException(detail, cause)

    @Volatile private var supervising = false
    private var supervisor: Job? = null

    private lateinit var prefs: PreferencesStore
    private lateinit var favStore: FavoriteStore
    private lateinit var mappings: ButtonMappingStore
    private lateinit var db: TelemetryDb
    private lateinit var sound: SoundControl
    private lateinit var stream: StreamControl

    override fun onCreate() {
        super.onCreate()
        serviceRunning.value = true
        prefs = PreferencesStore.get(this)
        favStore = FavoriteStore.get(this)
        mappings = ButtonMappingStore.get(this)
        db = TelemetryDb.get(this)
        AudioRoutingController.ensureStarted(this)
        sound = SoundControl(this, scope, sessions, ::addLog)
        stream = StreamControl(
            sessions = sessions,
            log = ::addLog,
            tinnitusMembers = { sound.tinnitusMembers() },
            onReceiverError = { addr, st -> postReceiverAlert(addr, st) },
            micWritten = { address, payload ->
                states[address] = (states[address] ?: AidState()).copy(attenuation = payload)
                remember(address, payload[0].toInt() and 0xff, payload)
                ui.update { m ->
                    m[address]?.let { s ->
                        m + (address to s.copy(volume = payload[1].toInt() and 0xff, confirmedAt = System.currentTimeMillis()))
                    } ?: m
                }
            },
        )
        createChannels()
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
        ContextCompat.registerReceiver(
            this,
            wakeReceiver,
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction("android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED")
                addAction("android.bluetooth.action.LE_AUDIO_ACTIVE_DEVICE_CHANGED")
                addAction("android.bluetooth.hearingaid.profile.action.CONNECTION_STATE_CHANGED")
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val initialNotif = if (supervising) {
                val (notif, promotable, _) = buildCurrentNotification(links.value, ui.value)
                liveUpdatePromoted.value = promotable
                notif
            } else {
                buildOngoingNotification("Ready · scanning bonded aids")
            }
            startForeground(
                NOTIF_ONGOING,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (_: SecurityException) {
            addLog("Bluetooth permission required before starting BLE service")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!supervising) {
            supervising = true
            if (prefs.settings.value.demoMode) {
                DemoController.activate()
            } else {
                startSupervisor()
            }
            scope.launch { for (c in commands) runCatching { handleCommand(c) }.onFailure { addLog("cmd err: ${it.message}") } }
            scope.launch { bondsChanged.collect { addr -> if (!prefs.settings.value.demoMode) superviseNew(addr) } }

            // Ongoing notification + Live Update pill + Home screen widget + Wear OS sync observer
            scope.launch {
                combine(links, ui, prefs.settings, favStore.favorites) { l, u, s, f ->
                    NotifSnapshot(l, u, s, f)
                }
                    .distinctUntilChanged()
                    .collectLatest { snap ->
                        updateOngoingNotification(snap.links, snap.ui)
                        delay(150)
                        WearSyncBridge.pushState(this@OpenHearService)
                        runCatching { OpenHearWidget.refreshAll(this@OpenHearService) }
                        maybePublishHomeAssistant()
                    }
            }
            scope.launch {
                requestSyncNow.collect {
                    updateOngoingNotification(links.value, ui.value)
                    WearSyncBridge.pushState(this@OpenHearService)
                    runCatching { OpenHearWidget.refreshAll(this@OpenHearService) }
                    maybePublishHomeAssistant()
                }
            }
            // Fast 1 Hz RSSI stream when watch Find My Aids screen is open
            scope.launch {
                WearSyncBridge.rssiPulseRequested.collectLatest { active ->
                    if (!active) return@collectLatest
                    while (isActive) {
                        if (prefs.settings.value.demoMode) {
                            DemoController.pulseRssi()
                        } else {
                            gatts.keys.toList().forEach { addr -> readAndRecordRssi(addr) }
                        }
                        val snap = WearSyncBridge.buildSnapshot(this@OpenHearService)
                        WearSyncBridge.pushRssi(this@OpenHearService, snap.left?.rssi, snap.right?.rssi)
                        delay(1_100L)
                    }
                }
            }
            // Smart automation rule evaluator (every 60s)
            scope.launch {
                delay(8_000L)
                while (isActive) {
                    runCatching {
                        AutomationEngine.evaluate(this@OpenHearService) { scene, reason ->
                            postAlert(
                                id = NOTIF_ALERT_BASE + 9,
                                title = "Scene applied: ${scene.name}",
                                text = "Switched automatically ($reason)",
                            )
                        }
                    }
                    WearSyncBridge.refreshNodes(this@OpenHearService)
                    delay(60_000L)
                }
            }
            // Periodic battery & RSSI polling every 5 min while connected
            scope.launch {
                while (isActive) {
                    delay(5 * 60_000L)
                    if (!prefs.settings.value.demoMode) {
                        gatts.forEach { (addr, g) ->
                            try {
                                readBasBattery(addr, g)
                            } catch (e: CancellationException) {
                                if (!isActive) throw e
                            } catch (_: Throwable) {
                            }
                            runCatching { readAndRecordRssi(addr) }
                        }
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        flushProgramSpan()
        serviceRunning.value = false
        runCatching { unregisterReceiver(bluetoothReceiver) }
        runCatching { unregisterReceiver(wakeReceiver) }
        supervisor?.cancel()
        synchronized(clients) { clients.toList() }.forEach { runCatching { it.close() } }
        scope.cancel()
        sessions.clear()
        gatts.clear()
        connected.value = 0
        ui.value = emptyMap()
        links.value = emptyMap()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    if (prefs.settings.value.demoMode) return
                    addLog("Bluetooth turned off")
                    supervisor?.cancel()
                    links.update { m -> m.mapValues { LinkState(LinkPhase.BLUETOOTH_OFF) } }
                }
                BluetoothAdapter.STATE_ON -> {
                    if (prefs.settings.value.demoMode) return
                    addLog("Bluetooth turned on")
                    startSupervisor()
                }
            }
        }
    }

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (prefs.settings.value.demoMode) return
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED,
                "android.bluetooth.action.LE_AUDIO_ACTIVE_DEVICE_CHANGED" -> {
                    val d = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        ?: return
                    if (supervised.any { it.equals(d.address, ignoreCase = true) }) {
                        kickReconnect(d.address, force = true)
                    }
                }
                "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED",
                "android.bluetooth.hearingaid.profile.action.CONNECTION_STATE_CHANGED" -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    if (state != BluetoothProfile.STATE_CONNECTED) return
                    val d = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        ?: return
                    if (supervised.any { it.equals(d.address, ignoreCase = true) }) {
                        kickReconnect(d.address, force = true)
                    }
                }
                else -> kickReconnect()
            }
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_ONGOING, "Hearing aid connection", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Persistent status and quick controls for connected hearing aids"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_LIVE_UPDATE, "Live Update pill", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Camera-cutout Live Update capsule with battery, volume bar, and quick controls (silent)"
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "OpenHear alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Low battery, receiver warnings, frequent drops, and auto-scene notifications"
            },
        )
    }

    private fun buildCurrentNotification(
        l: Map<String, LinkState>,
        u: Map<String, AidUiState>,
    ): Triple<Notification, Boolean, String?> {
        val nm = getSystemService(NotificationManager::class.java)
        val settings = prefs.settings.value
        val allScenes = favStore.favorites.value
        val activeScene = resolveActiveScene(u, settings, allScenes)
        activeSceneId.value = activeScene?.id

        val leftAddr = (l.keys + u.keys).firstOrNull { (sides.value[it] ?: prefs.sideOf(it)) == Side.LEFT }
        val rightAddr = (l.keys + u.keys).firstOrNull { (sides.value[it] ?: prefs.sideOf(it)) == Side.RIGHT }
        val leftPct = leftAddr?.let { u[it]?.displayBatteryPercent }
        val rightPct = rightAddr?.let { u[it]?.displayBatteryPercent }
        val parts = mutableListOf<String>()
        leftAddr?.let { a ->
            val pct = leftPct?.let { "$it%" } ?: l[a]?.phase?.label ?: "?"
            parts += "L $pct"
        }
        rightAddr?.let { a ->
            val pct = rightPct?.let { "$it%" } ?: l[a]?.phase?.label ?: "?"
            parts += "R $pct"
        }
        val lead = u.values.firstOrNull { info.value.entries.none { e -> e.value.cros && u[e.key] === it } }
            ?: u.values.firstOrNull()
        val progIdx = lead?.program
        val prog = progIdx?.let { prefs.displayProgramName(it, lead.programName) }
        val vols = u.values.mapNotNull { it.volume }
        val muted = vols.isNotEmpty() && vols.all { it == 0 }
        val activeAuracast = u.values.asSequence().flatMap { it.bassStates.asSequence() }
            .firstOrNull { it.isReceivingAudio }
        val streaming = activeAuracast != null || u.values.any { (it.streamStatus ?: 0) != 0 && it.streamControl }

        val canPromote = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            settings.liveUpdatePillEnabled &&
            u.isNotEmpty() &&
            (vols.isNotEmpty() || prog != null || settings.demoMode) &&
            (nm?.canPostPromotedNotifications() == true)

        if (canPromote && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val hasVol = vols.isNotEmpty()
            val avgVol = if (!hasVol) 0 else vols.average().toInt().coerceIn(0, 255)
            val volStep = StreamVolume.step(avgVol)
            val progressPct = when {
                muted -> 0
                !hasVol -> 0
                else -> ((avgVol * 100f) / 255f).toInt().coerceIn(0, 100)
            }
            val minBattery = listOfNotNull(leftPct, rightPct).minOrNull()
            val chipText = when {
                muted -> "MUTE"
                settings.liveChipMode() == LiveChipMode.SCENE ->
                    activeScene?.name?.trim()?.take(6)?.ifBlank { null }
                        ?: minBattery?.let { "$it%" }
                        ?: "ON"
                settings.liveChipMode() == LiveChipMode.VOLUME ->
                    if (hasVol) (if (settings.fineVolumeMode) "$progressPct%" else "V$volStep")
                    else minBattery?.let { "$it%" } ?: "ON"
                settings.liveChipMode() == LiveChipMode.PROGRAM -> progIdx?.let { "P${it + 1}" } ?: minBattery?.let { "$it%" } ?: "ON"
                else -> minBattery?.let { "$it%" } ?: if (hasVol) "V$volStep" else "ON"
            }
            val title = buildString {
                append("OpenHear")
                when {
                    muted -> append(" · Muted")
                    activeScene != null -> append(" · ${activeScene.name}")
                    prog != null -> append(" · $prog")
                }
                if (settings.demoMode) append(" (Demo)")
            }
            val liveBits = buildList {
                if (activeScene != null) {
                    leftPct?.let { add("L $it%") }
                    rightPct?.let { add("R $it%") }
                    prog?.let { add(it) }
                } else {
                    leftPct?.let { add("Left: $it%") }
                    rightPct?.let { add("Right: $it%") }
                }
                when {
                    muted -> add("Muted")
                    activeAuracast != null -> add("Auracast: ${activeAuracast.programInfo ?: activeAuracast.broadcastIdHex}")
                    streaming -> add("Streaming")
                    vols.isNotEmpty() -> add(if (settings.fineVolumeMode) "Vol $avgVol/255" else "Vol $volStep/13")
                    else -> add("Active")
                }
            }
            val favoriteScenes = settings.pillScenes(allScenes)
            val notif = buildLiveUpdateNotification(
                title = title,
                text = liveBits.joinToString(" • ").ifBlank { "Connected" },
                chipText = chipText,
                progressPct = progressPct,
                muted = muted,
                primaryAction = settings.livePrimaryAction(),
                favoriteScenes = favoriteScenes,
                activeSceneId = activeScene?.id,
            )
            return Triple(notif, notif.hasPromotableCharacteristics(), chipText)
        }

        val text = when {
            parts.isEmpty() -> "No bonded hearing aids yet"
            muted -> "${parts.joinToString(" · ")} · MUTED"
            activeScene != null -> "${parts.joinToString(" · ")} · ${activeScene.name}"
            prog != null -> "${parts.joinToString(" · ")} · $prog"
            else -> parts.joinToString(" · ")
        }
        val title = if (settings.demoMode) "OpenHear (Demo)" else "OpenHear"
        return Triple(buildOngoingNotification(text, title, muted, vols.isNotEmpty()), false, null)
    }

    private fun updateOngoingNotification(l: Map<String, LinkState>, u: Map<String, AidUiState>) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val (notif, promotable, chipText) = buildCurrentNotification(l, u)
        nm.notify(NOTIF_ONGOING, notif)
        val wasPromoted = liveUpdatePromoted.value
        liveUpdatePromoted.value = promotable
        if (promotable && !wasPromoted && chipText != null) {
            addLog("Live Update pill active (chip=\"$chipText\")")
        }
        if (promotable && prefs.settings.value.hideSystemHearingPill) {
            MediaBridgeService.syncSystemHearingPill(this)
        }
    }

    private fun resolveActiveScene(
        u: Map<String, AidUiState>,
        settings: AppSettings,
        allScenes: List<FavoriteScene>,
    ): FavoriteScene? {
        if (u.isEmpty() || allScenes.isEmpty()) return null
        val nonCros = u.keys.filter { info.value[it]?.cros != true }
        if (nonCros.isEmpty()) return null
        val isDemo = nonCros.any { it.startsWith("DEMO:") }
        val last = lastAppliedSceneId?.let { id -> allScenes.firstOrNull { it.id == id } }
        if (isDemo) return last
        if (last != null && nonCros.all { aidMatchesScene(it, last, checkVolume = false) }) {
            return last
        }
        // Auto-detect matching scene (ignoring volume drift so nudging volume keeps the label)
        val ordered = buildList {
            settings.startupSceneId?.let { id -> allScenes.firstOrNull { it.id == id }?.let(::add) }
            settings.liveUpdateSceneIds.forEach { id -> allScenes.firstOrNull { it.id == id }?.let(::add) }
            addAll(allScenes)
        }.distinctBy { it.id }
        return ordered.firstOrNull { sc ->
            val hasSoundSig = sc.presetOrNull() != null || sc.eqOrNull() != null ||
                sc.hasProGain() || sc.enhancerPositions.isNotEmpty()
            hasSoundSig && nonCros.all { addr ->
                u[addr]?.sound != null && aidMatchesScene(addr, sc, checkVolume = false)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildLiveUpdateNotification(
        title: String,
        text: String,
        chipText: String,
        progressPct: Int,
        muted: Boolean,
        primaryAction: LivePrimaryAction,
        favoriteScenes: List<FavoriteScene>,
        activeSceneId: String?,
    ): Notification {
        val style = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgress(progressPct)
            .setProgressStartIcon(Icon.createWithResource(this, R.drawable.ic_notif_vol_off).setTint(0xFFE2E2E2.toInt()))
            .setProgressEndIcon(Icon.createWithResource(this, R.drawable.ic_notif_vol_up).setTint(0xFFE2E2E2.toInt()))

        fun pillAction(
            iconRes: Int,
            label: String,
            pi: PendingIntent,
            styleHint: Int = Notification.Action.STYLE_ICON_ONLY,
            emphasize: Boolean = false,
            semantic: Int = Notification.Action.SEMANTIC_ACTION_NONE,
        ): Notification.Action {
            val ab = Notification.Action.Builder(
                Icon.createWithResource(this, iconRes),
                label,
                pi,
            ).setSemanticAction(semantic)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                ab.setStyleHint(styleHint)
                if (emphasize) ab.setEmphasisHint(Notification.Action.EMPHASIS_PRIMARY)
            }
            return ab.build()
        }

        val builder = Notification.Builder(this, CH_LIVE_UPDATE)
            .setSmallIcon(R.drawable.ic_stat_openhear)
            .setContentTitle(title)
            .setContentText(text)
            .setShortCriticalText(chipText)
            .setStyle(style)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setRequestPromotedOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )

        if (primaryAction == LivePrimaryAction.DIRECT_SCENES && favoriteScenes.isNotEmpty()) {
            favoriteScenes.take(3).forEachIndexed { idx, sc ->
                val pi = PendingIntent.getBroadcast(
                    this,
                    20 + idx,
                    Intent(this, ControlReceiver::class.java)
                        .setAction(ControlReceiver.ACTION_APPLY_SCENE)
                        .putExtra("id", sc.id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(
                    pillAction(
                        iconRes = R.drawable.ic_notif_star,
                        label = sc.name,
                        pi = pi,
                        styleHint = Notification.Action.STYLE_TEXT_ONLY,
                        emphasize = activeSceneId == sc.id,
                    ),
                )
            }
            return builder.build()
        }

        val firstAction = when (primaryAction) {
            LivePrimaryAction.SCENE_PICKER, LivePrimaryAction.DIRECT_SCENES -> pillAction(
                iconRes = R.drawable.ic_notif_tune,
                label = "Scenes",
                pi = PendingIntent.getActivity(
                    this,
                    13,
                    Intent(this, QuickSceneActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            LivePrimaryAction.NEXT_PROGRAM -> pillAction(
                iconRes = R.drawable.ic_notif_tune,
                label = "Next program",
                pi = controlPi(ControlReceiver.ACTION_NEXT_PROGRAM, 10),
            )
            LivePrimaryAction.MUTE -> pillAction(
                iconRes = if (muted) R.drawable.ic_notif_vol_up else R.drawable.ic_notif_vol_off,
                label = if (muted) "Unmute" else "Mute",
                pi = controlPi(ControlReceiver.ACTION_TOGGLE_MUTE, 11),
                emphasize = muted,
                semantic = if (muted) Notification.Action.SEMANTIC_ACTION_UNMUTE else Notification.Action.SEMANTIC_ACTION_MUTE,
            )
            LivePrimaryAction.CYCLE_SCENE -> pillAction(
                iconRes = R.drawable.ic_notif_star,
                label = "Next scene",
                pi = controlPi(ControlReceiver.ACTION_CYCLE_SCENE, 12),
            )
        }

        return builder
            .addAction(firstAction)
            .addAction(pillAction(R.drawable.ic_notif_minus, "Volume down", controlPi(ControlReceiver.ACTION_VOLUME_DOWN, 1)))
            .addAction(pillAction(R.drawable.ic_notif_plus, "Volume up", controlPi(ControlReceiver.ACTION_VOLUME_UP, 3)))
            .build()
    }

    private fun buildOngoingNotification(
        text: String,
        title: String = "OpenHear",
        muted: Boolean = false,
        controls: Boolean = false,
    ): Notification {
        val b = NotificationCompat.Builder(this, CH_ONGOING)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_openhear)
            .setColor(0xFF00B4D8.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setSilent(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        if (controls) {
            b.addAction(0, "−", controlPi(ControlReceiver.ACTION_VOLUME_DOWN, 1))
            b.addAction(0, if (muted) "Unmute" else "Mute", controlPi(ControlReceiver.ACTION_TOGGLE_MUTE, 2))
            b.addAction(0, "+", controlPi(ControlReceiver.ACTION_VOLUME_UP, 3))
        }
        return b.build()
    }

    private fun controlPi(action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            this,
            code,
            Intent(this, ControlReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun postAlert(id: Int, title: String, text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val n = NotificationCompat.Builder(this, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_openhear)
            .setColor(0xFFF59E0B.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    id,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        runCatching { nm.notify(id, n) }
    }

    private fun postReceiverAlert(address: String, status: ReceiverCheck.Status) {
        if (!prefs.settings.value.receiverErrorAlertEnabled) return
        val side = sides.value[address]?.label ?: address.takeLast(5)
        postAlert(
            NOTIF_ALERT_BASE + (if (side == "Left") 1 else 2),
            "$side receiver warning",
            status.summary(),
        )
    }

    private fun maybeAlertLowBattery(address: String, percent: Int, charging: Boolean) {
        val s = prefs.settings.value
        val key = address.uppercase()
        if (charging || percent > s.lowBatteryAlertPercent + 5) {
            lowBatteryNotified.remove(key)
            return
        }
        if (s.lowBatteryAlertEnabled && percent <= s.lowBatteryAlertPercent && lowBatteryNotified.add(key)) {
            val side = sides.value[address]?.label ?: address.takeLast(5)
            postAlert(
                NOTIF_ALERT_BASE + (if (side == "Left") 3 else 4),
                "$side hearing aid low ($percent%)",
                "Place it in the charger soon.",
            )
        }
    }

    private fun haStateSignature(snap: com.openhear.sync.WearStateSnapshot): String = listOf(
        snap.connectedCount,
        snap.activeProgramName,
        snap.activeProgramIndex,
        snap.activeSceneName,
        snap.activeSceneId,
        snap.volumeStep,
        snap.allMuted,
        snap.left?.batteryPercent,
        snap.left?.charging,
        snap.left?.linked,
        snap.right?.batteryPercent,
        snap.right?.charging,
        snap.right?.linked,
        snap.streamLabel,
    ).joinToString("|")

    private fun maybePublishHomeAssistant() {
        val s = prefs.settings.value
        if (!s.haAutoPublish || s.haWebhookUrl.isBlank()) return
        val snap = WearSyncBridge.buildSnapshot(this)
        val sig = haStateSignature(snap)
        synchronized(haPublishLock) {
            val now = System.currentTimeMillis()
            val stateChanged = sig != lastHaStateSig
            val minIntervalMs = if (stateChanged) 2_000L else 120_000L
            val waitMs = (lastHaPublishMs + minIntervalMs) - now
            if (waitMs <= 0L) {
                haPublishJob?.cancel()
                haPublishJob = null
                lastHaPublishMs = now
                lastHaStateSig = sig
                scope.launch { HomeAssistantPublisher.publishSnapshot(this@OpenHearService, snap) }
            } else if (stateChanged && haPublishJob?.isActive != true) {
                haPublishJob = scope.launch {
                    delay(waitMs)
                    val latestSettings = prefs.settings.value
                    if (!latestSettings.haAutoPublish || latestSettings.haWebhookUrl.isBlank()) return@launch
                    val latest = WearSyncBridge.buildSnapshot(this@OpenHearService)
                    synchronized(haPublishLock) {
                        lastHaPublishMs = System.currentTimeMillis()
                        lastHaStateSig = haStateSignature(latest)
                        haPublishJob = null
                    }
                    HomeAssistantPublisher.publishSnapshot(this@OpenHearService, latest)
                }
            }
        }
    }

    private fun startSupervisor() {
        DemoController.deactivate()
        supervisor?.cancel()
        supervisor = scope.launch { discoverAndSupervise() }
    }

    private fun superviseNew(address: String) {
        if (supervised.any { it.equals(address, ignoreCase = true) }) return
        val dev = runCatching {
            getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)
        }.getOrNull() ?: return
        val parent = supervisor
        if (parent?.isActive == true) {
            scope.launch(parent) { superviseAid(dev, BondStore(this@OpenHearService)) }
        } else {
            startSupervisor()
        }
    }

    private suspend fun discoverAndSupervise() = coroutineScope {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            addLog("Bluetooth is off")
            return@coroutineScope
        }
        val store = BondStore(this@OpenHearService)
        val known = store.knownAddresses()
        val aids = runCatching { adapter.bondedDevices.filter { AidFilter.isCandidate(it, known) } }
            .getOrDefault(emptyList())
        if (aids.isEmpty()) {
            addLog("No bonded hearing aids found — use Setup -> Pair or Demo mode")
            return@coroutineScope
        }
        addLog("Found ${aids.size} bonded candidate(s): ${aids.joinToString { "${it.name} (${it.address.takeLast(5)})" }}")
        aids.forEach { d -> launch { superviseAid(d, store) } }
    }

    private enum class Outcome { ENDED, RETRY, NEEDS_PAIRING, BLOCKED, TAKEN_OVER, UNSUPPORTED, STALE, KICKED }

    private suspend fun superviseAid(device: BluetoothDevice, store: BondStore) {
        val address = device.address
        if (!supervised.add(address)) return
        prefs.sideOf(address)?.let { saved -> sides.update { it + (address to saved) } }

        val engine = ButtonEngine(
            scope = scope,
            doubleEnabled = {
                val side = sides.value[address] ?: prefs.sideOf(address)
                mappings.get(side, ButtonGesture.DOUBLE).let {
                    it != MappedAction.AID_DEFAULT && it != MappedAction.NONE
                }
            },
        ) { gesture -> onGesture(address, gesture) }

        val gatt = GattClient(this, device)
        synchronized(clients) { clients += gatt }
        var backoff = 2_000L
        var attempt = 0
        var direct = true
        var consecutiveStallFailures = 0
        var stalledDetail: String? = null
        try {
            supervisorScope {
                var current: Job? = null
                val wake = Channel<Unit>(Channel.CONFLATED)
                launch {
                    kick.collect { a ->
                        if ((a == null || a.equals(address, ignoreCase = true)) &&
                            links.value[address]?.phase == LinkPhase.CONNECTING
                        ) {
                            wake.trySend(Unit)
                            current?.cancel()
                        }
                    }
                }
                while (true) {
                    if (bluetoothLinkResetting.value) {
                        bluetoothLinkResetting.filter { !it }.first()
                    }
                    while (wake.tryReceive().isSuccess) Unit
                    val patience = RECONNECT_PATIENCE_MS.getOrNull(attempt)
                    val currentlyStalled = GattPolicy.shouldFlagStalledLink(consecutiveStallFailures)
                    val run = async {
                        runSession(
                            device = device,
                            gatt = gatt,
                            store = store,
                            engine = engine,
                            patienceMs = patience,
                            direct = direct,
                            stalledDetail = if (currentlyStalled) stalledDetail else null,
                            onConnected = {
                                consecutiveStallFailures = 0
                                stalledDetail = null
                            },
                        )
                    }
                    current = run
                    val outcome = try {
                        run.await()
                    } catch (e: CancellationException) {
                        if (!isActive) throw e
                        Outcome.KICKED
                    } catch (e: StalledLinkException) {
                        addLog("${shortAddr(address)}: ${e.message}")
                        if (AudioRoutingController.isDeviceConnectedInBluetooth(this@OpenHearService, address)) {
                            consecutiveStallFailures++
                            stalledDetail = e.detail
                        } else {
                            consecutiveStallFailures = 0
                            stalledDetail = null
                        }
                        Outcome.RETRY
                    } catch (t: Throwable) {
                        addLog("${shortAddr(address)}: ${t.message ?: t.javaClass.simpleName}")
                        consecutiveStallFailures = 0
                        stalledDetail = null
                        Outcome.RETRY
                    }
                    current = null
                    direct = false
                    when (outcome) {
                        Outcome.STALE -> {
                            consecutiveStallFailures = 0
                            stalledDetail = null
                            attempt++
                            direct = true
                            continue
                        }
                        Outcome.KICKED -> {
                            consecutiveStallFailures = 0
                            stalledDetail = null
                            backoff = 2_000L
                            attempt = 0
                            direct = true
                            addLog("${shortAddr(address)}: reconnecting on demand")
                            continue
                        }
                        Outcome.UNSUPPORTED -> {
                            coroutineContext.cancelChildren()
                            return@supervisorScope
                        }
                        Outcome.NEEDS_PAIRING -> {
                            consecutiveStallFailures = 0
                            stalledDetail = null
                            bondsChanged.first { it.equals(address, ignoreCase = true) }
                            backoff = 2_000L
                            direct = true
                            continue
                        }
                        Outcome.BLOCKED -> {
                            consecutiveStallFailures = 0
                            stalledDetail = null
                            withTimeoutOrNull(60_000) {
                                bondsChanged.first { it.equals(address, ignoreCase = true) }
                            }
                            continue
                        }
                        Outcome.TAKEN_OVER -> {
                            consecutiveStallFailures = 0
                            stalledDetail = null
                            takeBack.first()
                            backoff = 2_000L
                            direct = true
                            continue
                        }
                        Outcome.ENDED -> {
                            consecutiveStallFailures = 0
                            stalledDetail = null
                            backoff = 3_000L
                            attempt = 0
                            direct = true
                        }
                        Outcome.RETRY -> {
                            if (GattPolicy.shouldAutoResetBluetoothLink(
                                    consecutiveStallFailures = consecutiveStallFailures,
                                    nowMs = SystemClock.elapsedRealtime(),
                                    lastResetMs = lastAutoBtResetMs,
                                    isCallOrMediaActive = AudioRoutingController.isCallOrMediaActive(this@OpenHearService),
                                    isSystemConnected = AudioRoutingController.isDeviceConnectedInBluetooth(this@OpenHearService, address),
                                    hasShizuku = AudioRoutingController.state.value.shizuku.canControl,
                                )
                            ) {
                                val targets = if (connected.value == 0) {
                                    supervised.toList().ifEmpty { listOf(address) }
                                } else {
                                    listOf(address)
                                }
                                val resetOk = performBluetoothLinkReset(
                                    targetAddresses = targets,
                                    reason = "auto: ${stalledDetail ?: "stalled GATT"}",
                                    automatic = true,
                                )
                                if (resetOk) {
                                    consecutiveStallFailures = 0
                                    stalledDetail = null
                                    backoff = 2_000L
                                    attempt = 0
                                    direct = true
                                    delay(1_000L)
                                    continue
                                }
                            }
                        }
                    }
                    val flaggedStalled = GattPolicy.shouldFlagStalledLink(consecutiveStallFailures)
                    setLink(
                        address = address,
                        phase = LinkPhase.CONNECTING,
                        detail = if (flaggedStalled) stalledDetail else null,
                        recovering = RECONNECT_PATIENCE_MS.getOrNull(attempt) != null || flaggedStalled,
                        stalledLink = flaggedStalled,
                    )
                    val kickedDuringBackoff = withTimeoutOrNull(backoff) {
                        wake.receive()
                        true
                    } == true
                    if (kickedDuringBackoff) {
                        consecutiveStallFailures = 0
                        stalledDetail = null
                        backoff = 2_000L
                        attempt = 0
                        direct = true
                        addLog("${shortAddr(address)}: reconnecting on demand")
                    } else {
                        backoff = (backoff * 2).coerceAtMost(30_000L)
                    }
                }
            }
        } finally {
            gatt.close()
            synchronized(clients) { clients -= gatt }
            supervised.remove(address)
        }
    }

    private suspend fun performBluetoothLinkReset(
        targetAddresses: List<String>,
        reason: String,
        automatic: Boolean,
    ): Boolean = btResetMutex.withLock {
        val now = SystemClock.elapsedRealtime()
        if (automatic && lastAutoBtResetMs > 0L && now - lastAutoBtResetMs < GattPolicy.AUTO_BT_RESET_COOLDOWN_MS) {
            return@withLock false
        }
        if (automatic && AudioRoutingController.isCallOrMediaActive(this@OpenHearService)) {
            return@withLock false
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return@withLock false
        val uniqueAddrs = targetAddresses.map { it.uppercase() }.distinct()
        val devices = uniqueAddrs.mapNotNull { addr ->
            runCatching { adapter.getRemoteDevice(addr) }.getOrNull()
        }
        if (devices.isEmpty()) return@withLock false

        bluetoothLinkResetting.value = true
        try {
            addLog("Resetting Bluetooth link ($reason) for ${uniqueAddrs.joinToString("/") { shortAddr(it) }}")
            // Close our local GATT clients first so OpenHear does not keep the stale ACL alive
            // while Android disconnects the system LE Audio / HAP / VCS / Battery profiles.
            synchronized(clients) { clients.toList() }
                .filter { c -> uniqueAddrs.any { it.equals(c.device.address, ignoreCase = true) } }
                .forEach { c ->
                    c.refreshCache()
                    runCatching { c.close() }
                }
            val result = AudioRoutingController.resetHearingAidBluetoothLink(
                context = this@OpenHearService,
                devices = devices,
                automatic = automatic,
            )
            if (automatic && result.disconnected) {
                lastAutoBtResetMs = SystemClock.elapsedRealtime()
            }
            if (result.succeeded) {
                uniqueAddrs.forEach { addr ->
                    val sideName = sides.value[addr]?.name ?: prefs.sideOf(addr)?.name ?: "UNKNOWN"
                    db.recordConnectionEvent(addr, sideName, "RECOVERY", 0, "Bluetooth link reset ($reason)")
                    setLink(addr, LinkPhase.CONNECTING, detail = "Reconnecting…", recovering = true, stalledLink = false)
                    kickReconnect(addr, force = true)
                }
            } else if (result.disconnected) {
                addLog("Bluetooth link disconnected ($reason) but profile reconnect failed — retry or reconnect in Bluetooth Settings")
                uniqueAddrs.forEach { addr -> kickReconnect(addr, force = true) }
            } else {
                addLog("Bluetooth link reset failed ($reason) — verify Shizuku or toggle hearing aids in Bluetooth Settings")
            }
            result.succeeded
        } finally {
            bluetoothLinkResetting.value = false
        }
    }

    private fun setLink(
        address: String,
        phase: LinkPhase,
        detail: String? = null,
        recovering: Boolean = false,
        stalledLink: Boolean = false,
    ) {
        links.update { it + (address to LinkState(phase, detail, recovering, stalledLink)) }
    }

    private fun shortAddr(address: String): String =
        sides.value[address]?.shortLabel ?: address.takeLast(5)

    private suspend fun runSession(
        device: BluetoothDevice,
        gatt: GattClient,
        store: BondStore,
        engine: ButtonEngine,
        patienceMs: Long?,
        direct: Boolean,
        stalledDetail: String? = null,
        onConnected: () -> Unit = {},
    ): Outcome = coroutineScope {
        val address = device.address
        setLink(
            address = address,
            phase = LinkPhase.CONNECTING,
            detail = stalledDetail,
            recovering = patienceMs != null || stalledDetail != null,
            stalledLink = stalledDetail != null,
        )
        var up = false
        if (direct) {
            up = try {
                gatt.connect(timeoutMs = 10_000, autoConnect = false)
                true
            } catch (_: TimeoutCancellationException) {
                false
            } catch (_: IOException) {
                false
            }
        }
        if (!up) {
            try {
                gatt.connect(timeoutMs = patienceMs, autoConnect = true)
            } catch (_: TimeoutCancellationException) {
                gatt.close()
                return@coroutineScope Outcome.STALE
            }
        }
        val svcs = gatt.serviceUuids().map { it.toString().uppercase() }
        if (!gatt.hasService(Gn.SERVICE)) {
            addLog("$address: no GN 0xFEFE service (skipping)")
            setLink(address, LinkPhase.UNSUPPORTED, "No GN control service")
            gatt.close()
            return@coroutineScope Outcome.UNSUPPORTED
        }

        val session = GnSession(gatt, this)
        var counted = false
        var collector: Job? = null
        try {
            // Unencrypted DIS + BAS + side readable even BEFORE GN boot bond; skip redundant
            // DIS reads on reconnects once hardware metadata is already cached for this address.
            if (info.value[address]?.model == null) {
                readUnencryptedInfo(address, gatt, svcs)
            } else if (info.value[address]?.gattServices != svcs) {
                info.update { m -> m[address]?.let { cur -> m + (address to cur.copy(gattServices = svcs)) } ?: m }
            }
            readBasBattery(address, gatt)
            if (sides.value[address] == null) {
                try {
                    val sByte = gatt.read(Gn.SIDE).firstOrNull()?.toInt()?.and(0xff)
                    Side.fromHandleByte(sByte ?: -1)?.let { side ->
                        prefs.rememberSide(address, side)
                        sides.update { it + (address to side) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!gatt.isLinkAlive()) throw e
                }
            }

            session.prepare()
            val inf = session.info
            val platform = session.platform
            val rawVer = inf?.let { "${it.protocolVersion}.${it.handleListVersion}" }
            info.update { m ->
                val cur = m[address] ?: AidDeviceInfo()
                m + (address to cur.copy(
                    protocolLabel = platform?.label ?: "GN v${rawVer ?: "?"} (read-only)",
                    protocolRaw = rawVer,
                    readOnly = platform == null,
                    supportsSound = platform?.programSound == true,
                    supportsStream = platform?.streamVolume == true,
                    supportsChirp = platform?.streamVolume == true,
                    supportsPushButton = platform?.pushButton != null,
                    supportsReceiverCheck = platform?.receiverCheck != null,
                ))
            }
            if (platform == null) {
                addLog("${shortAddr(address)}: unrecognized GN v$rawVer — locked read-only for safety")
            }

            val bond = store.load(address)
            if (bond == null) {
                addLog("${shortAddr(address)}: ready for one-time boot bond (GN v$rawVer)")
                setLink(address, LinkPhase.NEEDS_PAIRING, "GN v${rawVer ?: "?"} detected · tap Pair")
                return@coroutineScope Outcome.NEEDS_PAIRING
            }

            val result = session.sessionBond(bond.sharedAppKey, bond.index)
            when (result.code) {
                0 -> Unit
                13, 19, 20 -> {
                    val msg = Frames.authCodeDescription(result.code)
                    addLog("${shortAddr(address)}: $msg")
                    db.recordConnectionEvent(address, sides.value[address]?.name ?: "UNKNOWN", "AUTH_ERROR", result.code, msg)
                    setLink(address, LinkPhase.NEEDS_PAIRING, msg)
                    return@coroutineScope Outcome.NEEDS_PAIRING
                }
                3 -> {
                    val msg = Frames.authCodeDescription(3)
                    addLog("${shortAddr(address)}: $msg")
                    setLink(address, LinkPhase.BLOCKED, msg)
                    return@coroutineScope Outcome.BLOCKED
                }
                else -> {
                    addLog("${shortAddr(address)}: session bond failed (code ${result.code})")
                    return@coroutineScope Outcome.RETRY
                }
            }

            sessions[address] = session
            gatts[address] = gatt
            connected.update { it + 1 }
            counted = true
            onConnected()
            setLink(address, LinkPhase.LINKED, platform?.label ?: "Read-only (v$rawVer)")
            AudioRoutingController.scheduleReconcile(this@OpenHearService, delayMs = 1_500L)
            val sideName = sides.value[address]?.name ?: "UNKNOWN"
            db.recordConnectionEvent(address, sideName, "CONNECTED", 0, "Session bond ok (${platform?.label ?: "v$rawVer"})")
            addLog("${shortAddr(address)}: connected (${info.value[address]?.model ?: device.name}, ${platform?.label ?: "v$rawVer"})")

            runCatching {
                val sideByte = session.readHandle(Handles.SIDE)[0].toInt() and 0xff
                Side.fromHandleByte(sideByte)?.let { side ->
                    prefs.rememberSide(address, side)
                    sides.update { it + (address to side) }
                }
            }
            runCatching {
                val p = session.readHandle(Handles.ACTIVE_PROGRAM)[0].toInt() and 0xff
                val a = session.readHandle(Handles.MIC_ATTENUATION)
                states[address] = AidState(p, a)
                remember(address, p, a)
            }

            val buttonHandle = platform?.pushButton
            val hiStateHandle = platform?.hiState
            val streamTypeHandle = platform?.streamType
            val receiverHandle = platform?.receiverCheck
            session.setNotifyVector(
                listOfNotNull(
                    buttonHandle,
                    Handles.ACTIVE_PROGRAM,
                    Handles.MIC_ATTENUATION,
                    Handles.STREAM_STATUS,
                    streamTypeHandle,
                    hiStateHandle,
                    Handles.STREAMER_ATTENUATION.takeIf { platform?.streamVolume == true },
                    receiverHandle,
                ),
            )

            // Subscribe to both GN coarse battery AND standard SIG BAS exact battery %
            runCatching { gatt.subscribe(Gn.BATTERY) }
            runCatching { gatt.subscribe(Gn.BAS_LEVEL) }
            launch {
                gatt.notifications.collect { (uuid, data) ->
                    if (data.isEmpty()) return@collect
                    val v = data[0].toInt() and 0xff
                    when (uuid) {
                        Gn.BATTERY -> {
                            ui.update { m ->
                                val st = m[address] ?: AidUiState()
                                m + (address to st.copy(batteryCoarse = v))
                            }
                            recordBatterySample(address)
                        }
                        Gn.BAS_LEVEL -> if (v in 0..100) {
                            ui.update { m ->
                                val st = m[address] ?: AidUiState()
                                m + (address to st.copy(batteryExact = v))
                            }
                            recordBatterySample(address)
                        }
                    }
                }
            }

            runCatching { refreshState(address, session, gatt) }
                .onFailure { addLog("${shortAddr(address)}: initial refresh failed: ${it.message}") }
            runCatching { readAndRecordRssi(address) }
            runCatching { readBassStates(address, gatt) }
            runCatching { stream.onConnect(address, session, info.value[address]?.cros == true) }
                .onFailure { addLog("${shortAddr(address)}: stream init failed: ${it.message}") }
            runCatching {
                val i = info.value[address]
                sound.onConnect(address, session, i?.serial, i?.cros == true)
            }.onFailure { addLog("${shortAddr(address)}: sound init failed: ${it.message}") }
            recordBatterySample(address)
            maybeScheduleStartupScene(address, exitedCharger = false)

            collector = launch {
                session.events.collect { (type, body) ->
                    if (type != Frames.TYPE_NOTIFY) return@collect
                    for (v in Frames.parseHandleValues(body)) {
                        when (v.handle) {
                            buttonHandle -> onButton(address, engine, v.data)
                            hiStateHandle -> if (v.data.isNotEmpty()) {
                                val b = v.data[0].toInt() and 0xff
                                val wasInCase = Frames.isChargingOrInCase(ui.value[address]?.hiState)
                                ui.update { m -> m[address]?.let { s -> m + (address to s.copy(hiState = b)) } ?: m }
                                recordBatterySample(address)
                                if (wasInCase && !Frames.isChargingOrInCase(b)) {
                                    maybeScheduleStartupScene(address, exitedCharger = true)
                                }
                            }
                            streamTypeHandle -> if (v.data.isNotEmpty()) {
                                val stVal = v.data[0].toInt() and 0xff
                                ui.update { m -> m[address]?.let { s -> m + (address to s.copy(streamType = stVal)) } ?: m }
                                sound.publish()
                            }
                            receiverHandle -> stream.receiver(address, v.data, info.value[address]?.cros == true)
                            Handles.ACTIVE_PROGRAM -> if (v.data.isNotEmpty()) {
                                val p = v.data[0].toInt() and 0xff
                                states[address] = (states[address] ?: AidState()).copy(program = p)
                                remember(address, p, states[address]?.attenuation)
                                ui.update { m ->
                                    m[address]?.let { s ->
                                        val pName = s.programs.firstOrNull { it.first == p }?.second
                                        trackProgramSpan(p, prefs.displayProgramName(p, pName))
                                        m + (address to s.copy(program = p, programName = pName, confirmedAt = System.currentTimeMillis()))
                                    } ?: m
                                }
                                sound.programChanged(address)
                                launch { stream.reread(address) }
                                maybeRevert(address)
                            }
                            Handles.STREAM_STATUS -> if (v.data.isNotEmpty()) {
                                val ss = v.data[0].toInt() and 0xff
                                ui.update { m -> m[address]?.let { s -> m + (address to s.copy(streamStatus = ss)) } ?: m }
                            }
                            Handles.STREAMER_ATTENUATION -> stream.level(address, v.data)
                            Handles.MIC_ATTENUATION -> {
                                val a = v.data.copyOf()
                                states[address] = (states[address] ?: AidState()).copy(attenuation = a)
                                remember(address, states[address]?.program, a)
                                ui.update { m ->
                                    m[address]?.let { s ->
                                        m + (address to s.copy(volume = a.getOrNull(1)?.toInt()?.and(0xff), confirmedAt = System.currentTimeMillis()))
                                    } ?: m
                                }
                                maybeRevert(address)
                            }
                        }
                    }
                }
            }

            val taken = merge(
                gatt.linkUp.filter { !it }.map { false },
                session.desync.filter { it }.map { true },
            ).first()
            val now = System.currentTimeMillis()
            val scanningNow = handleScanJob?.isActive == true
            val repeat = !scanningNow && now - (lastDesync[address] ?: 0L) < 60_000L
            if (taken && !scanningNow) lastDesync[address] = now
            val sideLbl = sides.value[address]?.name ?: "UNKNOWN"
            when {
                taken && scanningNow -> {
                    addLog("${shortAddr(address)}: counter reset during handle scan, re-authenticating")
                    Outcome.RETRY
                }
                taken && !repeat -> {
                    addLog("${shortAddr(address)}: frame counter out of step, re-authenticating")
                    db.recordConnectionEvent(address, sideLbl, "RECOVERY", 0, "Counter resync")
                    Outcome.RETRY
                }
                taken -> {
                    addLog("${shortAddr(address)}: another app (e.g. Smart 3D) took over the link")
                    db.recordConnectionEvent(address, sideLbl, "TAKEN_OVER", 0, "Another app authenticated")
                    setLink(address, LinkPhase.TAKEN_OVER, "Another app logged in (Smart 3D?)")
                    Outcome.TAKEN_OVER
                }
                gatt.wedgedBusy -> {
                    addLog("${shortAddr(address)}: GATT busy lock wedged — reconnecting")
                    db.recordConnectionEvent(address, sideLbl, "RECOVERY", 0, "GATT busy lock reset")
                    Outcome.RETRY
                }
                else -> {
                    val code = gatt.lastDisconnectStatus
                    val reason = gattStatusName(code)
                    addLog("${shortAddr(address)}: link lost ($reason, status $code)")
                    db.recordConnectionEvent(address, sideLbl, "DISCONNECTED", code, reason)
                    checkDropAlert(address, sideLbl, code)
                    Outcome.ENDED
                }
            }
        } catch (e: TimeoutCancellationException) {
            if (!counted) {
                gatt.refreshCache()
                throw StalledLinkException("Bluetooth GATT timed out (unresponsive ACL)", e)
            }
            throw e
        } catch (e: GattStatusException) {
            if (!counted && GattPolicy.isLinkEncryptionFailure(e.status)) {
                gatt.refreshCache()
                throw StalledLinkException("Bluetooth link encryption failed (status ${e.status})", e)
            }
            throw e
        } catch (e: IOException) {
            if (!counted && gatt.wedgedBusy) {
                gatt.refreshCache()
                throw StalledLinkException("Bluetooth GATT busy lock stalled", e)
            }
            throw e
        } finally {
            coroutineContext.cancelChildren()
            collector?.cancel()
            session.close()
            sessions.remove(address)
            gatts.remove(address)
            preGesture.remove(address)
            partnersPre.remove(address)
            target.remove(address)
            pendingUntil.remove(address)
            if (counted) {
                lastDisconnectedAt[address] = System.currentTimeMillis()
                lastDisconnectCode[address] = gatt.lastDisconnectStatus
                connected.update { (it - 1).coerceAtLeast(0) }
                if (connected.value == 0) flushProgramSpan()
                saveLastSeenAsync(address)
            }
            ui.update { it - address }
            sound.forget(address)
            gatt.close()
        }
    }

    private fun gattStatusName(code: Int): String = when (code) {
        0 -> "Clean disconnect"
        8 -> "Supervision timeout (status 8)"
        19 -> "Aid ended connection (charger/off)"
        22 -> "Phone / LE Audio reset (status 22)"
        34 -> "LL response timeout (status 34)"
        133 -> "Generic GATT error (133)"
        else -> "GATT status $code"
    }

    private fun shortDropCause(code: Int): String = when (code) {
        8 -> "RF timeout"
        22 -> "LE Audio/phone reset"
        34 -> "LL timeout"
        133 -> "GATT 133"
        else -> "status $code"
    }

    private fun checkDropAlert(address: String, sideName: String, lastCode: Int) {
        if (lastCode == 0 || lastCode == 19) return
        val s = prefs.settings.value
        if (!s.disconnectAlertEnabled) return
        val now = System.currentTimeMillis()
        if (now - lastDropAlertMs < 30 * 60_000L) return
        val since = now - 3_600_000L
        val count = db.dropCountSince(since, sideName)
        if (count >= s.frequentDropAlertThreshold) {
            lastDropAlertMs = now
            val lbl = sides.value[address]?.label ?: address.takeLast(5)
            val causes = db.dropStatusCountsSince(since, sideName)
                .entries
                .take(3)
                .joinToString(", ") { (code, n) -> "${n}× ${shortDropCause(code)}" }
            val body = if (causes.isNotEmpty()) {
                "Causes: $causes. Check BLE interference or background audio apps."
            } else {
                "Check BLE interference or other audio apps probing GATT."
            }
            postAlert(
                NOTIF_ALERT_BASE + 7,
                "Frequent $lbl aid drops ($count/hr)",
                body,
            )
        }
    }

    private fun saveLastSeenAsync(address: String) {
        val side = sides.value[address]?.name ?: prefs.sideOf(address)?.name ?: "UNKNOWN"
        val st = ui.value[address]
        val inf = info.value[address]
        val now = System.currentTimeMillis()
        scope.launch {
            val loc = LocationHelper.lastKnown(this@OpenHearService)
            db.upsertLastSeen(
                LastSeenRecord(
                    address = address,
                    side = side,
                    timestampMs = now,
                    latitude = loc?.latitude,
                    longitude = loc?.longitude,
                    accuracyM = loc?.accuracy,
                    batteryPercent = st?.displayBatteryPercent,
                    model = inf?.model,
                    firmware = inf?.firmware,
                    protocolLabel = inf?.protocolLabel,
                ),
            )
        }
    }

    private suspend fun readOptional(gatt: GattClient, uuid: java.util.UUID): ByteArray? = try {
        gatt.read(uuid)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (!gatt.isLinkAlive()) throw e
        null
    }

    private suspend fun readUnencryptedInfo(address: String, gatt: GattClient, svcs: List<String>) {
        fun str(b: ByteArray) = String(b, Charsets.UTF_8).trim('\u0000', ' ')
        val mfg = readOptional(gatt, Gn.DIS_MANUFACTURER)?.let(::str)
        val model = readOptional(gatt, Gn.DIS_MODEL)?.let(::str)
        val fw = readOptional(gatt, Gn.DIS_FIRMWARE)?.let(::str)
        val hw = readOptional(gatt, Gn.DIS_HARDWARE)?.let(::str)
        val serial = readOptional(gatt, Gn.DIS_SERIAL)?.let(::str)
        val cros = model?.startsWith("CX", ignoreCase = true) == true
        info.update { m ->
            val cur = m[address] ?: AidDeviceInfo()
            m + (address to cur.copy(
                manufacturer = mfg ?: cur.manufacturer,
                model = model ?: cur.model,
                firmware = fw ?: cur.firmware,
                hardware = hw ?: cur.hardware,
                serial = serial ?: cur.serial,
                cros = cros,
                gattServices = svcs,
            ))
        }
    }

    private suspend fun readBasBattery(address: String, gatt: GattClient) {
        val exact = readOptional(gatt, Gn.BAS_LEVEL)?.firstOrNull()?.toInt()?.and(0xff)
            ?.takeIf { it in 0..100 }
        val coarse = readOptional(gatt, Gn.BATTERY)?.firstOrNull()?.toInt()?.and(0xff)
        if (exact != null || coarse != null) {
            ui.update { m ->
                val cur = m[address] ?: AidUiState()
                m + (address to cur.copy(
                    batteryExact = exact ?: cur.batteryExact,
                    batteryCoarse = coarse ?: cur.batteryCoarse,
                ))
            }
            recordBatterySample(address)
        }
    }

    private fun recordBatterySample(address: String) {
        val st = ui.value[address] ?: return
        val pct = st.displayBatteryPercent ?: return
        val charging = Frames.isCharging(st.hiState)
        val inCase = Frames.isInCharger(st.hiState)
        val side = sides.value[address]?.name ?: prefs.sideOf(address)?.name ?: "UNKNOWN"
        db.recordBattery(address, side, pct, st.batteryCoarse, charging, inCase)
        val est = if (charging || inCase) null else db.estimateHoursRemaining(address, pct)
        ui.update { m -> m[address]?.let { s -> m + (address to s.copy(estimatedHoursLeft = est)) } ?: m }
        maybeAlertLowBattery(address, pct, charging || inCase)
    }

    private fun trackProgramSpan(index: Int, name: String) {
        val now = System.currentTimeMillis()
        val prev = activeProgramSpan
        if (prev != null && prev.second != index) {
            db.recordProgramSpan(prev.first, now, prev.second, prev.third)
            activeProgramSpan = Triple(now, index, name)
        } else if (prev == null) {
            activeProgramSpan = Triple(now, index, name)
        }
    }

    private fun flushProgramSpan() {
        val prev = activeProgramSpan ?: return
        activeProgramSpan = null
        db.recordProgramSpan(prev.first, System.currentTimeMillis(), prev.second, prev.third)
    }

    private fun readBassStates(address: String, gatt: GattClient) {
        // Android's Bluetooth APEX (`GattUtil.LE_AUDIO_SERVICE_UUIDS`) restricts BASS (`0x184F`)
        // to `BLUETOOTH_PRIVILEGED`; calling `BluetoothGatt.readCharacteristic(0x2BC8)` from an
        // unprivileged app throws `SecurityException` after `BluetoothGatt` sets `mDeviceBusy = true`
        // and leaks the lock permanently. Detect Auracast support strictly from the locally
        // discovered service list instead of performing a restricted GATT read.
        val has = gatt.hasService(Auracast.BASS_SERVICE)
        ui.update { m ->
            m[address]?.let { s ->
                if (s.hasBass == has) m
                else m + (address to s.copy(hasBass = has))
            } ?: m
        }
    }

    private suspend fun readAndRecordRssi(address: String) {
        val g = gatts[address] ?: return
        runCatching {
            val rssi = g.readRssi()
            ui.update { m -> m[address]?.let { s -> m + (address to s.copy(rssi = rssi)) } ?: m }
            rssiHistory.update { m ->
                val cur = (m[address].orEmpty() + rssi).takeLast(12)
                m + (address to cur)
            }
        }
    }

    private suspend fun readProgram(session: GnSession, index: Int): Pair<String?, Int?> {
        val name = runCatching {
            if (session.platform != null) {
                session.writeHandle(Handles.PROGRAM_NAME_SELECTOR, byteArrayOf(index.toByte()))
                String(session.readHandle(Handles.PROGRAM_NAME), Charsets.UTF_8).trim('\u0000', ' ').ifBlank { null }
            } else null
        }.getOrNull()
        val cat = if (session.platform?.streamVolume == true) {
            runCatching { session.readHandle(Handles.PROGRAM_CATEGORY).firstOrNull()?.toInt()?.and(0xff) }.getOrNull()
        } else null
        return name to cat
    }

    private suspend fun refreshState(address: String, session: GnSession, gatt: GattClient) {
        val exact = runCatching { gatt.read(Gn.BAS_LEVEL).firstOrNull()?.toInt()?.and(0xff) }
            .getOrNull()?.takeIf { it in 0..100 }
        val coarse = runCatching { gatt.read(Gn.BATTERY).firstOrNull()?.toInt()?.and(0xff) }.getOrNull()
        val tapRaw = session.platform?.tapConfig?.let { h -> runCatching { session.readHandle(h) }.getOrNull() }
        val tap = tapRaw?.takeIf { it.size >= 2 }?.let { (it[0].toInt() and 0xff) or ((it[1].toInt() and 0xff) shl 8) }
        val mask = runCatching { session.readHandle(Handles.AVAILABLE_PROGRAMS) }.getOrNull()
        val indices = mask?.let { Frames.programIndices(it) } ?: emptyList()
        val active = runCatching { session.readHandle(Handles.ACTIVE_PROGRAM)[0].toInt() and 0xff }.getOrNull()
        val progInfo = indices.associateWith { idx -> readProgram(session, idx) }
        val names = indices.map { idx -> idx to (progInfo[idx]?.first ?: "Program ${idx + 1}") }
        val categories = progInfo.mapNotNull { (idx, v) -> v.second?.let { idx to it } }.toMap()
        val environments = runCatching {
            ProgramNames.parseEnvironmentIds(session.readHandle(Handles.ENVIRONMENT_ID))
        }.getOrDefault(emptyList())
        val vol = runCatching { session.readHandle(Handles.MIC_ATTENUATION)[1].toInt() and 0xff }.getOrNull()
        val blob = if (session.platform?.standardFeatures == true) {
            runCatching { session.readHandle(Handles.ALL_STANDARD_FEATURES) }.getOrNull()
        } else null
        val features = blob?.let { StandardFeatures.decodePrograms(it).getOrNull(active ?: 0) }.orEmpty()
        val hiState = session.platform?.hiState?.let { h ->
            runCatching { session.readHandle(h)[0].toInt() and 0xff }.getOrNull()
        }
        val streamStatus = runCatching { session.readHandle(Handles.STREAM_STATUS)[0].toInt() and 0xff }.getOrNull()
        val streamType = session.platform?.streamType?.let { h ->
            runCatching { session.readHandle(h)[0].toInt() and 0xff }.getOrNull()
        }
        val prev = ui.value[address]
        val activeRawName = names.firstOrNull { it.first == active }?.second
        if (active != null) trackProgramSpan(active, prefs.displayProgramName(active, activeRawName))

        ui.update {
            it + (address to AidUiState(
                batteryCoarse = coarse ?: prev?.batteryCoarse,
                batteryExact = exact ?: prev?.batteryExact,
                estimatedHoursLeft = prev?.estimatedHoursLeft,
                hiState = hiState,
                program = active,
                programName = activeRawName,
                programs = names,
                volume = vol,
                tap = tap,
                streamStatus = streamStatus,
                streamType = streamType,
                rssi = prev?.rssi,
                features = features,
                confirmedAt = System.currentTimeMillis(),
                sound = prev?.sound,
                streamControl = prev?.streamControl ?: false,
                streamAttenuation = prev?.streamAttenuation,
                micDefault = prev?.micDefault,
                streamDefault = prev?.streamDefault,
                programCategories = categories,
                environments = environments,
                tinnitusPrograms = prev?.tinnitusPrograms,
                receiver = prev?.receiver,
                hasBass = prev?.hasBass,
                bassStates = prev?.bassStates.orEmpty(),
            ))
        }
        sound.publish()
    }

    private suspend fun handleCommand(c: Cmd) {
        when (c) {
            is Cmd.SetDemoMode -> {
                prefs.update { it.copy(demoMode = c.enabled) }
                if (c.enabled) {
                    supervisor?.cancel()
                    synchronized(clients) { clients.toList() }.forEach { runCatching { it.close() } }
                    sessions.clear()
                    gatts.clear()
                    DemoController.activate()
                    addLog("Demo mode enabled")
                } else {
                    DemoController.deactivate()
                    addLog("Demo mode disabled — starting live BLE supervisor")
                    startSupervisor()
                }
                AudioRoutingController.refresh(this)
                requestSyncNow.tryEmit(Unit)
            }
            is Cmd.ToggleDemoStream -> DemoController.toggleSimulatedStream()
            is Cmd.ResetBluetoothLink -> {
                val targets = c.addresses?.takeIf { it.isNotEmpty() }
                    ?: links.value.entries
                        .filter { it.value.phase == LinkPhase.CONNECTING && it.value.stalledLink }
                        .map { it.key }
                        .ifEmpty { supervised.toList() }
                if (targets.isNotEmpty()) {
                    scope.launch {
                        performBluetoothLinkReset(targets, reason = "manual", automatic = false)
                    }
                }
            }
            is Cmd.SelectProgram -> selectProgram(c.address, c.index)
            is Cmd.SelectProgramAll -> {
                sessions.keys.filter { info.value[it]?.cros != true }.forEach { addr ->
                    selectProgram(addr, c.index)
                }
            }
            is Cmd.NextProgram -> {
                val lead = sessions.keys.firstOrNull { info.value[it]?.cros != true } ?: return
                val st = ui.value[lead] ?: return
                val list = st.programs.map { it.first }
                if (list.isEmpty()) return
                val curIdx = list.indexOf(st.program).takeIf { it >= 0 } ?: 0
                val next = list[(curIdx + 1) % list.size]
                sessions.keys.filter { info.value[it]?.cros != true }.forEach { selectProgram(it, next) }
            }
            is Cmd.SetVolume -> setVolume(c.address, c.value)
            is Cmd.SetVolumeStepAll -> {
                sessions.keys.toList().forEach { addr ->
                    val st = ui.value[addr]
                    val d = st?.micDefault
                    val v = if (d != null && StreamVolume.step(d) == c.step) d else StreamVolume.attenuationOf(c.step)
                    setVolume(addr, v)
                }
            }
            is Cmd.VolumeAll -> {
                sessions.keys.toList().forEach { addr ->
                    val st = ui.value[addr] ?: return@forEach
                    val now = st.volume ?: return@forEach
                    val base = if (now == 0) lastAudible[addr] ?: st.micDefault ?: 0xAA else now
                    setVolume(addr, StreamVolume.stepped(base, c.steps, st.micDefault))
                }
            }
            is Cmd.Mute -> {
                val targets = c.address?.let { listOf(it) } ?: sessions.keys.toList()
                val mute = c.on ?: targets.any { (ui.value[it]?.volume ?: 0) > 0 }
                targets.forEach { addr ->
                    if (mute) setVolume(addr, 0)
                    else setVolume(addr, lastAudible[addr] ?: ui.value[addr]?.micDefault ?: 0xAA)
                }
            }
            is Cmd.RefreshRssi -> {
                val targets = c.address?.let { listOf(it) } ?: gatts.keys.toList()
                targets.forEach { readAndRecordRssi(it) }
            }
            is Cmd.RefreshBass -> {
                val targets = c.address?.let { listOf(it) } ?: gatts.keys.toList()
                targets.forEach { addr -> gatts[addr]?.let { g -> readBassStates(addr, g) } }
            }
            is Cmd.Tap -> {
                val session = sessions[c.address] ?: return
                val h = session.platform?.tapConfig ?: return
                val cur = session.readHandle(h)
                var v = (cur[0].toInt() and 0xff) or ((cur[1].toInt() and 0xff) shl 8)
                c.calls?.let { v = if (it) v or 0x0002 else v and 0x0002.inv() }
                c.program?.let { v = if (it) v or 0x0001 else v and 0x0001.inv() }
                session.writeHandle(h, byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte()))
                val back = session.readHandle(h)
                val confirmed = (back[0].toInt() and 0xff) or ((back[1].toInt() and 0xff) shl 8)
                ui.update { m -> m[c.address]?.let { s -> m + (c.address to s.copy(tap = confirmed, confirmedAt = System.currentTimeMillis())) } ?: m }
                addLog("${shortAddr(c.address)}: tap config -> 0x%04X".format(confirmed))
            }
            is Cmd.Forget -> {
                BondStore(this).clear(c.address)
                addLog("${shortAddr(c.address)}: bond cleared")
                gatts[c.address]?.close()
            }
            is Cmd.SoundPreset -> sound.applyPreset(c.program, c.kind, c.targetAddress)
            is Cmd.SoundEq -> sound.setEq(c.program, c.eq, c.targetAddress)
            is Cmd.SoundProGain -> sound.setProGain(c.program, c.crossoverLow, c.crossoverHigh, c.bands, c.targetAddress)
            is Cmd.SoundReset -> sound.reset(c.program, c.targetAddress)
            is Cmd.SoundFeature -> sound.setFeature(c.program, c.position, c.targetAddress)
            is Cmd.TinnitusSet -> sound.setTinnitus(c.program, c.change, c.targetAddress)
            is Cmd.RefreshSoundUi -> sound.publish()
            is Cmd.Chirp -> {
                val count = c.repeat.coerceIn(1, 5)
                val targets = sessions.keys.filter { addr ->
                    info.value[addr]?.cros != true &&
                        (c.side == null || (sides.value[addr] ?: prefs.sideOf(addr)) == c.side)
                }
                repeat(count) { i ->
                    targets.forEach { addr -> sound.playChirp(addr) }
                    if (i < count - 1) delay(650L)
                }
                addLog("chirp -> ${c.side?.label ?: "both"} ×$count")
            }
            is Cmd.StreamLevel -> stream.setLevel(c.value, c.tinnitus)
            is Cmd.StreamMute -> stream.mute(c.on, c.tinnitus)
            is Cmd.MixIn -> {
                stream.mixIn(c.kind)
                sound.publish()
            }
            is Cmd.ApplyScene -> applyScene(c.scene, c.silent, c.targetAddresses, c.reason)
            is Cmd.ReadRawHandle -> {
                val addr = c.address
                val h = c.handle
                val entry = if (h in HandleInspector.BLOCKED_HANDLES) {
                    HandleInspector.fromBlocked(h)
                } else {
                    val session = sessions[addr] ?: return
                    try {
                        val bytes = session.readHandle(h, timeoutMs = 4_000L)
                        HandleInspector.fromBytes(h, bytes)
                    } catch (_: TimeoutCancellationException) {
                        HandleInspector.fromTimeout(h)
                    } catch (e: com.openhear.app.ble.AidError) {
                        HandleInspector.fromError(h, "0x%02X".format(e.code))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        HandleInspector.fromError(h, e.message ?: e.javaClass.simpleName)
                    }
                }
                rawHandleReads.update { m ->
                    val perEar = (m[addr].orEmpty() + (h to entry)).toSortedMap()
                    m + (addr to perEar)
                }
                addLog("${shortAddr(addr)}: H$h -> ${entry.displayValue()}")
            }
            is Cmd.CancelScanHandles -> {
                handleScanGeneration++
                handleScanJob?.cancel()
                handleScanJob = null
                handleScanProgress.value = null
                handleScanAddress.value = null
                addLog("handle scan cancelled")
            }
            is Cmd.ScanHandles -> {
                val gen = ++handleScanGeneration
                handleScanJob?.cancel()
                val addr = c.address
                val startH = c.startHandle.coerceIn(1, 127)
                val maxH = c.maxHandle.coerceIn(startH, 127)
                val targets = c.handles?.filter { it in 1..127 }?.distinct() ?: (startH..maxH).toList()
                val rangeLabel = if (c.handles != null) "${targets.size} known handles" else "$startH..$maxH"
                handleScanJob = scope.launch {
                    val found = LinkedHashMap<Int, HandleReadEntry>(rawHandleReads.value[addr].orEmpty())
                    var errors = 0
                    var timeouts = 0
                    var newlyFound = 0
                    handleScanAddress.value = addr
                    addLog("${shortAddr(addr)}: scanning $rangeLabel…")
                    try {
                        for ((idx, h) in targets.withIndex()) {
                            if (!isActive) break
                            if (h in HandleInspector.BLOCKED_HANDLES) {
                                found[h] = HandleInspector.fromBlocked(h)
                                rawHandleReads.update { it + (addr to found.toSortedMap()) }
                                continue
                            }
                            var session = sessions[addr]
                            if (session == null) {
                                handleScanProgress.value = "${shortAddr(addr)}: waiting for reconnect before H$h…"
                                repeat(24) {
                                    delay(500L)
                                    session = sessions[addr]
                                    if (session != null) return@repeat
                                }
                                if (session == null) {
                                    addLog("${shortAddr(addr)}: scan stopped at H$h (disconnected)")
                                    break
                                }
                                delay(800L)
                            }
                            val activeSession = session
                            val readableCount = found.values.count { it.isReadable }
                            handleScanProgress.value =
                                "${shortAddr(addr)} · H$h (${idx + 1}/${targets.size}) · $readableCount readable"
                            val entry: HandleReadEntry = try {
                                val bytes = activeSession.readHandle(h, timeoutMs = 1_800L)
                                newlyFound++
                                HandleInspector.fromBytes(h, bytes)
                            } catch (_: TimeoutCancellationException) {
                                timeouts++
                                HandleInspector.fromTimeout(h)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: com.openhear.app.ble.AidError) {
                                errors++
                                if (e.code != 0) addLog("${shortAddr(addr)}: H$h -> err 0x%02X".format(e.code))
                                HandleInspector.fromError(h, "0x%02X".format(e.code))
                            } catch (e: Exception) {
                                timeouts++
                                if (sessions[addr] == null) {
                                    addLog("${shortAddr(addr)}: H$h dropped link — waiting to resume at H${h + 1}")
                                    delay(800L)
                                }
                                HandleInspector.fromError(h, e.message ?: "read error")
                            }
                            found[h] = entry
                            rawHandleReads.update { it + (addr to found.toSortedMap()) }
                            delay(if (entry.isReadable) 65L else 120L)
                        }
                        val readableCount = found.values.count { it.isReadable }
                        addLog("${shortAddr(addr)}: scan ($rangeLabel) done ($newlyFound readable, $errors err, $timeouts timeout; $readableCount total)")
                    } finally {
                        if (handleScanGeneration == gen) {
                            handleScanProgress.value = null
                            handleScanAddress.value = null
                        }
                    }
                }
            }
        }
    }

    private suspend fun selectProgram(address: String, index: Int) {
        val session = sessions[address] ?: return
        if (Frames.isChargingOrInCase(ui.value[address]?.hiState)) {
            addLog("${shortAddr(address)}: program change skipped (in charger)")
            return
        }
        session.writeHandle(Handles.ACTIVE_PROGRAM, byteArrayOf(index.toByte()))
        addLog("${shortAddr(address)}: program -> P${index + 1}")
        ui.update { m ->
            m[address]?.let { s ->
                val pName = s.programs.firstOrNull { it.first == index }?.second
                trackProgramSpan(index, prefs.displayProgramName(index, pName))
                m + (address to s.copy(program = index, programName = pName, confirmedAt = System.currentTimeMillis()))
            } ?: m
        }
        sound.programChanged(address)
        stream.reread(address)
    }

    private suspend fun setVolume(address: String, value: Int): Boolean {
        val session = sessions[address] ?: return false
        val v = value.coerceIn(0, 255)
        return runCatching {
            val current = session.readHandle(Handles.MIC_ATTENUATION)
            val now = current[1].toInt() and 0xff
            if (now > 0) lastAudible[address] = now
            val payload = byteArrayOf(current[0], v.toByte())
            session.writeHandle(Handles.MIC_ATTENUATION, payload)
            states[address] = (states[address] ?: AidState()).copy(attenuation = payload)
            remember(address, current[0].toInt() and 0xff, payload)
            ui.update { m ->
                m[address]?.let { s ->
                    m + (address to s.copy(volume = v, confirmedAt = System.currentTimeMillis()))
                } ?: m
            }
            true
        }.getOrElse {
            addLog("${shortAddr(address)}: volume write failed: ${it.message}")
            false
        }
    }

    private fun aidMatchesScene(address: String, scene: FavoriteScene, checkVolume: Boolean = true): Boolean {
        val st = ui.value[address] ?: return true
        val targetProg = scene.program ?: st.program
        if (scene.program != null && st.programs.any { it.first == scene.program } && st.program != scene.program) {
            return false
        }
        if (checkVolume) {
            val wantVol = when (sides.value[address] ?: prefs.sideOf(address)) {
                Side.LEFT -> scene.leftVolumeRaw
                Side.RIGHT -> scene.rightVolumeRaw
                null -> null
            }
            if (wantVol != null && st.volume != null && st.volume != wantVol) return false
        }

        if (targetProg != null) {
            val snd = st.sound
            val preset = scene.presetOrNull()
            val eq = scene.eqOrNull()
            when {
                preset != null && snd != null && preset in snd.presets -> if (snd.active != preset) return false
                scene.hasProGain() -> {
                    if (!sound.matchesProGain(address, targetProg, scene.crossoverLow, scene.crossoverHigh, scene.eqBands)) return false
                    if (eq != null && snd != null && snd.eq != eq) return false
                }
                eq != null && snd != null -> if (snd.eq != eq) return false
            }
            val enh = scene.enhancerOrEmpty()
            if (enh.isNotEmpty() && !sound.matchesEnhancers(address, targetProg, enh)) return false
        }
        return true
    }

    private fun maybeScheduleStartupScene(address: String, exitedCharger: Boolean) {
        val s = prefs.settings.value
        if (s.demoMode || !s.startupSceneEnabled) return
        val scene = s.startupSceneId?.let(favStore::byId) ?: return
        if (info.value[address]?.cros == true) return
        if (Frames.isChargingOrInCase(ui.value[address]?.hiState)) return
        if (aidMatchesScene(address, scene)) return

        val shouldApply = if (!s.startupSceneOnlyAfterReboot) {
            true
        } else {
            val targetProg = scene.program ?: ui.value[address]?.program ?: 0
            val revertedToClinic = sound.isAtFittedBaseline(address, targetProg)
            val prevDisc = lastDisconnectedAt[address]
            val prevCode = lastDisconnectCode[address]
            val awayLong = prevDisc != null && (System.currentTimeMillis() - prevDisc) >= 120_000L
            val chargerDrop = prevCode == 19
            exitedCharger || chargerDrop || awayLong || revertedToClinic
        }
        if (!shouldApply) {
            addLog("${shortAddr(address)}: startup scene skipped (brief drop, keeping active tweaks)")
            return
        }
        pendingStartupAddrs.add(address)
        val reason = if (exitedCharger) "charger exit" else "connect"
        startupApplyJob?.cancel()
        startupApplyJob = scope.launch {
            delay(2_500L)
            val batch = pendingStartupAddrs.toSet()
            pendingStartupAddrs.clear()
            val curSettings = prefs.settings.value
            if (!curSettings.startupSceneEnabled || curSettings.demoMode) return@launch
            val curScene = curSettings.startupSceneId?.let(favStore::byId) ?: return@launch
            val ready = batch.filter { addr ->
                sessions.containsKey(addr) &&
                    info.value[addr]?.cros != true &&
                    !Frames.isChargingOrInCase(ui.value[addr]?.hiState) &&
                    !aidMatchesScene(addr, curScene)
            }.toSet()
            if (ready.isNotEmpty()) {
                commands.trySend(
                    Cmd.ApplyScene(
                        scene = curScene,
                        silent = true,
                        targetAddresses = ready,
                        reason = reason,
                    ),
                )
            }
        }
    }

    private suspend fun applyScene(
        scene: FavoriteScene,
        silent: Boolean = false,
        targetAddresses: Set<String>? = null,
        reason: String? = null,
    ) {
        val scopeAddrs = sessions.keys.filter { a ->
            (targetAddresses == null || a in targetAddresses) &&
                !Frames.isChargingOrInCase(ui.value[a]?.hiState)
        }
        if (scopeAddrs.isEmpty()) return
        val nonCros = scopeAddrs.filter { info.value[it]?.cros != true }

        val results = LinkedHashMap<ScenePart, ScenePartStatus>()
        fun progress(part: ScenePart?) {
            sceneProgress.value = SceneApplyProgress(scene.id, scene.name, true, part, results.toMap())
        }
        try {
            if (scene.program != null) {
                progress(ScenePart.PROGRAM)
                val receivers = nonCros.filter { a ->
                    ui.value[a]?.programs?.any { it.first == scene.program } == true
                }
                if (receivers.isEmpty()) {
                    results[ScenePart.PROGRAM] = ScenePartStatus.SKIPPED
                } else {
                    var ok = true
                    var changed = false
                    for (a in receivers) {
                        if (ui.value[a]?.program == scene.program) continue
                        changed = true
                        val confirmed = runCatching {
                            selectProgram(a, scene.program)
                            delay(280)
                            (sessions[a]?.readHandle(Handles.ACTIVE_PROGRAM)?.get(0)?.toInt()?.and(0xff)) == scene.program
                        }.getOrDefault(false)
                        if (!confirmed) ok = false
                    }
                    if (changed) delay(1_100)
                    results[ScenePart.PROGRAM] = if (ok) ScenePartStatus.DONE else ScenePartStatus.FAILED
                }
            }
            if (scene.leftVolumeRaw != null || scene.rightVolumeRaw != null) {
                progress(ScenePart.VOLUME)
                var ok = true
                var count = 0
                for (a in scopeAddrs) {
                    val want = when (sides.value[a] ?: prefs.sideOf(a)) {
                        Side.LEFT -> scene.leftVolumeRaw
                        Side.RIGHT -> scene.rightVolumeRaw
                        null -> null
                    } ?: continue
                    count++
                    if (ui.value[a]?.volume == want) continue
                    if (!setVolume(a, want)) ok = false
                }
                results[ScenePart.VOLUME] = when {
                    count == 0 -> ScenePartStatus.SKIPPED
                    ok -> ScenePartStatus.DONE
                    else -> ScenePartStatus.FAILED
                }
            }
            if (scene.presetOrNull() != null || scene.eqOrNull() != null || scene.hasProGain()) {
                progress(ScenePart.SOUND)
                val p = scene.presetOrNull()
                val eq = scene.eqOrNull()
                var applied = 0
                var failed = false
                for (a in nonCros) {
                    val snd = ui.value[a]?.sound ?: continue
                    val prog = snd.program
                    when {
                        p != null && p in snd.presets -> {
                            if (snd.active == p) { applied++ }
                            else if (sound.applyPreset(prog, p, targetAddress = a, silent = silent)) applied++
                            else failed = true
                        }
                        scene.hasProGain() -> {
                            var aidOk = true
                            if (eq != null && snd.eq != eq) {
                                aidOk = sound.setEq(prog, eq, targetAddress = a, silent = silent)
                            }
                            if (aidOk && !sound.matchesProGain(a, prog, scene.crossoverLow, scene.crossoverHigh, scene.eqBands)) {
                                aidOk = sound.setProGain(
                                    prog,
                                    crossoverLow = scene.crossoverLow,
                                    crossoverHigh = scene.crossoverHigh,
                                    bands = scene.eqBands,
                                    targetAddress = a,
                                    silent = silent,
                                )
                            }
                            if (aidOk) applied++ else failed = true
                        }
                        eq != null -> {
                            if (snd.eq == eq) applied++
                            else if (sound.setEq(prog, eq, targetAddress = a, silent = silent)) applied++
                            else failed = true
                        }
                    }
                }
                results[ScenePart.SOUND] = when {
                    failed -> ScenePartStatus.FAILED
                    applied == 0 -> ScenePartStatus.SKIPPED
                    else -> ScenePartStatus.DONE
                }
            }
            val enhList = scene.enhancerOrEmpty()
            if (enhList.isNotEmpty()) {
                progress(ScenePart.ENHANCER)
                var applied = 0
                var failed = false
                for (a in nonCros) {
                    val snd = ui.value[a]?.sound ?: continue
                    val prog = snd.program
                    if (sound.matchesEnhancers(a, prog, enhList)) {
                        applied++
                    } else if (sound.setFeaturesBatch(prog, enhList, targetAddress = a, silent = silent)) {
                        applied++
                    } else {
                        failed = true
                    }
                }
                results[ScenePart.ENHANCER] = when {
                    failed -> ScenePartStatus.FAILED
                    applied == 0 -> ScenePartStatus.SKIPPED
                    else -> ScenePartStatus.DONE
                }
            }
            if (scene.streamVolumeRaw != null && targetAddresses == null) {
                progress(ScenePart.STREAM)
                val ok = stream.setLevel(scene.streamVolumeRaw, tinnitus = false)
                results[ScenePart.STREAM] = if (ok) ScenePartStatus.DONE else ScenePartStatus.SKIPPED
            }
        } finally {
            if (results.values.any { it == ScenePartStatus.DONE } && results.values.none { it == ScenePartStatus.FAILED }) {
                lastAppliedSceneId = scene.id
                activeSceneId.value = scene.id
            }
            sceneProgress.value = SceneApplyProgress(
                scene.id, scene.name, false, null, results.toMap(), System.currentTimeMillis(),
            )
            updateOngoingNotification(links.value, ui.value)
            requestSyncNow.tryEmit(Unit)
            val prefix = if (reason != null) "startup scene ($reason) " else "scene "
            val targetLabel = targetAddresses?.joinToString("/") { shortAddr(it) }?.let { " [$it]" } ?: ""
            addLog("$prefix\"${scene.name}\"$targetLabel: ${results.entries.joinToString { "${it.key.label}=${it.value.name.lowercase()}" }}")
        }
    }

    // Physical button handling & automatic undo/compensation
    private fun onButton(address: String, engine: ButtonEngine, data: ByteArray) {
        val side = sides.value[address] ?: prefs.sideOf(address)
        if (Frames.buttonPressed(data)) {
            if (!mappings.isUntouched(side)) {
                val now = System.currentTimeMillis()
                val holding = target[address]?.takeIf { (pendingUntil[address] ?: 0L) > now }
                val snap = holding ?: stateBefore(address, now) ?: states[address] ?: AidState()
                if (preGesture.putIfAbsent(address, snap) == null) {
                    target.remove(address)
                    partnersPre[address] = sessions.keys.filter { it != address }.associateWith { other ->
                        target[other]?.takeIf { (pendingUntil[other] ?: 0L) > now }
                            ?: stateBefore(other, now) ?: states[other] ?: AidState()
                    }
                }
                pendingUntil[address] = now + 4_000L
            }
            engine.onPress()
        } else {
            engine.onRelease()
        }
    }

    private fun onGesture(address: String, gesture: ButtonGesture) {
        val side = sides.value[address] ?: prefs.sideOf(address)
        val action = mappings.get(side, gesture)
        addLog("${shortAddr(address)}: ${gesture.label} -> ${action.label}")
        val snap = preGesture.remove(address)
        val partners = partnersPre.remove(address).orEmpty()
        if (action == MappedAction.AID_DEFAULT || snap == null) {
            pendingUntil.remove(address)
            target.remove(address)
            return
        }
        scope.launch {
            target[address] = targetFor(address, snap, action)
            pendingUntil[address] = System.currentTimeMillis() + 3_000L
            maybeRevert(address)
            for ((other, before) in partners) {
                if (!sessions.containsKey(other)) continue
                target[other] = targetFor(other, before, action)
                pendingUntil[other] = System.currentTimeMillis() + 3_000L
                maybeRevert(other)
            }
            performMappedAction(side, gesture, action)
        }
    }

    private suspend fun targetFor(address: String, snap: AidState, action: MappedAction): AidState {
        val progs = if (action == MappedAction.PROGRAM_NEXT || action == MappedAction.PROGRAM_PREVIOUS) {
            ui.value[address]?.programs?.map { it.first }.orEmpty()
        } else emptyList()
        val t = Compensation.target(Compensation.Snapshot(snap.program, snap.attenuation), action, progs)
        return AidState(t.program, t.attenuation)
    }

    private suspend fun performMappedAction(side: Side?, gesture: ButtonGesture, action: MappedAction) {
        val bridge = MediaBridgeService.instance
        val am = getSystemService(AudioManager::class.java)
        val p = ui.value.values.firstNotNullOfOrNull { it.program } ?: 0
        when (action) {
            MappedAction.PLAY_PAUSE -> bridge?.playPause(this)
                ?: MediaBridgeService.sendMediaKeyFallback(this, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            MappedAction.NEXT_TRACK -> bridge?.next(this)
                ?: MediaBridgeService.sendMediaKeyFallback(this, android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            MappedAction.PREVIOUS_TRACK -> bridge?.previous(this)
                ?: MediaBridgeService.sendMediaKeyFallback(this, android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            MappedAction.PHONE_VOL_UP -> am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            MappedAction.PHONE_VOL_DOWN -> am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            MappedAction.TOGGLE_MUTE -> send(Cmd.Mute())
            MappedAction.CYCLE_FAVORITE -> {
                val list = favStore.favorites.value
                if (list.isNotEmpty()) {
                    val chosen = list[favCycleIndex % list.size]
                    favCycleIndex++
                    send(Cmd.ApplyScene(chosen))
                }
            }
            MappedAction.SPEECH_CLARITY -> send(Cmd.SoundPreset(p, SoundPresets.Kind.SPEECH_CLARITY))
            MappedAction.NOISE_FILTER -> send(Cmd.SoundPreset(p, SoundPresets.Kind.NOISE_FILTER))
            MappedAction.LIVE_LISTEN -> LiveListenEngine.toggle(this)
            MappedAction.WEBHOOK -> HomeAssistantPublisher.fireButtonWebhook(this, side?.name ?: "UNKNOWN", gesture.name)
            else -> Unit
        }
    }

    private fun stateBefore(address: String, now: Long, marginMs: Long = 150): AidState? {
        val h = history[address] ?: return null
        synchronized(h) {
            val cutoff = now - marginMs
            for (s in h) if (s.ts <= cutoff) return AidState(s.program, s.attenuation)
            return h.lastOrNull()?.let { AidState(it.program, it.attenuation) }
        }
    }

    private fun remember(address: String, program: Int?, attenuation: ByteArray?) {
        val h = history.getOrPut(address) { ArrayDeque() }
        synchronized(h) {
            h.addFirst(Sample(System.currentTimeMillis(), program, attenuation))
            while (h.size > 24) h.removeLast()
        }
    }

    private fun maybeRevert(address: String) {
        val goal = target[address] ?: return
        val until = pendingUntil[address] ?: 0L
        if (System.currentTimeMillis() > until) {
            target.remove(address)
            pendingUntil.remove(address)
            return
        }
        if (!revertInFlight.add(address)) return
        scope.launch {
            try {
                val session = sessions[address] ?: return@launch
                delay(80)
                val st = states[address]
                if (st?.program != null && goal.program != null && st.program != goal.program) {
                    session.writeHandle(Handles.ACTIVE_PROGRAM, byteArrayOf(goal.program.toByte()))
                    states[address] = st.copy(program = goal.program)
                    remember(address, goal.program, st.attenuation)
                    ui.update { m -> m[address]?.let { u -> m + (address to u.copy(program = goal.program)) } ?: m }
                }
                val at = states[address]?.attenuation
                if (at != null && goal.attenuation != null && at.size >= 2 && goal.attenuation.size >= 2 && at[1] != goal.attenuation[1]) {
                    val prog = goal.program ?: (at[0].toInt() and 0xff)
                    val payload = byteArrayOf(prog.toByte(), goal.attenuation[1])
                    session.writeHandle(Handles.MIC_ATTENUATION, payload)
                    states[address] = AidState(prog, payload)
                    remember(address, prog, payload)
                    ui.update { m -> m[address]?.let { u -> m + (address to u.copy(volume = payload[1].toInt() and 0xff)) } ?: m }
                }
            } catch (t: Throwable) {
                addLog("button revert failed: ${t.message}")
            } finally {
                delay(120)
                revertInFlight.remove(address)
            }
        }
    }
}
