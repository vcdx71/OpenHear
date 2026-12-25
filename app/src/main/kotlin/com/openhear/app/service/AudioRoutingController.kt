package com.openhear.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.ResultReceiver
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.content.ContextCompat
import com.openhear.app.ble.AidFilter
import com.openhear.app.ble.BondStore
import com.openhear.app.data.PreferencesStore
import com.openhear.app.extras.MediaAudioTileService
import com.openhear.app.extras.PhoneCallsTileService
import java.io.File
import java.lang.reflect.Method
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

enum class RoutingChannel(
    val label: String,
    val shortLabel: String,
    val secureKey: String,
    val offDestinationLabel: String,
) {
    MEDIA(
        label = "Media audio",
        shortLabel = "Media",
        secureKey = AudioRoutingPolicy.KEY_MEDIA_ROUTING,
        offDestinationLabel = "Phone speaker",
    ),
    CALLS(
        label = "Phone calls",
        shortLabel = "Calls",
        secureKey = AudioRoutingPolicy.KEY_CALL_ROUTING,
        offDestinationLabel = "Phone",
    ),
}

sealed interface ShizukuBridgeStatus {
    val canControl: Boolean get() = this is Active
    val label: String
    val detail: String

    data object Checking : ShizukuBridgeStatus {
        override val label = "Checking"
        override val detail = "Checking Shizuku status."
    }

    data object NotInstalled : ShizukuBridgeStatus {
        override val label = "Not installed"
        override val detail = "Install Shizuku for instant 1-tap toggles, or tap to open Android Hearing Devices settings."
    }

    data object NotRunning : ShizukuBridgeStatus {
        override val label = "Not running"
        override val detail = "Start the Shizuku service for 1-tap toggles, or tap to open Android Hearing Devices settings."
    }

    data object PermissionRequired : ShizukuBridgeStatus {
        override val label = "Permission needed"
        override val detail = "Grant OpenHear permission in Shizuku to toggle Media & Phone Call audio routing in 1 tap."
    }

    data object PermissionDenied : ShizukuBridgeStatus {
        override val label = "Permission denied"
        override val detail = "Authorize OpenHear in the Shizuku app, then tap Refresh."
    }

    data class Unsupported(val reason: String) : ShizukuBridgeStatus {
        override val label = "Unavailable"
        override val detail = reason
    }

    data object Active : ShizukuBridgeStatus {
        override val label = "Active"
        override val detail = "1-tap Media & Phone Call audio routing enabled via Shizuku (UID 2000)."
    }
}

data class AudioRoutingState(
    val mediaToAids: Boolean = true,
    val callsToAids: Boolean = true,
    val mediaRawValue: Int = AudioRoutingPolicy.ROUTING_AUTO,
    val callsRawValue: Int = AudioRoutingPolicy.ROUTING_AUTO,
    val stateKnown: Boolean = false,
    val shizuku: ShizukuBridgeStatus = ShizukuBridgeStatus.Checking,
    val demoMode: Boolean = false,
    val busyChannel: RoutingChannel? = null,
    val lastError: String? = null,
) {
    val canToggleDirectly: Boolean get() = demoMode || shizuku.canControl

    fun isEnabled(channel: RoutingChannel): Boolean = when (channel) {
        RoutingChannel.MEDIA -> mediaToAids
        RoutingChannel.CALLS -> callsToAids
    }

    fun destinationLabel(channel: RoutingChannel): String = when {
        !stateKnown && !canToggleDirectly -> "Android Settings"
        isEnabled(channel) -> "Hearing aids"
        else -> channel.offDestinationLabel
    }
}

sealed interface RoutingToggleOutcome {
    data class Applied(val channel: RoutingChannel, val enabled: Boolean) : RoutingToggleOutcome
    data object NeedsShizukuPermission : RoutingToggleOutcome
    data object OpenSystemSettings : RoutingToggleOutcome
    data class Failed(val message: String) : RoutingToggleOutcome
}

/**
 * Pure Kotlin routing policy constants & strategy matching helpers (fully JVM unit-testable).
 */
object AudioRoutingPolicy {
    const val KEY_MEDIA_ROUTING = "hearing_aid_media_routing"
    const val KEY_CALL_ROUTING = "hearing_aid_call_routing"

    const val ROUTING_AUTO = 0
    const val ROUTING_HEARING_DEVICE = 1
    const val ROUTING_BUILTIN_DEVICE = 2

    const val TYPE_BUILTIN_EARPIECE = 1
    const val TYPE_BUILTIN_SPEAKER = 2
    const val TYPE_BUILTIN_MIC = 15
    const val TYPE_HEARING_AID = 23
    const val TYPE_BLE_HEADSET = 26

    const val ROLE_INPUT = 1
    const val ROLE_OUTPUT = 2

    val MEDIA_USAGES: IntArray = intArrayOf(
        AudioAttributes.USAGE_MEDIA,
        AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY,
        AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING,
    )
    val CALL_USAGES: IntArray = intArrayOf(
        AudioAttributes.USAGE_VOICE_COMMUNICATION,
    )

    val FALLBACK_MEDIA_STRATEGY_IDS: IntArray = intArrayOf(0, 4, 7)
    val FALLBACK_CALL_STRATEGY_IDS: IntArray = intArrayOf(1)

    fun isRoutedToAids(rawValue: Int): Boolean = rawValue != ROUTING_BUILTIN_DEVICE

    fun targetRawValue(toAids: Boolean): Int = if (toAids) ROUTING_AUTO else ROUTING_BUILTIN_DEVICE

    /**
     * Matches only genuine hearing aid outputs so regular LE Audio earbuds/headphones are never excluded.
     */
    fun matchesHearingAidOutput(
        deviceType: Int,
        address: String?,
        knownAidAddresses: Set<String>,
    ): Boolean = when (deviceType) {
        TYPE_HEARING_AID -> true
        TYPE_BLE_HEADSET -> {
            val norm = address?.trim()?.uppercase().orEmpty()
            if (norm.isEmpty()) {
                false
            } else if (norm.startsWith("XX:XX:XX:XX:") && norm.length == 17) {
                val suffix = norm.takeLast(6) // ":22:BD"
                knownAidAddresses.any { it.uppercase().endsWith(suffix) }
            } else {
                knownAidAddresses.any { it.equals(norm, ignoreCase = true) }
            }
        }
        else -> false
    }

    data class StrategyDescriptor(
        val id: Int,
        val supportedUsages: Set<Int>,
    )

    fun resolveStrategyIds(
        strategies: List<StrategyDescriptor>,
        targetUsages: IntArray,
        fallbackIds: IntArray,
    ): List<Int> {
        val matched = strategies
            .filter { s -> targetUsages.any { u -> u in s.supportedUsages } }
            .map { it.id }
            .distinct()
        return matched.ifEmpty { fallbackIds.toList() }
    }

    fun chooseCallFallbackOutputType(availableOutputTypes: Set<Int>): Int =
        if (TYPE_BUILTIN_EARPIECE in availableOutputTypes) TYPE_BUILTIN_EARPIECE else TYPE_BUILTIN_SPEAKER

    /** Parses stdout from `settings get secure <key>` (`"0"`, `"1"`, `"2"`, or `"null"`). */
    fun parseSecureIntOutput(raw: String?): Int? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
        return trimmed.toIntOrNull()
    }

    fun inferMediaDisabledFromAudioService(
        nonDefaultDevices: List<Pair<Int, String?>>,
        preferredTypes: Set<Int>,
        knownAidAddresses: Set<String>,
    ): Boolean = TYPE_BUILTIN_SPEAKER in preferredTypes ||
        nonDefaultDevices.any { (type, addr) -> matchesHearingAidOutput(type, addr, knownAidAddresses) }

    fun inferCallsDisabledFromAudioService(
        nonDefaultDevices: List<Pair<Int, String?>>,
        preferredTypes: Set<Int>,
        knownAidAddresses: Set<String>,
    ): Boolean = TYPE_BUILTIN_EARPIECE in preferredTypes ||
        TYPE_BUILTIN_SPEAKER in preferredTypes ||
        nonDefaultDevices.any { (type, addr) -> matchesHearingAidOutput(type, addr, knownAidAddresses) }
}

/**
 * Abstraction over Shizuku static APIs for clean unit testing.
 */
interface ShizukuRoutingClient {
    fun isShizukuInstalled(): Boolean
    fun pingBinder(): Boolean
    fun isPreV11(): Boolean
    fun checkSelfPermission(): Int
    fun requestPermission(requestCode: Int)
    fun shouldShowRequestPermissionRationale(): Boolean
    fun addBinderReceivedListenerSticky(listener: Shizuku.OnBinderReceivedListener)
    fun addBinderDeadListener(listener: Shizuku.OnBinderDeadListener)
    fun addRequestPermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener)
    fun wrapSystemService(name: String): IBinder?
}

internal class AndroidShizukuRoutingClient(context: Context) : ShizukuRoutingClient {
    private val appContext = context.applicationContext

    override fun isShizukuInstalled(): Boolean = try {
        appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: Throwable) {
        false
    }

    override fun pingBinder(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    override fun isPreV11(): Boolean = runCatching { Shizuku.isPreV11() }.getOrDefault(true)
    override fun checkSelfPermission(): Int =
        runCatching { Shizuku.checkSelfPermission() }.getOrDefault(PackageManager.PERMISSION_DENIED)

    override fun requestPermission(requestCode: Int) {
        runCatching { Shizuku.requestPermission(requestCode) }
    }

    override fun shouldShowRequestPermissionRationale(): Boolean =
        runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)

    override fun addBinderReceivedListenerSticky(listener: Shizuku.OnBinderReceivedListener) {
        runCatching { Shizuku.addBinderReceivedListenerSticky(listener) }
    }

    override fun addBinderDeadListener(listener: Shizuku.OnBinderDeadListener) {
        runCatching { Shizuku.addBinderDeadListener(listener) }
    }

    override fun addRequestPermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.addRequestPermissionResultListener(listener) }
    }

    override fun wrapSystemService(name: String): IBinder? {
        val raw = runCatching { SystemServiceHelper.getSystemService(name) }.getOrNull() ?: return null
        return runCatching { ShizukuBinderWrapper(raw) }.getOrNull()
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    }
}

/**
 * Pure Shizuku status evaluator (unit-testable on JVM without Android runtime).
 */
internal object ShizukuStatusEvaluator {
    fun evaluate(
        installed: Boolean,
        binderAlive: Boolean,
        preV11: Boolean,
        permissionGranted: Boolean,
        deniedPermanently: Boolean,
        audioBound: Boolean,
    ): ShizukuBridgeStatus = when {
        !installed -> ShizukuBridgeStatus.NotInstalled
        !binderAlive -> ShizukuBridgeStatus.NotRunning
        preV11 -> ShizukuBridgeStatus.Unsupported("Shizuku v11 or newer is required.")
        !permissionGranted -> if (deniedPermanently) ShizukuBridgeStatus.PermissionDenied else ShizukuBridgeStatus.PermissionRequired
        !audioBound -> ShizukuBridgeStatus.Unsupported("Unable to bind IAudioService via Shizuku.")
        else -> ShizukuBridgeStatus.Active
    }
}

/**
 * Reflection wrapper over hidden `android.media.IAudioService` obtained via `ShizukuBinderWrapper`.
 */
private class ShizukuAudioService(
    private val service: Any,
    private val adaClass: Class<*>,
    private val adaFromInfoCtor: java.lang.reflect.Constructor<*>?,
    private val adaRoleTypeAddrCtor: java.lang.reflect.Constructor<*>?,
    private val adaGetType: Method?,
    private val adaGetAddress: Method?,
    private val roleInput: Int,
    private val roleOutput: Int,
    private val getStrategiesMethod: Method?,
    private val setNonDefaultMethod: Method?,
    private val removeNonDefaultMethod: Method?,
    private val getNonDefaultMethod: Method?,
    private val setPreferredMethod: Method?,
    private val removePreferredMethod: Method?,
    private val getPreferredMethod: Method?,
    private val setCapturePreferredMethod: Method?,
    private val clearCapturePreferredMethod: Method?,
) {
    val canRoute: Boolean
        get() = (setNonDefaultMethod != null && removeNonDefaultMethod != null) ||
            (setPreferredMethod != null && removePreferredMethod != null)

    fun resolveStrategies(targetUsages: IntArray, fallbackIds: IntArray): List<Int> {
        val raw = runCatching { getStrategiesMethod?.invoke(service) as? List<*> }.getOrNull().orEmpty()
        if (raw.isEmpty()) return fallbackIds.toList()
        val attrs = targetUsages.map { usage ->
            AudioAttributes.Builder().setUsage(usage).build()
        }
        val descriptors = raw.mapNotNull { strat ->
            if (strat == null) return@mapNotNull null
            val id = runCatching { strat.javaClass.getMethod("getId").invoke(strat) as? Int }.getOrNull()
                ?: return@mapNotNull null
            val supportsMethod = runCatching {
                strat.javaClass.getMethod("supportsAudioAttributes", AudioAttributes::class.java)
            }.getOrNull() ?: return@mapNotNull null
            val supported = mutableSetOf<Int>()
            for (i in targetUsages.indices) {
                val ok = runCatching { supportsMethod.invoke(strat, attrs[i]) as? Boolean }.getOrNull() == true
                if (ok) supported += targetUsages[i]
            }
            AudioRoutingPolicy.StrategyDescriptor(id, supported)
        }
        return AudioRoutingPolicy.resolveStrategyIds(descriptors, targetUsages, fallbackIds)
    }

    fun attributesFromInfo(info: AudioDeviceInfo): Any? =
        runCatching { adaFromInfoCtor?.newInstance(info) }.getOrNull()
            ?: attributesFor(output = true, type = info.type, address = info.address.orEmpty())

    fun attributesFor(output: Boolean, type: Int, address: String = ""): Any? =
        runCatching {
            adaRoleTypeAddrCtor?.newInstance(if (output) roleOutput else roleInput, type, address)
        }.getOrNull()

    fun deviceTypeOf(ada: Any): Int? = runCatching { adaGetType?.invoke(ada) as? Int }.getOrNull()
    fun deviceAddressOf(ada: Any): String? = runCatching { adaGetAddress?.invoke(ada) as? String }.getOrNull()

    fun setNonDefault(strategyId: Int, ada: Any): Boolean {
        val m = setNonDefaultMethod ?: return false
        val rc = m.invoke(service, strategyId, ada) as? Int ?: -1
        return rc == 0
    }

    fun removeNonDefault(strategyId: Int, ada: Any): Boolean {
        val m = removeNonDefaultMethod ?: return false
        val rc = m.invoke(service, strategyId, ada) as? Int ?: -1
        return rc == 0
    }

    fun getNonDefault(strategyId: Int): List<Any> {
        val m = getNonDefaultMethod ?: return emptyList()
        return (m.invoke(service, strategyId) as? List<*>)?.filterNotNull().orEmpty()
    }

    fun setPreferred(strategyId: Int, devices: List<Any>): Boolean {
        val m = setPreferredMethod ?: return false
        val rc = m.invoke(service, strategyId, devices) as? Int ?: -1
        return rc == 0
    }

    fun removePreferred(strategyId: Int): Boolean {
        val m = removePreferredMethod ?: return false
        val rc = m.invoke(service, strategyId) as? Int ?: -1
        return rc == 0
    }

    fun getPreferred(strategyId: Int): List<Any> {
        val m = getPreferredMethod ?: return emptyList()
        return (m.invoke(service, strategyId) as? List<*>)?.filterNotNull().orEmpty()
    }

    fun setPreferredCapturePreset(preset: Int, devices: List<Any>): Boolean {
        val m = setCapturePreferredMethod ?: return false
        val rc = m.invoke(service, preset, devices) as? Int ?: -1
        return rc == 0
    }

    fun clearPreferredCapturePreset(preset: Int): Boolean {
        val m = clearCapturePreferredMethod ?: return false
        val rc = m.invoke(service, preset) as? Int ?: -1
        return rc == 0
    }

    companion object {
        fun bind(wrappedBinder: IBinder): ShizukuAudioService? = runCatching {
            val stub = Class.forName("android.media.IAudioService\$Stub")
            val asInterface = stub.getMethod("asInterface", IBinder::class.java)
            val svc = asInterface.invoke(null, wrappedBinder) ?: return null
            val cls = svc.javaClass
            val adaClass = Class.forName("android.media.AudioDeviceAttributes")
            val roleInput = runCatching { adaClass.getField("ROLE_INPUT").getInt(null) }
                .getOrDefault(AudioRoutingPolicy.ROLE_INPUT)
            val roleOutput = runCatching { adaClass.getField("ROLE_OUTPUT").getInt(null) }
                .getOrDefault(AudioRoutingPolicy.ROLE_OUTPUT)

            val instance = ShizukuAudioService(
                service = svc,
                adaClass = adaClass,
                adaFromInfoCtor = runCatching { adaClass.getConstructor(AudioDeviceInfo::class.java) }.getOrNull(),
                adaRoleTypeAddrCtor = runCatching {
                    adaClass.getConstructor(
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        String::class.java,
                    )
                }.getOrNull(),
                adaGetType = runCatching { adaClass.getMethod("getType") }.getOrNull(),
                adaGetAddress = runCatching { adaClass.getMethod("getAddress") }.getOrNull(),
                roleInput = roleInput,
                roleOutput = roleOutput,
                getStrategiesMethod = runCatching { cls.getMethod("getAudioProductStrategies") }.getOrNull(),
                setNonDefaultMethod = runCatching {
                    cls.getMethod("setDeviceAsNonDefaultForStrategy", Int::class.javaPrimitiveType, adaClass)
                }.getOrNull(),
                removeNonDefaultMethod = runCatching {
                    cls.getMethod("removeDeviceAsNonDefaultForStrategy", Int::class.javaPrimitiveType, adaClass)
                }.getOrNull(),
                getNonDefaultMethod = runCatching {
                    cls.getMethod("getNonDefaultDevicesForStrategy", Int::class.javaPrimitiveType)
                }.getOrNull(),
                setPreferredMethod = runCatching {
                    cls.getMethod("setPreferredDevicesForStrategy", Int::class.javaPrimitiveType, List::class.java)
                }.getOrNull(),
                removePreferredMethod = runCatching {
                    cls.getMethod("removePreferredDevicesForStrategy", Int::class.javaPrimitiveType)
                }.getOrNull(),
                getPreferredMethod = runCatching {
                    cls.getMethod("getPreferredDevicesForStrategy", Int::class.javaPrimitiveType)
                }.getOrNull(),
                setCapturePreferredMethod = runCatching {
                    cls.getMethod("setPreferredDevicesForCapturePreset", Int::class.javaPrimitiveType, List::class.java)
                }.getOrNull(),
                clearCapturePreferredMethod = runCatching {
                    cls.getMethod("clearPreferredDevicesForCapturePreset", Int::class.javaPrimitiveType)
                }.getOrNull(),
            )
            instance.takeIf { it.canRoute }
        }.onFailure {
            Log.w("OpenHearRouting", "Failed to bind IAudioService via Shizuku: ${it.message}")
        }.getOrNull()
    }
}

/**
 * Manages quick Media Audio and Phone Call audio routing toggles for connected hearing aids.
 *
 * - Reads Android's `Settings.Secure` (`hearing_aid_media_routing`, `hearing_aid_call_routing`)
 *   with zero special permissions and observes live updates via [ContentObserver].
 * - When Shizuku (UID 2000) is active & authorized, toggles take effect in 1 tap by updating
 *   both `Settings.Secure` (via the `settings` Binder service) and live `AudioService` routing
 *   strategies (`setDeviceAsNonDefaultForStrategy` / `setPreferredDevicesForStrategy` /
 *   `setPreferredDevicesForCapturePreset`), and automatically re-enforces disabled channels when
 *   hearing aids reconnect.
 * - When Shizuku is absent or stopped, degrades cleanly to opening Android's native Hearing
 *   Devices settings screen.
 */
object AudioRoutingController {
    private const val TAG = "OpenHearRouting"
    private const val SHIZUKU_REQ_CODE = 7201
    private const val SHELL_COMMAND_TRANSACTION =
        ('_'.code shl 24) or ('C'.code shl 16) or ('M'.code shl 8) or 'D'.code

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(AudioRoutingState())
    val state: StateFlow<AudioRoutingState> = _state.asStateFlow()

    @Volatile private var initialized = false
    @Volatile private var appContext: Context? = null
    @Volatile private var shizukuClient: ShizukuRoutingClient? = null
    @Volatile private var audioService: ShizukuAudioService? = null
    @Volatile private var permissionDenied = false
    @Volatile private var demoMediaToAids = true
    @Volatile private var demoCallsToAids = true

    private var reconcileJob: Job? = null
    private var refreshJob: Job? = null

    private sealed interface SettingsReadResult {
        data class Value(val value: Int?) : SettingsReadResult
        data object Failed : SettingsReadResult
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        permissionDenied = false
        refresh()
        appContext?.let {
            refreshTilesAndSync(it)
            scheduleReconcile(it, delayMs = 300L)
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        synchronized(lock) { audioService = null }
        refresh()
        appContext?.let(::refreshTilesAndSync)
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode != SHIZUKU_REQ_CODE) return@OnRequestPermissionResultListener
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                permissionDenied = false
                refresh()
                appContext?.let {
                    refreshTilesAndSync(it)
                    scheduleReconcile(it, delayMs = 300L)
                }
            } else {
                permissionDenied = shizukuClient?.shouldShowRequestPermissionRationale() == false
                refresh()
                appContext?.let(::refreshTilesAndSync)
            }
        }

    fun ensureStarted(context: Context) {
        val ctx = context.applicationContext
        synchronized(lock) {
            if (initialized) {
                refreshLocked(ctx)
                return
            }
            initialized = true
            appContext = ctx
            val client = AndroidShizukuRoutingClient(ctx)
            shizukuClient = client
            client.addBinderReceivedListenerSticky(binderReceivedListener)
            client.addBinderDeadListener(binderDeadListener)
            client.addRequestPermissionResultListener(permissionResultListener)

            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    refresh()
                    refreshTilesAndSync(ctx)
                }
            }
            runCatching {
                ctx.contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(AudioRoutingPolicy.KEY_MEDIA_ROUTING),
                    false,
                    observer,
                )
                ctx.contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(AudioRoutingPolicy.KEY_CALL_ROUTING),
                    false,
                    observer,
                )
            }

            val am = ctx.getSystemService(AudioManager::class.java)
            am?.registerAudioDeviceCallback(
                object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                        val known = collectKnownAidAddresses(ctx)
                        val aidAdded = addedDevices.any { d ->
                            d.isSink && AudioRoutingPolicy.matchesHearingAidOutput(d.type, d.address, known)
                        }
                        if (aidAdded) {
                            scheduleReconcile(ctx, delayMs = 750L)
                        }
                    }
                },
                Handler(Looper.getMainLooper()),
            )

            refreshLocked(ctx)
        }
    }

    fun refresh(context: Context? = appContext) {
        val ctx = context?.applicationContext ?: appContext ?: return
        synchronized(lock) {
            refreshLocked(ctx)
        }
    }

    fun requestShizukuPermission(context: Context) {
        ensureStarted(context)
        val client = shizukuClient ?: return
        if (!client.pingBinder()) {
            refresh(context)
            return
        }
        if (client.isPreV11()) {
            refresh(context)
            return
        }
        client.requestPermission(SHIZUKU_REQ_CODE)
    }

    fun toggleChannelAsync(
        context: Context,
        channel: RoutingChannel,
        onOutcome: ((RoutingToggleOutcome) -> Unit)? = null,
    ) {
        ensureStarted(context)
        val desired = !_state.value.isEnabled(channel)
        setChannelAsync(context, channel, desired, onOutcome)
    }

    fun setChannelAsync(
        context: Context,
        channel: RoutingChannel,
        enabled: Boolean,
        onOutcome: ((RoutingToggleOutcome) -> Unit)? = null,
    ) {
        ensureStarted(context)
        scope.launch {
            val outcome = setChannel(context, channel, enabled)
            if (onOutcome != null) {
                withContext(Dispatchers.Main) { onOutcome(outcome) }
            }
        }
    }

    suspend fun setChannel(
        context: Context,
        channel: RoutingChannel,
        enabled: Boolean,
    ): RoutingToggleOutcome = withContext(Dispatchers.IO) {
        val ctx = context.applicationContext
        ensureStarted(ctx)

        if (PreferencesStore.get(ctx).settings.value.demoMode) {
            if (channel == RoutingChannel.MEDIA) demoMediaToAids = enabled else demoCallsToAids = enabled
            refresh(ctx)
            OpenHearService.addLog("demo: ${channel.label} -> ${if (enabled) "Hearing aids" else channel.offDestinationLabel}")
            refreshTilesAndSync(ctx)
            return@withContext RoutingToggleOutcome.Applied(channel, enabled)
        }

        val currentStatus = synchronized(lock) {
            refreshStatusOnlyLocked(ctx)
            _state.value.shizuku
        }
        when (currentStatus) {
            ShizukuBridgeStatus.PermissionRequired -> return@withContext RoutingToggleOutcome.NeedsShizukuPermission
            ShizukuBridgeStatus.Active -> Unit
            else -> return@withContext RoutingToggleOutcome.OpenSystemSettings
        }

        _state.update { it.copy(busyChannel = channel, lastError = null) }
        try {
            val rawValue = AudioRoutingPolicy.targetRawValue(enabled)
            val audioOk = applyAudioServiceRouting(ctx, channel, enabled)
            val settingsOk = putSecureIntViaShizuku(channel.secureKey, rawValue)
            if (!settingsOk && !audioOk) {
                val msg = "Could not apply ${channel.label} routing via Shizuku."
                _state.update { it.copy(busyChannel = null, lastError = msg) }
                syncStateFromShizuku(ctx)
                return@withContext RoutingToggleOutcome.Failed(msg)
            }
            val dest = if (enabled) "Hearing aids" else channel.offDestinationLabel
            OpenHearService.addLog("audio routing: ${channel.label} -> $dest (settings=$settingsOk, audio=$audioOk)")
            // Apply the written value immediately, then verify via Shizuku readback.
            _state.update { prev ->
                when (channel) {
                    RoutingChannel.MEDIA -> prev.copy(
                        mediaToAids = enabled,
                        mediaRawValue = rawValue,
                        stateKnown = true,
                        busyChannel = null,
                        lastError = null,
                    )
                    RoutingChannel.CALLS -> prev.copy(
                        callsToAids = enabled,
                        callsRawValue = rawValue,
                        stateKnown = true,
                        busyChannel = null,
                        lastError = null,
                    )
                }
            }
            syncStateFromShizuku(ctx, notifyOnChange = false)
            refreshTilesAndSync(ctx)
            RoutingToggleOutcome.Applied(channel, enabled)
        } catch (t: Throwable) {
            handleIpcError(ctx, t)
            val msg = t.cause?.message ?: t.message ?: "Audio routing update failed."
            OpenHearService.addLog("audio routing error (${channel.shortLabel}): $msg")
            _state.update { it.copy(busyChannel = null, lastError = msg) }
            RoutingToggleOutcome.Failed(msg)
        } finally {
            _state.update { if (it.busyChannel == channel) it.copy(busyChannel = null) else it }
        }
    }

    /**
     * Re-applies any disabled (`Phone`) routing policy after a hearing aid reconnects, preventing
     * Android's reconnect handler from silently restoring routing to the hearing aids.
     */
    fun scheduleReconcile(context: Context, delayMs: Long = 750L) {
        val ctx = context.applicationContext
        reconcileJob?.cancel()
        reconcileJob = scope.launch {
            delay(delayMs)
            reconcileDisabledChannels(ctx)
        }
    }

    private fun reconcileDisabledChannels(ctx: Context) {
        if (PreferencesStore.get(ctx).settings.value.demoMode) return
        val status = synchronized(lock) {
            refreshStatusOnlyLocked(ctx)
            _state.value.shizuku
        }
        if (!status.canControl) return
        syncStateFromShizuku(ctx, notifyOnChange = true)
        val st = _state.value
        if (!st.mediaToAids) {
            runCatching { applyAudioServiceRouting(ctx, RoutingChannel.MEDIA, enabled = false) }
                .onSuccess { if (it) OpenHearService.addLog("audio routing: re-applied Media -> Phone speaker after reconnect") }
        }
        if (!st.callsToAids) {
            runCatching { applyAudioServiceRouting(ctx, RoutingChannel.CALLS, enabled = false) }
                .onSuccess { if (it) OpenHearService.addLog("audio routing: re-applied Calls -> Phone after reconnect") }
        }
    }

    fun openSystemHearingSettings(context: Context): Boolean {
        val intents = listOf(
            Intent("android.settings.HEARING_DEVICES_SETTINGS"),
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
        )
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    fun systemHearingSettingsIntent(): Intent =
        Intent("android.settings.HEARING_DEVICES_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openShizukuApp(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(AndroidShizukuRoutingClient.SHIZUKU_PACKAGE)
            ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    private fun refreshLocked(ctx: Context) {
        refreshStatusOnlyLocked(ctx)
        val cur = _state.value
        if (!cur.demoMode && cur.shizuku.canControl) {
            scheduleShizukuStateRead(ctx)
        }
    }

    private fun refreshStatusOnlyLocked(ctx: Context) {
        val demo = PreferencesStore.get(ctx).settings.value.demoMode
        val client = shizukuClient
        val shizukuStatus = if (client == null) {
            ShizukuBridgeStatus.Checking
        } else {
            val installed = client.isShizukuInstalled()
            val alive = installed && client.pingBinder()
            val preV11 = alive && client.isPreV11()
            val granted = alive && !preV11 && client.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            if (granted && audioService == null) {
                audioService = client.wrapSystemService(Context.AUDIO_SERVICE)?.let(ShizukuAudioService::bind)
            } else if (!granted) {
                audioService = null
            }
            ShizukuStatusEvaluator.evaluate(
                installed = installed,
                binderAlive = alive,
                preV11 = preV11,
                permissionGranted = granted,
                deniedPermanently = permissionDenied,
                audioBound = audioService != null,
            )
        }

        if (demo) {
            val mediaRaw = AudioRoutingPolicy.targetRawValue(demoMediaToAids)
            val callsRaw = AudioRoutingPolicy.targetRawValue(demoCallsToAids)
            _state.update { prev ->
                prev.copy(
                    mediaToAids = demoMediaToAids,
                    callsToAids = demoCallsToAids,
                    mediaRawValue = mediaRaw,
                    callsRawValue = callsRaw,
                    stateKnown = true,
                    shizuku = shizukuStatus,
                    demoMode = true,
                )
            }
            return
        }

        // Unprivileged read only succeeds on older Android builds; Android 14+ hides hearing_aid_*_routing without @Readable.
        val unprivMedia = runCatching {
            Settings.Secure.getInt(ctx.contentResolver, AudioRoutingPolicy.KEY_MEDIA_ROUTING)
        }.getOrNull()
        val unprivCalls = runCatching {
            Settings.Secure.getInt(ctx.contentResolver, AudioRoutingPolicy.KEY_CALL_ROUTING)
        }.getOrNull()

        _state.update { prev ->
            if (unprivMedia != null || unprivCalls != null) {
                val mRaw = unprivMedia ?: prev.mediaRawValue
                val cRaw = unprivCalls ?: prev.callsRawValue
                prev.copy(
                    mediaToAids = AudioRoutingPolicy.isRoutedToAids(mRaw),
                    callsToAids = AudioRoutingPolicy.isRoutedToAids(cRaw),
                    mediaRawValue = mRaw,
                    callsRawValue = cRaw,
                    stateKnown = true,
                    shizuku = shizukuStatus,
                    demoMode = false,
                )
            } else {
                prev.copy(
                    stateKnown = prev.stateKnown && shizukuStatus.canControl,
                    shizuku = shizukuStatus,
                    demoMode = false,
                )
            }
        }
    }

    private fun scheduleShizukuStateRead(ctx: Context) {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            syncStateFromShizuku(ctx, notifyOnChange = true)
        }
    }

    /**
     * Reads true live routing state via Shizuku (`settings get` + `IAudioService` strategy queries).
     * Runs on IO thread because Android 14+ restricts direct `Settings.Secure.getInt` on hidden
     * `hearing_aid_*_routing` keys without `@Readable`.
     */
    private fun syncStateFromShizuku(ctx: Context, notifyOnChange: Boolean = false) {
        if (PreferencesStore.get(ctx).settings.value.demoMode) return
        val svc = synchronized(lock) { audioService }
        if (shizukuClient?.pingBinder() != true || svc == null) return

        val knownAddrs = collectKnownAidAddresses(ctx)
        val mediaSetting = getSecureIntViaShizuku(AudioRoutingPolicy.KEY_MEDIA_ROUTING)
        val callsSetting = getSecureIntViaShizuku(AudioRoutingPolicy.KEY_CALL_ROUTING)

        val mediaAudioDisabled = readAudioServiceDisabled(svc, RoutingChannel.MEDIA, knownAddrs)
        val callsAudioDisabled = readAudioServiceDisabled(svc, RoutingChannel.CALLS, knownAddrs)

        val mediaRaw = when (mediaSetting) {
            is SettingsReadResult.Value -> {
                val base = mediaSetting.value ?: AudioRoutingPolicy.ROUTING_AUTO
                if (AudioRoutingPolicy.isRoutedToAids(base) && mediaAudioDisabled == true) {
                    AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE
                } else {
                    base
                }
            }
            SettingsReadResult.Failed -> when (mediaAudioDisabled) {
                true -> AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE
                false -> AudioRoutingPolicy.ROUTING_AUTO
                null -> _state.value.mediaRawValue
            }
        }

        val callsRaw = when (callsSetting) {
            is SettingsReadResult.Value -> {
                val base = callsSetting.value ?: AudioRoutingPolicy.ROUTING_AUTO
                if (AudioRoutingPolicy.isRoutedToAids(base) && callsAudioDisabled == true) {
                    AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE
                } else {
                    base
                }
            }
            SettingsReadResult.Failed -> when (callsAudioDisabled) {
                true -> AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE
                false -> AudioRoutingPolicy.ROUTING_AUTO
                null -> _state.value.callsRawValue
            }
        }

        val nextMedia = AudioRoutingPolicy.isRoutedToAids(mediaRaw)
        val nextCalls = AudioRoutingPolicy.isRoutedToAids(callsRaw)
        val prev = _state.value
        val changed = prev.mediaToAids != nextMedia || prev.callsToAids != nextCalls || !prev.stateKnown

        _state.update {
            it.copy(
                mediaToAids = nextMedia,
                callsToAids = nextCalls,
                mediaRawValue = mediaRaw,
                callsRawValue = callsRaw,
                stateKnown = true,
            )
        }
        if (notifyOnChange && changed) {
            OpenHearService.addLog(
                "audio routing state: Media=${if (nextMedia) "Hearing aids" else "Phone speaker"}, " +
                    "Calls=${if (nextCalls) "Hearing aids" else "Phone"}",
            )
            refreshTilesAndSync(ctx)
        }
    }

    private fun readAudioServiceDisabled(
        svc: ShizukuAudioService,
        channel: RoutingChannel,
        knownAddrs: Set<String>,
    ): Boolean? = runCatching {
        val strategies = when (channel) {
            RoutingChannel.MEDIA -> svc.resolveStrategies(
                AudioRoutingPolicy.MEDIA_USAGES,
                AudioRoutingPolicy.FALLBACK_MEDIA_STRATEGY_IDS,
            )
            RoutingChannel.CALLS -> svc.resolveStrategies(
                AudioRoutingPolicy.CALL_USAGES,
                AudioRoutingPolicy.FALLBACK_CALL_STRATEGY_IDS,
            )
        }
        val primaryStrat = strategies.firstOrNull() ?: return@runCatching null
        val nonDefaults = svc.getNonDefault(primaryStrat).mapNotNull { ada ->
            val t = svc.deviceTypeOf(ada) ?: return@mapNotNull null
            t to svc.deviceAddressOf(ada)
        }
        val preferredTypes = svc.getPreferred(primaryStrat).mapNotNull { svc.deviceTypeOf(it) }.toSet()
        when (channel) {
            RoutingChannel.MEDIA -> AudioRoutingPolicy.inferMediaDisabledFromAudioService(
                nonDefaults,
                preferredTypes,
                knownAddrs,
            )
            RoutingChannel.CALLS -> AudioRoutingPolicy.inferCallsDisabledFromAudioService(
                nonDefaults,
                preferredTypes,
                knownAddrs,
            )
        }
    }.getOrNull()

    private fun applyAudioServiceRouting(ctx: Context, channel: RoutingChannel, enabled: Boolean): Boolean {
        val svc = synchronized(lock) { audioService } ?: return false
        val am = ctx.getSystemService(AudioManager::class.java) ?: return false
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val knownAddrs = collectKnownAidAddresses(ctx)
        val matchedAidInfos = outputs.filter { info ->
            AudioRoutingPolicy.matchesHearingAidOutput(info.type, info.address, knownAddrs)
        }
        val aidAttrs = matchedAidInfos.mapNotNull { svc.attributesFromInfo(it) }

        return when (channel) {
            RoutingChannel.MEDIA -> applyMediaRouting(svc, aidAttrs, knownAddrs, enabled)
            RoutingChannel.CALLS -> applyCallRouting(svc, outputs, aidAttrs, knownAddrs, enabled)
        }
    }

    private fun applyMediaRouting(
        svc: ShizukuAudioService,
        aidAttrs: List<Any>,
        knownAddrs: Set<String>,
        enabled: Boolean,
    ): Boolean {
        val strategies = svc.resolveStrategies(
            AudioRoutingPolicy.MEDIA_USAGES,
            AudioRoutingPolicy.FALLBACK_MEDIA_STRATEGY_IDS,
        )
        var anyApplied = false
        for (stratId in strategies) {
            // Always clear preferred overrides first so car/headphones/default routing stays clean.
            runCatching { svc.removePreferred(stratId) }
            if (enabled) {
                // Remove all hearing aid entries from non-default list (both live & previously saved).
                val existing = runCatching { svc.getNonDefault(stratId) }.getOrDefault(emptyList())
                val toRemove = existing.filter { ada ->
                    val t = svc.deviceTypeOf(ada) ?: return@filter false
                    val a = svc.deviceAddressOf(ada)
                    AudioRoutingPolicy.matchesHearingAidOutput(t, a, knownAddrs)
                }
                for (dev in toRemove) {
                    if (runCatching { svc.removeNonDefault(stratId, dev) }.getOrDefault(false)) {
                        anyApplied = true
                    }
                }
                for (dev in aidAttrs) {
                    if (runCatching { svc.removeNonDefault(stratId, dev) }.getOrDefault(false)) {
                        anyApplied = true
                    }
                }
                // Even if nothing was in non-default, clearing succeeded.
                anyApplied = true
            } else {
                var strategyApplied = false
                for (dev in aidAttrs) {
                    if (runCatching { svc.setNonDefault(stratId, dev) }.getOrDefault(false)) {
                        strategyApplied = true
                    }
                }
                if (!strategyApplied && aidAttrs.isNotEmpty()) {
                    // Fallback for older Android builds without setDeviceAsNonDefaultForStrategy support
                    val speaker = svc.attributesFor(output = true, type = AudioRoutingPolicy.TYPE_BUILTIN_SPEAKER)
                    if (speaker != null && runCatching { svc.setPreferred(stratId, listOf(speaker)) }.getOrDefault(false)) {
                        strategyApplied = true
                    }
                }
                if (strategyApplied) anyApplied = true
            }
        }
        return anyApplied
    }

    private fun applyCallRouting(
        svc: ShizukuAudioService,
        outputs: Array<AudioDeviceInfo>,
        aidAttrs: List<Any>,
        knownAddrs: Set<String>,
        enabled: Boolean,
    ): Boolean {
        val strategies = svc.resolveStrategies(
            AudioRoutingPolicy.CALL_USAGES,
            AudioRoutingPolicy.FALLBACK_CALL_STRATEGY_IDS,
        )
        var anyApplied = false
        if (enabled) {
            for (stratId in strategies) {
                runCatching { svc.removePreferred(stratId) }
                val existing = runCatching { svc.getNonDefault(stratId) }.getOrDefault(emptyList())
                for (dev in existing) {
                    val t = svc.deviceTypeOf(dev) ?: continue
                    val a = svc.deviceAddressOf(dev)
                    if (AudioRoutingPolicy.matchesHearingAidOutput(t, a, knownAddrs)) {
                        runCatching { svc.removeNonDefault(stratId, dev) }
                    }
                }
                for (dev in aidAttrs) {
                    runCatching { svc.removeNonDefault(stratId, dev) }
                }
                anyApplied = true
            }
            runCatching { svc.clearPreferredCapturePreset(MediaRecorder.AudioSource.VOICE_COMMUNICATION) }
        } else {
            val fallbackType = AudioRoutingPolicy.chooseCallFallbackOutputType(outputs.map { it.type }.toSet())
            val phoneOut = svc.attributesFor(output = true, type = fallbackType)
            val phoneMic = svc.attributesFor(output = false, type = AudioRoutingPolicy.TYPE_BUILTIN_MIC)
            for (stratId in strategies) {
                // Telecom's CallAudioRouteController reads getPreferredDeviceForStrategy(STRATEGY_PHONE)
                if (phoneOut != null && runCatching { svc.setPreferred(stratId, listOf(phoneOut)) }.getOrDefault(false)) {
                    anyApplied = true
                }
                // AudioPolicyManager uses non-default for VoIP / WebRTC communication streams
                for (dev in aidAttrs) {
                    if (runCatching { svc.setNonDefault(stratId, dev) }.getOrDefault(false)) {
                        anyApplied = true
                    }
                }
            }
            if (phoneMic != null) {
                runCatching {
                    svc.setPreferredCapturePreset(MediaRecorder.AudioSource.VOICE_COMMUNICATION, listOf(phoneMic))
                }
            }
        }
        return anyApplied
    }

    /**
     * Reads `Settings.Secure` via the system `"settings"` Binder service's `SHELL_COMMAND_TRANSACTION`
     * wrapped in [ShizukuBinderWrapper] (UID 2000). Required on Android 14+ because `hearing_aid_*_routing`
     * keys are `@hide` without `@Readable`.
     *
     * Important: `Parcel.writeFileDescriptor` duplicates `outPipe[1]` inside `data`, so `data` MUST be
     * recycled and `outPipe[1]` closed BEFORE reading `outPipe[0]`, otherwise reading waits forever for EOF.
     */
    private fun getSecureIntViaShizuku(key: String): SettingsReadResult {
        val binder = shizukuClient?.wrapSystemService("settings") ?: return SettingsReadResult.Failed
        val userId = (Process.myUid() / 100_000).coerceAtLeast(0)
        val args = arrayOf("get", "--user", userId.toString(), "secure", key)

        val devNull = runCatching {
            ParcelFileDescriptor.open(File("/dev/null"), ParcelFileDescriptor.MODE_READ_WRITE)
        }.getOrNull()
        val outPipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: run {
            runCatching { devNull?.close() }
            return SettingsReadResult.Failed
        }
        val inPipe = if (devNull == null) runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() else null
        val inFd = devNull?.fileDescriptor ?: inPipe?.get(0)?.fileDescriptor ?: run {
            runCatching { outPipe[0].close() }
            runCatching { outPipe[1].close() }
            return SettingsReadResult.Failed
        }
        val errFd = devNull?.fileDescriptor ?: outPipe[1].fileDescriptor

        val transactOk = run {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeFileDescriptor(inFd)
                data.writeFileDescriptor(outPipe[1].fileDescriptor)
                data.writeFileDescriptor(errFd)
                data.writeStringArray(args)
                data.writeStrongBinder(null)
                ResultReceiver(null).writeToParcel(data, 0)
                binder.transact(SHELL_COMMAND_TRANSACTION, data, reply, 0)
                reply.readException()
                true
            } catch (t: Throwable) {
                Log.w(TAG, "getSecureIntViaShizuku($key) transact failed: ${t.message}")
                false
            } finally {
                // Recycle Parcel BEFORE reading the pipe so its dup'd write FD is closed first.
                data.recycle()
                reply.recycle()
                runCatching { outPipe[1].close() }
                runCatching { devNull?.close() }
                runCatching { inPipe?.get(0)?.close() }
                runCatching { inPipe?.get(1)?.close() }
            }
        }
        if (!transactOk) {
            runCatching { outPipe[0].close() }
            return SettingsReadResult.Failed
        }

        return try {
            val line = ParcelFileDescriptor.AutoCloseInputStream(outPipe[0]).bufferedReader().use { it.readLine() }
            SettingsReadResult.Value(AudioRoutingPolicy.parseSecureIntOutput(line))
        } catch (t: Throwable) {
            Log.w(TAG, "getSecureIntViaShizuku($key) read failed: ${t.message}")
            SettingsReadResult.Failed
        }
    }

    /**
     * Writes `Settings.Secure` via the system `"settings"` Binder service's `SHELL_COMMAND_TRANSACTION`
     * wrapped in [ShizukuBinderWrapper] (UID 2000), avoiding shell subprocess forks.
     */
    private fun putSecureIntViaShizuku(key: String, value: Int): Boolean {
        val binder = shizukuClient?.wrapSystemService("settings") ?: return false
        val userId = (Process.myUid() / 100_000).coerceAtLeast(0)
        val args = arrayOf("put", "--user", userId.toString(), "secure", key, value.toString())

        val devNull = runCatching {
            ParcelFileDescriptor.open(File("/dev/null"), ParcelFileDescriptor.MODE_READ_WRITE)
        }.getOrNull()
        val pipe = if (devNull == null) runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() else null
        val inFd = devNull?.fileDescriptor ?: pipe?.get(0)?.fileDescriptor ?: return false
        val outFd = devNull?.fileDescriptor ?: pipe?.get(1)?.fileDescriptor ?: return false

        val transactOk = run {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeFileDescriptor(inFd)
                data.writeFileDescriptor(outFd)
                data.writeFileDescriptor(outFd)
                data.writeStringArray(args)
                // ShellCallback.writeToParcel(null, data) writes a null strong binder
                data.writeStrongBinder(null)
                ResultReceiver(null).writeToParcel(data, 0)
                binder.transact(SHELL_COMMAND_TRANSACTION, data, reply, 0)
                reply.readException()
                true
            } catch (t: Throwable) {
                Log.w(TAG, "putSecureIntViaShizuku($key=$value) failed: ${t.message}")
                false
            } finally {
                data.recycle()
                reply.recycle()
                runCatching { devNull?.close() }
                runCatching { pipe?.get(0)?.close() }
                runCatching { pipe?.get(1)?.close() }
            }
        }
        if (!transactOk) return false
        return when (val readBack = getSecureIntViaShizuku(key)) {
            is SettingsReadResult.Value -> readBack.value == value
            SettingsReadResult.Failed -> true
        }
    }

    @SuppressLint("MissingPermission")
    private fun collectKnownAidAddresses(ctx: Context): Set<String> {
        val out = mutableSetOf<String>()
        runCatching { out += BondStore(ctx).knownAddresses() }
        out += OpenHearService.ui.value.keys
        out += OpenHearService.links.value.keys
        out += OpenHearService.sides.value.keys
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
            val bonded = runCatching { adapter?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            for (dev in bonded) {
                if (AidFilter.isCandidate(dev, out)) {
                    out += dev.address
                }
            }
        }
        return out.map { it.uppercase() }.toSet()
    }

    private fun handleIpcError(ctx: Context, err: Throwable) {
        val root = err.cause ?: err
        if (root is SecurityException || shizukuClient?.pingBinder() != true) {
            synchronized(lock) { audioService = null }
            refresh(ctx)
        }
    }

    private fun refreshTilesAndSync(ctx: Context) {
        runCatching {
            TileService.requestListeningState(ctx, ComponentName(ctx, MediaAudioTileService::class.java))
        }
        runCatching {
            TileService.requestListeningState(ctx, ComponentName(ctx, PhoneCallsTileService::class.java))
        }
        OpenHearService.requestSyncNow.tryEmit(Unit)
    }
}
