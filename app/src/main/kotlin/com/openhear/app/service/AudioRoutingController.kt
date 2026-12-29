package com.openhear.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.AttributionSource
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioProfile
import android.media.MediaRecorder
import android.os.Build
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
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

data class BluetoothLinkResetResult(
    val disconnected: Boolean,
    val reconnected: Boolean,
) {
    val succeeded: Boolean get() = disconnected && reconnected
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
    const val TYPE_BLUETOOTH_SCO = 7
    const val TYPE_BLUETOOTH_A2DP = 8
    const val TYPE_BUILTIN_MIC = 15
    const val TYPE_HEARING_AID = 23
    const val TYPE_BLE_HEADSET = 26

    const val AUDIO_MODE_NORMAL = 0
    const val AUDIO_MODE_RINGTONE = 1
    const val AUDIO_MODE_IN_CALL = 2
    const val AUDIO_MODE_IN_COMMUNICATION = 3
    const val AUDIO_MODE_CALL_SCREENING = 4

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

    data class AidRoutingTarget(
        val type: Int,
        val address: String,
    )

    fun isAnonymizedAddress(address: String?): Boolean {
        val norm = address?.trim()?.uppercase().orEmpty()
        return norm.startsWith("XX:XX:XX:XX:") && norm.length == 17
    }

    /**
     * Expands active hearing aid outputs across all known binaural peer addresses (e.g. both Left
     * and Right CSIP ears) using canonical uppercase MACs so a CSIP lead swap never bypasses a
     * disabled channel.
     */
    fun buildTargetAidDevices(
        connectedAids: List<AidRoutingTarget>,
        knownAidAddresses: Set<String>,
    ): List<AidRoutingTarget> {
        val realKnown = knownAidAddresses
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() && !isAnonymizedAddress(it) }
            .distinct()
        val targets = linkedSetOf<AidRoutingTarget>()
        val activeTypes = linkedSetOf<Int>()

        for (aid in connectedAids) {
            activeTypes += aid.type
            val norm = aid.address.trim().uppercase()
            if (norm.isNotEmpty() && !isAnonymizedAddress(norm)) {
                targets += AidRoutingTarget(aid.type, norm)
            }
        }

        val expansionTypes = activeTypes.ifEmpty {
            setOf(TYPE_BLE_HEADSET, TYPE_HEARING_AID)
        }
        for (type in expansionTypes) {
            for (addr in realKnown) {
                targets += AidRoutingTarget(type, addr)
            }
        }
        return targets.toList()
    }

    /**
     * Resolves the authoritative routing raw value (`ROUTING_AUTO`, `ROUTING_HEARING_DEVICE`, or
     * `ROUTING_BUILTIN_DEVICE`).
     *
     * When `Settings.Secure` was read successfully, it is always the source of truth so a stale
     * peer entry in `AudioDeviceInventory` cannot invert the UI state. `IAudioService` strategy
     * inspection is used only as a fallback when `Settings.Secure` cannot be read.
     */
    fun resolveEffectiveRawValue(
        settingsReadOk: Boolean,
        settingsValue: Int?,
        audioServiceDisabled: Boolean?,
        fallbackRawValue: Int,
    ): Int = if (settingsReadOk) {
        settingsValue ?: ROUTING_AUTO
    } else {
        when (audioServiceDisabled) {
            true -> ROUTING_BUILTIN_DEVICE
            false -> ROUTING_AUTO
            null -> fallbackRawValue
        }
    }

    fun isCallOrCommAudioMode(audioMode: Int): Boolean =
        audioMode == AUDIO_MODE_RINGTONE ||
            audioMode == AUDIO_MODE_IN_CALL ||
            audioMode == AUDIO_MODE_IN_COMMUNICATION ||
            audioMode == AUDIO_MODE_CALL_SCREENING

    /**
     * Distinguishes a real phone or VoIP call from media/camera apps (such as UniFi Protect or
     * Home Assistant) that enter `MODE_IN_COMMUNICATION` + `setCommunicationDevice(ble_headset)`
     * while playing `USAGE_MEDIA` streams with no Telecom call or `USAGE_VOICE_COMMUNICATION`
     * audio track.
     */
    fun isGenuineCallSession(
        audioMode: Int,
        telecomInCall: Boolean,
        hasVoiceCommPlayback: Boolean,
        hasMediaPlayback: Boolean,
    ): Boolean = when {
        audioMode == AUDIO_MODE_RINGTONE ||
            audioMode == AUDIO_MODE_IN_CALL ||
            audioMode == AUDIO_MODE_CALL_SCREENING -> true
        telecomInCall -> true
        audioMode == AUDIO_MODE_IN_COMMUNICATION && hasVoiceCommPlayback && !hasMediaPlayback -> true
        else -> false
    }

    /**
     * Decides whether the hearing aids' Bluetooth LE Audio / ASHA active-device slot should be
     * deactivated (`setActiveDevice(null)`) right now:
     * - Both Media & Calls OFF -> always suppress so neither media nor Telecom/Meet/VoIP/cameras
     *   can grab the hearing aids (GN 0xFEFE BLE control stays connected; Car BT / wired headsets
     *   untouched).
     * - Media ON, Calls OFF -> suppress immediately during any call, ringtone, or VoIP/comm
     *   session (including direct `setCommunicationDevice` callers), then restore automatically
     *   when back in `MODE_NORMAL`.
     * - Media OFF, Calls ON -> suppress by default so media apps and WebRTC/camera apps that grab
     *   `MODE_IN_COMMUNICATION` + `setCommunicationDevice(ble_headset)` (such as UniFi Protect or
     *   Home Assistant) cannot hijack audio onto the hearing aids; reactivate immediately whenever
     *   a real cellular or Telecom/VoIP call starts, and re-suppress after it ends.
     */
    fun shouldSuppressAidActiveDevice(
        mediaToAids: Boolean,
        callsToAids: Boolean,
        audioMode: Int,
        commDeviceIsAid: Boolean,
        telecomInCall: Boolean = false,
        hasVoiceCommPlayback: Boolean = false,
        hasMediaPlayback: Boolean = false,
    ): Boolean = when {
        !mediaToAids && !callsToAids -> true
        mediaToAids && !callsToAids -> isCallOrCommAudioMode(audioMode) || commDeviceIsAid || telecomInCall
        !mediaToAids && callsToAids -> !isGenuineCallSession(
            audioMode = audioMode,
            telecomInCall = telecomInCall,
            hasVoiceCommPlayback = hasVoiceCommPlayback,
            hasMediaPlayback = hasMediaPlayback,
        )
        else -> false
    }

    /**
     * Transition delay before applying Bluetooth active-device suppression/restoration:
     * - Call start (suppressing when Calls=OFF, or restoring when Media=OFF & Calls=ON) -> `0 ms`.
     * - Post-call settle (restoring when Calls=OFF, or re-suppressing when Media=OFF) -> `900 ms`.
     */
    fun activeDeviceEnforcementDelayMs(
        mediaToAids: Boolean,
        callsToAids: Boolean,
        shouldSuppress: Boolean,
    ): Long = when {
        mediaToAids && !callsToAids -> if (shouldSuppress) 0L else 900L
        !mediaToAids && callsToAids -> if (shouldSuppress) 900L else 0L
        else -> 0L
    }

    const val CONNECTION_POLICY_UNKNOWN = -1
    const val CONNECTION_POLICY_FORBIDDEN = 0
    const val CONNECTION_POLICY_ALLOWED = 100

    /**
     * Only forbid a profile on a hearing aid if it is currently allowed or connected — never touch
     * an unused profile (e.g. ASHA on an LE Audio hearing aid).
     */
    fun shouldForbidProfilePolicy(currentPolicy: Int?, isConnected: Boolean): Boolean =
        currentPolicy == CONNECTION_POLICY_ALLOWED || isConnected

    /**
     * Only restore a profile to `CONNECTION_POLICY_ALLOWED` if it is currently forbidden AND was
     * forbidden by OpenHear (or already known to belong to that profile), avoiding enabling unused
     * profiles.
     */
    fun shouldRestoreProfilePolicy(currentPolicy: Int?, forbiddenByApp: Boolean): Boolean =
        forbiddenByApp && currentPolicy != CONNECTION_POLICY_ALLOWED

    fun isOtherBluetoothAudioOutput(
        deviceType: Int,
        address: String?,
        knownAidAddresses: Set<String>,
    ): Boolean = when (deviceType) {
        TYPE_BLUETOOTH_A2DP, TYPE_BLUETOOTH_SCO -> true
        TYPE_BLE_HEADSET -> !matchesHearingAidOutput(deviceType, address, knownAidAddresses)
        else -> false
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
    private val adaFullCtor: java.lang.reflect.Constructor<*>?,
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

    /**
     * Clones an active aid's full `AudioDeviceAttributes` (including product name, audio profiles,
     * and descriptors) onto a peer MAC address. Needed to purge legacy entries stored via the
     * 1-arg `AudioDeviceAttributes(AudioDeviceInfo)` constructor because AOSP's
     * `AudioDeviceInventory.saveRemoveDeviceAsNonDefault` removes via full `.equals()`.
     */
    fun attributesClonedForAddress(info: AudioDeviceInfo, address: String): Any? {
        val ctor = adaFullCtor ?: return null
        return runCatching {
            val name = info.productName?.toString().orEmpty()
            val profiles = info.audioProfiles
            val descriptors: List<*> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                info.audioDescriptors
            } else {
                emptyList<Any>()
            }
            ctor.newInstance(roleOutput, info.type, address, name, profiles, descriptors)
        }.getOrNull()
    }

    fun attributesClonedFromCached(
        type: Int,
        address: String,
        productName: String,
        profiles: List<AudioProfile>,
        descriptors: List<Any>,
    ): Any? {
        val ctor = adaFullCtor ?: return null
        return runCatching {
            ctor.newInstance(roleOutput, type, address, productName, profiles, descriptors)
        }.getOrNull()
    }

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
                adaFullCtor = runCatching {
                    adaClass.getConstructor(
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        String::class.java,
                        String::class.java,
                        List::class.java,
                        List::class.java,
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
 * Optional reflection wrapper over `com.android.internal.telecom.ITelecomService` obtained via
 * `ShizukuBinderWrapper` (UID 2000) so OpenHear can tell real Telecom calls (including cellular
 * SIM calls and Telecom-integrated VoIP calls like Google Meet / WhatsApp / Teams) apart from
 * non-call apps that enter `MODE_IN_COMMUNICATION` (such as camera live-view apps), without
 * requiring any extra runtime permission.
 */
private class ShizukuTelecomService(
    private val service: Any,
    private val isInCallMethod: Method?,
    private val isRingingMethod: Method?,
) {
    fun isInCallOrRinging(): Boolean =
        invokeCheck(isInCallMethod) || invokeCheck(isRingingMethod)

    private fun invokeCheck(method: Method?): Boolean {
        if (method == null) return false
        return runCatching {
            val res = when (method.parameterCount) {
                0 -> method.invoke(service)
                1 -> method.invoke(service, SHELL_PACKAGE)
                2 -> method.invoke(service, SHELL_PACKAGE, null)
                else -> null
            }
            res as? Boolean == true
        }.getOrDefault(false)
    }

    companion object {
        private const val SHELL_PACKAGE = "com.android.shell"

        fun bind(wrappedBinder: IBinder): ShizukuTelecomService? = runCatching {
            val stub = Class.forName("com.android.internal.telecom.ITelecomService\$Stub")
            val asInterface = stub.getMethod("asInterface", IBinder::class.java)
            val svc = asInterface.invoke(null, wrappedBinder) ?: return null
            val methods = svc.javaClass.methods
            val isInCall = methods.firstOrNull { it.name == "isInCall" && it.parameterCount in 0..2 }
            val isRinging = methods.firstOrNull { it.name == "isRinging" && it.parameterCount in 0..2 }
            if (isInCall == null && isRinging == null) return null
            ShizukuTelecomService(svc, isInCall, isRinging)
        }.onFailure {
            Log.d("OpenHearRouting", "Optional ITelecomService bind skipped: ${it.message}")
        }.getOrNull()
    }
}

/**
 * Manages Bluetooth LE Audio (`BluetoothProfile.LE_AUDIO`) and ASHA (`BluetoothProfile.HEARING_AID`)
 * active-device suppression AND privileged profile connection-policy locking (`CONNECTION_POLICY_FORBIDDEN`
 * / `CONNECTION_POLICY_ALLOWED` via Shizuku UID 2000 `BLUETOOTH_PRIVILEGED`).
 *
 * Locking `connectionPolicy = CONNECTION_POLICY_FORBIDDEN` while suppressed eliminates the Android 17
 * mid-call reconnect race where a momentary BLE drop (`0x08`) + reconnect causes `BluetoothActiveDeviceManager`
 * to synchronously activate `LeAudioService` and `AudioModeSession` to execute `overrideRequestedRoute`
 * before any app broadcast can react — while keeping GN `0xFEFE` BLE GATT control connected and leaving
 * Car Bluetooth (A2DP/HFP), wired headsets, and non-aid earbuds completely untouched.
 */
private class BluetoothAidActiveDeviceBridge(
    context: Context,
    private val onProxyReady: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val policyLock = Any()
    @Volatile private var leAudioProxy: BluetoothProfile? = null
    @Volatile private var ashaProxy: BluetoothProfile? = null

    val isReady: Boolean
        get() = leAudioProxy != null || ashaProxy != null

    fun isConnected(address: String): Boolean {
        val leHit = leAudioProxy?.let { p ->
            connectedDevicesOf(p).any { it.address.equals(address, ignoreCase = true) }
        } == true
        if (leHit) return true
        return ashaProxy?.let { p ->
            connectedDevicesOf(p).any { it.address.equals(address, ignoreCase = true) }
        } == true
    }

    @SuppressLint("MissingPermission")
    fun start() {
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                when (profile) {
                    PROFILE_LE_AUDIO -> leAudioProxy = proxy
                    BluetoothProfile.HEARING_AID -> ashaProxy = proxy
                }
                onProxyReady()
            }

            override fun onServiceDisconnected(profile: Int) {
                when (profile) {
                    PROFILE_LE_AUDIO -> leAudioProxy = null
                    BluetoothProfile.HEARING_AID -> ashaProxy = null
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { adapter.getProfileProxy(appContext, listener, PROFILE_LE_AUDIO) }
        }
        runCatching { adapter.getProfileProxy(appContext, listener, BluetoothProfile.HEARING_AID) }
    }

    @SuppressLint("MissingPermission")
    fun isAidActive(knownAidAddresses: Set<String>): Boolean {
        if (knownAidAddresses.isEmpty()) return false
        val leActive = leAudioProxy?.let { activeDevicesOf(it) }.orEmpty()
        if (leActive.any { dev -> knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) } }) {
            return true
        }
        val ashaActive = ashaProxy?.let { activeDevicesOf(it) }.orEmpty()
        return ashaActive.any { dev -> knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) } }
    }

    /**
     * Returns `true` if any known hearing aid is still active OR still allowed/connected on
     * LE Audio or ASHA (i.e. suppression has not yet fully locked down both ears).
     */
    @SuppressLint("MissingPermission")
    fun isAidActiveOrAllowed(knownAidAddresses: Set<String>): Boolean {
        if (knownAidAddresses.isEmpty()) return false
        if (isAidActive(knownAidAddresses)) return true
        val aidDevices = resolveBondedAidDevices(knownAidAddresses)
        if (aidDevices.isEmpty()) return false

        leAudioProxy?.let { proxy ->
            val connectedAddrs = connectedDevicesOf(proxy).map { it.address.uppercase() }.toSet()
            for (dev in aidDevices) {
                val policy = invokeGetConnectionPolicy(proxy, dev)
                if (AudioRoutingPolicy.shouldForbidProfilePolicy(policy, dev.address.uppercase() in connectedAddrs)) {
                    return true
                }
            }
        }
        ashaProxy?.let { proxy ->
            val connectedAddrs = connectedDevicesOf(proxy).map { it.address.uppercase() }.toSet()
            for (dev in aidDevices) {
                val policy = invokeGetConnectionPolicy(proxy, dev)
                if (AudioRoutingPolicy.shouldForbidProfilePolicy(policy, dev.address.uppercase() in connectedAddrs)) {
                    return true
                }
            }
        }
        return false
    }

    fun hasForbiddenAidProfiles(knownAidAddresses: Set<String>): Boolean = synchronized(policyLock) {
        val norm = knownAidAddresses.map { it.uppercase() }.toSet()
        loadAddrSetLocked(KEY_FORBIDDEN_LE_AUDIO).any { it in norm } ||
            loadAddrSetLocked(KEY_FORBIDDEN_ASHA).any { it in norm }
    }

    /**
     * Deactivates LE Audio / ASHA active device AND locks `CONNECTION_POLICY_FORBIDDEN` on both
     * binaural hearing aid ears (when allowed/connected) so BLE drops + reconnects mid-call cannot
     * re-trigger `BluetoothActiveDeviceManager` / `AudioModeSession.overrideRequestedRoute`.
     * Never touches Car Bluetooth (HFP/A2DP), wired headsets, or unrelated LE Audio earbuds.
     *
     * Returns `true` if any active device or profile policy changed on this call.
     */
    @SuppressLint("MissingPermission")
    fun deactivateIfAidActive(knownAidAddresses: Set<String>): Boolean {
        if (knownAidAddresses.isEmpty()) return false
        var changed = false
        val aidDevices = resolveBondedAidDevices(knownAidAddresses)

        leAudioProxy?.let { proxy ->
            val active = activeDevicesOf(proxy)
            val aidActive = active.any { dev ->
                knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) }
            }
            if (aidActive && invokeSetActiveDevice(proxy, null)) {
                changed = true
            }
            val connectedAddrs = connectedDevicesOf(proxy).map { it.address.uppercase() }.toSet()
            for (dev in aidDevices) {
                val addr = dev.address.uppercase()
                val curPolicy = invokeGetConnectionPolicy(proxy, dev)
                if (AudioRoutingPolicy.shouldForbidProfilePolicy(curPolicy, addr in connectedAddrs)) {
                    if (invokeSetConnectionPolicy(proxy, dev, AudioRoutingPolicy.CONNECTION_POLICY_FORBIDDEN)) {
                        recordForbiddenLocked(KEY_FORBIDDEN_LE_AUDIO, addr)
                        changed = true
                    }
                }
            }
        }
        ashaProxy?.let { proxy ->
            val active = activeDevicesOf(proxy)
            val aidActive = active.any { dev ->
                knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) }
            }
            if (aidActive && invokeSetActiveDevice(proxy, null)) {
                changed = true
            }
            val connectedAddrs = connectedDevicesOf(proxy).map { it.address.uppercase() }.toSet()
            for (dev in aidDevices) {
                val addr = dev.address.uppercase()
                val curPolicy = invokeGetConnectionPolicy(proxy, dev)
                if (AudioRoutingPolicy.shouldForbidProfilePolicy(curPolicy, addr in connectedAddrs)) {
                    if (invokeSetConnectionPolicy(proxy, dev, AudioRoutingPolicy.CONNECTION_POLICY_FORBIDDEN)) {
                        recordForbiddenLocked(KEY_FORBIDDEN_ASHA, addr)
                        changed = true
                    }
                }
            }
        }
        return changed
    }

    /**
     * Re-allows any LE Audio / ASHA profiles previously set to `CONNECTION_POLICY_FORBIDDEN` by
     * OpenHear (which automatically reconnects them over the live BLE ACL) and restores a connected
     * hearing aid as the active LE Audio / ASHA device, UNLESS another non-hearing-aid Bluetooth
     * audio device (e.g. Car Bluetooth or regular earbuds) is active.
     *
     * Returns `true` if any profile policy was re-allowed or active device was restored.
     */
    @SuppressLint("MissingPermission")
    fun restoreIfAidConnected(knownAidAddresses: Set<String>): Boolean {
        if (knownAidAddresses.isEmpty()) return false
        if (isOtherBluetoothDeviceActive(knownAidAddresses)) return false

        var restored = false
        val aidDevices = resolveBondedAidDevices(knownAidAddresses)

        leAudioProxy?.let { proxy ->
            val forbiddenLe = synchronized(policyLock) { loadAddrSetLocked(KEY_FORBIDDEN_LE_AUDIO) }
            for (dev in aidDevices) {
                val addr = dev.address.uppercase()
                val curPolicy = invokeGetConnectionPolicy(proxy, dev)
                if (AudioRoutingPolicy.shouldRestoreProfilePolicy(curPolicy, addr in forbiddenLe)) {
                    if (invokeSetConnectionPolicy(proxy, dev, AudioRoutingPolicy.CONNECTION_POLICY_ALLOWED)) {
                        clearForbiddenLocked(KEY_FORBIDDEN_LE_AUDIO, addr)
                        restored = true
                    }
                } else if (addr in forbiddenLe && curPolicy == AudioRoutingPolicy.CONNECTION_POLICY_ALLOWED) {
                    clearForbiddenLocked(KEY_FORBIDDEN_LE_AUDIO, addr)
                }
            }

            val active = activeDevicesOf(proxy)
            val aidAlreadyActive = active.any { dev ->
                knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) }
            }
            val otherLeActive = active.any { dev ->
                knownAidAddresses.none { it.equals(dev.address, ignoreCase = true) }
            }
            if (!aidAlreadyActive && !otherLeActive) {
                val connectedAid = connectedDevicesOf(proxy).firstOrNull { dev ->
                    knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) }
                }
                if (connectedAid != null && invokeSetActiveDevice(proxy, connectedAid)) {
                    restored = true
                }
            }
        }
        ashaProxy?.let { proxy ->
            val forbiddenAsha = synchronized(policyLock) { loadAddrSetLocked(KEY_FORBIDDEN_ASHA) }
            for (dev in aidDevices) {
                val addr = dev.address.uppercase()
                val curPolicy = invokeGetConnectionPolicy(proxy, dev)
                if (AudioRoutingPolicy.shouldRestoreProfilePolicy(curPolicy, addr in forbiddenAsha)) {
                    if (invokeSetConnectionPolicy(proxy, dev, AudioRoutingPolicy.CONNECTION_POLICY_ALLOWED)) {
                        clearForbiddenLocked(KEY_FORBIDDEN_ASHA, addr)
                        restored = true
                    }
                } else if (addr in forbiddenAsha && curPolicy == AudioRoutingPolicy.CONNECTION_POLICY_ALLOWED) {
                    clearForbiddenLocked(KEY_FORBIDDEN_ASHA, addr)
                }
            }

            if (!restored) {
                val active = activeDevicesOf(proxy)
                val aidAlreadyActive = active.any { dev ->
                    knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) }
                }
                if (!aidAlreadyActive) {
                    val connectedAid = connectedDevicesOf(proxy).firstOrNull { dev ->
                        knownAidAddresses.any { it.equals(dev.address, ignoreCase = true) }
                    }
                    if (connectedAid != null && invokeSetActiveDevice(proxy, connectedAid)) {
                        restored = true
                    }
                }
            }
        }
        return restored
    }

    @SuppressLint("MissingPermission")
    private fun resolveBondedAidDevices(knownAidAddresses: Set<String>): List<BluetoothDevice> {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        val byAddr = bonded.associateBy { it.address.uppercase() }
        val result = mutableListOf<BluetoothDevice>()
        for (raw in knownAidAddresses) {
            val norm = raw.trim().uppercase()
            if (norm.isEmpty() || AudioRoutingPolicy.isAnonymizedAddress(norm)) continue
            val dev = byAddr[norm] ?: runCatching { adapter.getRemoteDevice(norm) }.getOrNull()
            if (dev != null) result += dev
        }
        return result
    }

    private fun loadAddrSetLocked(key: String): Set<String> =
        prefs.getStringSet(key, emptySet()).orEmpty().map { it.uppercase() }.toSet()

    private fun recordForbiddenLocked(key: String, addr: String) = synchronized(policyLock) {
        val next = loadAddrSetLocked(key).toMutableSet()
        if (next.add(addr.uppercase())) {
            prefs.edit().putStringSet(key, next).apply()
        }
    }

    private fun clearForbiddenLocked(key: String, addr: String) = synchronized(policyLock) {
        val next = loadAddrSetLocked(key).toMutableSet()
        if (next.remove(addr.uppercase())) {
            prefs.edit().putStringSet(key, next).apply()
        }
    }

    @SuppressLint("MissingPermission")
    private fun isOtherBluetoothDeviceActive(knownAidAddresses: Set<String>): Boolean {
        val am = appContext.getSystemService(AudioManager::class.java) ?: return false
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { info ->
            AudioRoutingPolicy.isOtherBluetoothAudioOutput(info.type, info.address, knownAidAddresses)
        }
    }

    @SuppressLint("MissingPermission")
    private fun activeDevicesOf(proxy: BluetoothProfile): List<BluetoothDevice> = runCatching {
        val m = proxy.javaClass.getMethod("getActiveDevices")
        (m.invoke(proxy) as? List<*>)?.filterIsInstance<BluetoothDevice>().orEmpty()
    }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    private fun connectedDevicesOf(proxy: BluetoothProfile): List<BluetoothDevice> = runCatching {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        proxy.connectedDevices.orEmpty()
    }.getOrDefault(emptyList())

    private fun wrapProfileServiceWithShizuku(proxy: BluetoothProfile): Any? {
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val rawService = runCatching {
            val getSvc = proxy.javaClass.getDeclaredMethod("getService")
            getSvc.isAccessible = true
            getSvc.invoke(proxy)
        }.getOrNull() ?: return null
        val asBinder = runCatching {
            rawService.javaClass.getMethod("asBinder").invoke(rawService) as? IBinder
        }.getOrNull() ?: return null
        val wrapped = ShizukuBinderWrapper(asBinder)
        val ifaceName = asBinder.interfaceDescriptor ?: return null
        val stub = Class.forName("$ifaceName\$Stub")
        return stub.getMethod("asInterface", IBinder::class.java).invoke(null, wrapped)
    }

    private fun shellAttributionSource(): AttributionSource =
        AttributionSource.Builder(2000)
            .setPackageName("com.android.shell")
            .build()

    private fun invokeGetConnectionPolicy(proxy: BluetoothProfile, device: BluetoothDevice): Int? =
        runCatching {
            val shizukuSvc = wrapProfileServiceWithShizuku(proxy) ?: return@runCatching null
            val methods = shizukuSvc.javaClass.methods.filter { it.name == "getConnectionPolicy" }
            val m3 = methods.firstOrNull {
                it.parameterCount == 2 &&
                    it.parameterTypes[0] == BluetoothDevice::class.java &&
                    it.parameterTypes[1] == AttributionSource::class.java
            }
            if (m3 != null) {
                return@runCatching m3.invoke(shizukuSvc, device, shellAttributionSource()) as? Int
            }
            val m1 = methods.firstOrNull {
                it.parameterCount == 1 && it.parameterTypes[0] == BluetoothDevice::class.java
            }
            if (m1 != null) {
                return@runCatching m1.invoke(shizukuSvc, device) as? Int
            }
            null
        }.getOrNull()

    private fun invokeSetConnectionPolicy(
        proxy: BluetoothProfile,
        device: BluetoothDevice,
        policy: Int,
    ): Boolean = runCatching {
        val shizukuSvc = wrapProfileServiceWithShizuku(proxy) ?: return@runCatching false
        val methods = shizukuSvc.javaClass.methods.filter { it.name == "setConnectionPolicy" }
        val m3 = methods.firstOrNull {
            it.parameterCount == 3 &&
                it.parameterTypes[0] == BluetoothDevice::class.java &&
                it.parameterTypes[1] == Int::class.javaPrimitiveType &&
                it.parameterTypes[2] == AttributionSource::class.java
        }
        if (m3 != null) {
            return@runCatching (m3.invoke(shizukuSvc, device, policy, shellAttributionSource()) as? Boolean) == true
        }
        val m2 = methods.firstOrNull {
            it.parameterCount == 2 &&
                it.parameterTypes[0] == BluetoothDevice::class.java &&
                it.parameterTypes[1] == Int::class.javaPrimitiveType
        }
        if (m2 != null) {
            return@runCatching (m2.invoke(shizukuSvc, device, policy) as? Boolean) == true
        }
        false
    }.onFailure {
        Log.w("OpenHearRouting", "Shizuku setConnectionPolicy($device, $policy) failed: ${it.cause?.message ?: it.message}")
    }.getOrDefault(false)

    private fun invokeSetActiveDevice(proxy: BluetoothProfile, device: BluetoothDevice?): Boolean {
        // 1. Direct proxy call — LeAudioService.setActiveDevice only checks BLUETOOTH_CONNECT.
        val directResult = runCatching {
            val m = proxy.javaClass.getMethod("setActiveDevice", BluetoothDevice::class.java)
            (m.invoke(proxy, device) as? Boolean) == true
        }
        if (directResult.getOrNull() == true) return true
        val err = directResult.exceptionOrNull()
        if (err != null) {
            Log.d("OpenHearRouting", "Direct setActiveDevice($device) failed (${err.cause?.message ?: err.message}); trying Shizuku binder")
        }

        // 2. Fallback via ShizukuBinderWrapper on underlying IBluetoothLeAudio / IBluetoothHearingAid
        // with com.android.shell (UID 2000) AttributionSource.
        return runCatching {
            val shizukuSvc = wrapProfileServiceWithShizuku(proxy) ?: return@runCatching false
            val setMethod = shizukuSvc.javaClass.getMethod(
                "setActiveDevice",
                BluetoothDevice::class.java,
                AttributionSource::class.java,
            )
            (setMethod.invoke(shizukuSvc, device, shellAttributionSource()) as? Boolean) == true
        }.onFailure {
            Log.w("OpenHearRouting", "Shizuku setActiveDevice($device) failed: ${it.cause?.message ?: it.message}")
        }.getOrDefault(false)
    }

    companion object {
        private const val PROFILE_LE_AUDIO = 22
        private const val PREFS_NAME = "openhear_routing_policy_prefs"
        private const val KEY_FORBIDDEN_LE_AUDIO = "forbidden_le_audio_addrs"
        private const val KEY_FORBIDDEN_ASHA = "forbidden_asha_addrs"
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
    private val opMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val callbackExecutor = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow(AudioRoutingState())
    val state: StateFlow<AudioRoutingState> = _state.asStateFlow()

    @Volatile private var initialized = false
    @Volatile private var appContext: Context? = null
    @Volatile private var shizukuClient: ShizukuRoutingClient? = null
    @Volatile private var audioService: ShizukuAudioService? = null
    @Volatile private var telecomService: ShizukuTelecomService? = null
    @Volatile private var btActiveBridge: BluetoothAidActiveDeviceBridge? = null
    @Volatile private var permissionDenied = false
    @Volatile private var demoMediaToAids = true
    @Volatile private var demoCallsToAids = true
    @Volatile private var suppressedAidActiveDevice = false
    @Volatile private var cachedAidMeta: CachedAidDeviceMeta? = null

    private var reconcileJob: Job? = null
    private var refreshJob: Job? = null
    private var activeDeviceJob: Job? = null

    private data class CachedAidDeviceMeta(
        val type: Int,
        val productName: String,
        val profiles: List<AudioProfile>,
        val descriptors: List<Any>,
    )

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
        synchronized(lock) {
            audioService = null
            telecomService = null
        }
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

            val btBridge = BluetoothAidActiveDeviceBridge(ctx) {
                scheduleActiveDeviceEnforcement(ctx, delayMs = 150L)
            }
            btActiveBridge = btBridge
            btBridge.start()

            val btActiveReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    if (dev != null) {
                        val known = collectKnownAidAddresses(ctx)
                        if (known.any { it.equals(dev.address, ignoreCase = true) }) {
                            // ActiveDeviceManager just made a hearing aid active (e.g. after reconnect).
                            // Suppress immediately if policy requires it.
                            scheduleActiveDeviceEnforcement(ctx, delayMs = 0L)
                        }
                    }
                }
            }
            runCatching {
                ContextCompat.registerReceiver(
                    ctx,
                    btActiveReceiver,
                    IntentFilter().apply {
                        addAction("android.bluetooth.action.LE_AUDIO_ACTIVE_DEVICE_CHANGED")
                        addAction("android.bluetooth.hearingaid.profile.action.ACTIVE_DEVICE_CHANGED")
                    },
                    ContextCompat.RECEIVER_EXPORTED,
                )
            }

            val am = ctx.getSystemService(AudioManager::class.java)
            am?.registerAudioDeviceCallback(
                object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                        val known = collectKnownAidAddresses(ctx)
                        val matched = addedDevices.filter { d ->
                            d.isSink && AudioRoutingPolicy.matchesHearingAidOutput(d.type, d.address, known)
                        }
                        if (matched.isNotEmpty()) {
                            cacheAidDeviceMetadata(matched.first())
                            scheduleActiveDeviceEnforcement(ctx, delayMs = 0L)
                            scheduleReconcile(ctx, delayMs = 1_500L)
                        }
                    }

                    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                        val known = collectKnownAidAddresses(ctx)
                        val otherBtRemoved = removedDevices.any { d ->
                            d.isSink && AudioRoutingPolicy.isOtherBluetoothAudioOutput(d.type, d.address, known)
                        }
                        if (otherBtRemoved) {
                            // Car Bluetooth or regular earbuds disconnected -> restore hearing aids if policy allows.
                            scheduleActiveDeviceEnforcement(ctx, delayMs = 600L)
                        }
                    }
                },
                Handler(Looper.getMainLooper()),
            )
            runCatching {
                am?.addOnModeChangedListener(callbackExecutor) { mode ->
                    onCallOrCommStateChanged(ctx, modeOverride = mode)
                }
            }
            runCatching {
                am?.addOnCommunicationDeviceChangedListener(callbackExecutor) { dev ->
                    onCallOrCommStateChanged(ctx, commDeviceOverride = dev)
                }
            }
            runCatching {
                am?.registerAudioPlaybackCallback(
                    object : AudioManager.AudioPlaybackCallback() {
                        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                            val st = _state.value
                            if (!st.stateKnown || st.mediaToAids == st.callsToAids) return
                            onCallOrCommStateChanged(ctx, playbackConfigsOverride = configs)
                        }
                    },
                    Handler(Looper.getMainLooper()),
                )
            }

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
            opMutex.withLock {
                val rawValue = AudioRoutingPolicy.targetRawValue(enabled)
                val prevState = _state.value
                val nextMedia = if (channel == RoutingChannel.MEDIA) enabled else prevState.mediaToAids
                val nextCalls = if (channel == RoutingChannel.CALLS) enabled else prevState.callsToAids
                val knownAddrs = collectKnownAidAddresses(ctx)

                // If enabling brings at least one channel back onto the hearing aids (and we aren't
                // currently suppressing for an active call), reactivate LE Audio / ASHA first so
                // Android sees the hearing aid output cleanly.
                var restoredActive = false
                if (enabled && !shouldSuppressNow(ctx, nextMedia, nextCalls, knownAddrs)) {
                    restoredActive = btActiveBridge?.restoreIfAidConnected(knownAddrs) == true
                    if (restoredActive) {
                        suppressedAidActiveDevice = false
                        OpenHearService.addLog("audio routing: reactivated hearing aid LE Audio")
                        delay(250L)
                    }
                }

                val audioOk = applyAudioServiceRouting(ctx, channel, enabled)
                val settingsOk = putSecureIntViaShizuku(channel.secureKey, rawValue)
                if (!settingsOk && !audioOk && !restoredActive) {
                    val msg = "Could not apply ${channel.label} routing via Shizuku."
                    _state.update { it.copy(busyChannel = null, lastError = msg) }
                    syncStateFromShizuku(ctx)
                    return@withLock RoutingToggleOutcome.Failed(msg)
                }

                // Enforce LE Audio / ASHA active-device suppression immediately when policy demands it
                // (e.g. both channels OFF, or Calls toggled OFF while a call/Meet/VoIP session is active).
                if (shouldSuppressNow(ctx, nextMedia, nextCalls, knownAddrs)) {
                    if (btActiveBridge?.deactivateIfAidActive(knownAddrs) == true) {
                        suppressedAidActiveDevice = true
                        OpenHearService.addLog("audio routing: deactivated hearing aid LE Audio")
                    }
                } else if (!restoredActive && suppressedAidActiveDevice) {
                    if (btActiveBridge?.restoreIfAidConnected(knownAddrs) == true) {
                        suppressedAidActiveDevice = false
                        OpenHearService.addLog("audio routing: reactivated hearing aid LE Audio")
                    }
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
                if (settingsOk) {
                    syncStateFromShizuku(ctx, notifyOnChange = false)
                }
                if (restoredActive) {
                    // Scrub any SystemUI 1-arg entry once AudioDeviceInfo finishes re-registering.
                    scheduleReconcile(ctx, delayMs = 1_500L)
                }
                refreshTilesAndSync(ctx)
                RoutingToggleOutcome.Applied(channel, enabled)
            }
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
     * Re-applies any disabled (`Phone`) routing policy (or clears stale legacy non-default entries
     * when enabled) after startup or a hearing aid reconnect.
     */
    fun scheduleReconcile(context: Context, delayMs: Long = 1_500L) {
        val ctx = context.applicationContext
        reconcileJob?.cancel()
        reconcileJob = scope.launch {
            delay(delayMs)
            reconcileDisabledChannels(ctx)
        }
    }

    private suspend fun reconcileDisabledChannels(ctx: Context) {
        if (PreferencesStore.get(ctx).settings.value.demoMode) return
        opMutex.withLock {
            val status = synchronized(lock) {
                refreshStatusOnlyLocked(ctx)
                _state.value.shizuku
            }
            if (!status.canControl) return
            val svc = synchronized(lock) { audioService } ?: return
            val knownAddrs = collectKnownAidAddresses(ctx)
            val readResult = syncStateFromShizuku(ctx, notifyOnChange = true)
            val st = _state.value

            if (!st.mediaToAids) {
                runCatching { applyAudioServiceRouting(ctx, RoutingChannel.MEDIA, enabled = false) }
                    .onSuccess { if (it) OpenHearService.addLog("audio routing: re-applied Media -> Phone speaker after reconnect") }
            } else if (readResult?.mediaFromSettings == true &&
                readAudioServiceDisabled(svc, RoutingChannel.MEDIA, knownAddrs) == true
            ) {
                runCatching { applyAudioServiceRouting(ctx, RoutingChannel.MEDIA, enabled = true) }
                    .onSuccess { if (it) OpenHearService.addLog("audio routing: cleared stale Media non-default entries") }
            }

            if (!st.callsToAids) {
                runCatching { applyAudioServiceRouting(ctx, RoutingChannel.CALLS, enabled = false) }
                    .onSuccess { if (it) OpenHearService.addLog("audio routing: re-applied Calls -> Phone after reconnect") }
            } else if (readResult?.callsFromSettings == true &&
                readAudioServiceDisabled(svc, RoutingChannel.CALLS, knownAddrs) == true
            ) {
                runCatching { applyAudioServiceRouting(ctx, RoutingChannel.CALLS, enabled = true) }
                    .onSuccess { if (it) OpenHearService.addLog("audio routing: cleared stale Calls non-default entries") }
            }

            enforceActiveDevicePolicyLocked(ctx, st.mediaToAids, st.callsToAids, knownAddrs)
        }
    }

    private fun onCallOrCommStateChanged(
        ctx: Context,
        modeOverride: Int? = null,
        commDeviceOverride: AudioDeviceInfo? = null,
        playbackConfigsOverride: List<AudioPlaybackConfiguration>? = null,
    ) {
        if (PreferencesStore.get(ctx).settings.value.demoMode) return
        val st = _state.value
        if (!st.stateKnown) return
        if (st.mediaToAids && st.callsToAids && !suppressedAidActiveDevice) return

        val known = collectKnownAidAddresses(ctx)
        val suppress = shouldSuppressNow(
            ctx = ctx,
            mediaToAids = st.mediaToAids,
            callsToAids = st.callsToAids,
            knownAddrs = known,
            modeOverride = modeOverride,
            commDeviceOverride = commDeviceOverride,
            playbackConfigsOverride = playbackConfigsOverride,
        )
        // Avoid cancelling or churning work on rapid media buffering events when BT state already matches.
        val bridge = btActiveBridge
        if (activeDeviceJob?.isActive != true && bridge != null) {
            if (suppress && !bridge.isAidActiveOrAllowed(known)) return
            if (!suppress && bridge.isAidActive(known) && !suppressedAidActiveDevice && !bridge.hasForbiddenAidProfiles(known)) {
                return
            }
        }
        val delayMs = AudioRoutingPolicy.activeDeviceEnforcementDelayMs(
            mediaToAids = st.mediaToAids,
            callsToAids = st.callsToAids,
            shouldSuppress = suppress,
        )
        scheduleActiveDeviceEnforcement(ctx, delayMs = delayMs)
    }

    private fun scheduleActiveDeviceEnforcement(ctx: Context, delayMs: Long) {
        activeDeviceJob?.cancel()
        activeDeviceJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            opMutex.withLock {
                if (PreferencesStore.get(ctx).settings.value.demoMode) return@withLock
                val st = _state.value
                if (!st.stateKnown) return@withLock
                val known = collectKnownAidAddresses(ctx)
                enforceActiveDevicePolicyLocked(ctx, st.mediaToAids, st.callsToAids, known)
            }
        }
    }

    private fun inspectActivePlaybackUsages(
        am: AudioManager?,
        configsOverride: List<AudioPlaybackConfiguration>? = null,
    ): Pair<Boolean, Boolean> {
        val configs = configsOverride
            ?: runCatching { am?.activePlaybackConfigurations.orEmpty() }.getOrDefault(emptyList())
        var hasVoiceComm = false
        var hasMedia = false
        for (cfg in configs) {
            val active = runCatching {
                cfg.javaClass.getMethod("isActive").invoke(cfg) as? Boolean
            }.getOrNull() ?: true
            if (!active) continue
            when (cfg.audioAttributes.usage) {
                AudioAttributes.USAGE_VOICE_COMMUNICATION -> hasVoiceComm = true
                AudioAttributes.USAGE_MEDIA,
                AudioAttributes.USAGE_GAME,
                AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY,
                -> hasMedia = true
            }
        }
        return hasVoiceComm to hasMedia
    }

    private fun shouldSuppressNow(
        ctx: Context,
        mediaToAids: Boolean,
        callsToAids: Boolean,
        knownAddrs: Set<String>,
        modeOverride: Int? = null,
        commDeviceOverride: AudioDeviceInfo? = null,
        playbackConfigsOverride: List<AudioPlaybackConfiguration>? = null,
    ): Boolean {
        if (!mediaToAids && !callsToAids) return true
        if (mediaToAids && callsToAids) return false

        val am = ctx.getSystemService(AudioManager::class.java)
        val mode = modeOverride ?: runCatching { am?.mode }.getOrNull() ?: AudioRoutingPolicy.AUDIO_MODE_NORMAL
        val commDev = commDeviceOverride ?: runCatching { am?.communicationDevice }.getOrNull()
        val commIsAid = commDev != null &&
            AudioRoutingPolicy.matchesHearingAidOutput(commDev.type, commDev.address, knownAddrs)
        val telecomInCall = telecomService?.isInCallOrRinging() == true
        val (hasVoiceCommPlayback, hasMediaPlayback) = if (mode == AudioRoutingPolicy.AUDIO_MODE_IN_COMMUNICATION) {
            inspectActivePlaybackUsages(am, playbackConfigsOverride)
        } else {
            false to false
        }
        return AudioRoutingPolicy.shouldSuppressAidActiveDevice(
            mediaToAids = mediaToAids,
            callsToAids = callsToAids,
            audioMode = mode,
            commDeviceIsAid = commIsAid,
            telecomInCall = telecomInCall,
            hasVoiceCommPlayback = hasVoiceCommPlayback,
            hasMediaPlayback = hasMediaPlayback,
        )
    }

    private fun enforceActiveDevicePolicyLocked(
        ctx: Context,
        mediaToAids: Boolean,
        callsToAids: Boolean,
        knownAddrs: Set<String>,
    ) {
        val bridge = btActiveBridge ?: return
        if (!bridge.isReady) return
        val suppress = shouldSuppressNow(ctx, mediaToAids, callsToAids, knownAddrs)
        if (suppress) {
            if (bridge.deactivateIfAidActive(knownAddrs)) {
                suppressedAidActiveDevice = true
                val reason = when {
                    !mediaToAids && !callsToAids -> "Media & Calls off"
                    !mediaToAids -> "Media off"
                    else -> "call/VoIP active"
                }
                OpenHearService.addLog("audio routing: locked hearing aid LE Audio off ($reason)")
            }
        } else if (suppressedAidActiveDevice || bridge.hasForbiddenAidProfiles(knownAddrs) || !mediaToAids || !callsToAids) {
            if (bridge.restoreIfAidConnected(knownAddrs)) {
                suppressedAidActiveDevice = false
                val reason = if (!mediaToAids && callsToAids) "call active" else "restored"
                OpenHearService.addLog("audio routing: restored hearing aid LE Audio ($reason)")
            }
        }
    }

    private fun cacheAidDeviceMetadata(info: AudioDeviceInfo) {
        val descriptors: List<Any> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { info.audioDescriptors.filterNotNull() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        cachedAidMeta = CachedAidDeviceMeta(
            type = info.type,
            productName = info.productName?.toString().orEmpty(),
            profiles = runCatching { info.audioProfiles }.getOrDefault(emptyList()),
            descriptors = descriptors,
        )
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
            if (granted) {
                if (audioService == null) {
                    audioService = client.wrapSystemService(Context.AUDIO_SERVICE)?.let(ShizukuAudioService::bind)
                }
                if (telecomService == null) {
                    telecomService = client.wrapSystemService(Context.TELECOM_SERVICE)?.let(ShizukuTelecomService::bind)
                }
            } else {
                audioService = null
                telecomService = null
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

        // Android 14+ hides hearing_aid_*_routing without @Readable, so skip the guaranteed-to-fail
        // unprivileged read whenever Shizuku is active (avoids DatabaseUtils SecurityException spam).
        val skipUnpriv = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && shizukuStatus.canControl
        val unprivMedia = if (skipUnpriv) {
            null
        } else {
            runCatching {
                Settings.Secure.getInt(ctx.contentResolver, AudioRoutingPolicy.KEY_MEDIA_ROUTING)
            }.getOrNull()
        }
        val unprivCalls = if (skipUnpriv) {
            null
        } else {
            runCatching {
                Settings.Secure.getInt(ctx.contentResolver, AudioRoutingPolicy.KEY_CALL_ROUTING)
            }.getOrNull()
        }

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

    private data class SyncReadSummary(
        val mediaFromSettings: Boolean,
        val callsFromSettings: Boolean,
    )

    /**
     * Reads true live routing state via Shizuku (`settings get` + `IAudioService` fallback).
     * Runs on IO thread because Android 14+ restricts direct `Settings.Secure.getInt` on hidden
     * `hearing_aid_*_routing` keys without `@Readable`.
     */
    private fun syncStateFromShizuku(ctx: Context, notifyOnChange: Boolean = false): SyncReadSummary? {
        if (PreferencesStore.get(ctx).settings.value.demoMode) return null
        val svc = synchronized(lock) { audioService }
        if (shizukuClient?.pingBinder() != true || svc == null) return null

        val knownAddrs = collectKnownAidAddresses(ctx)
        val activeAidAddrs = collectConnectedAidAddresses(ctx, knownAddrs).ifEmpty { knownAddrs }
        val mediaSetting = getSecureIntViaShizuku(AudioRoutingPolicy.KEY_MEDIA_ROUTING)
        val callsSetting = getSecureIntViaShizuku(AudioRoutingPolicy.KEY_CALL_ROUTING)

        val mediaAudioDisabled = if (mediaSetting is SettingsReadResult.Failed) {
            readAudioServiceDisabled(svc, RoutingChannel.MEDIA, activeAidAddrs)
        } else {
            null
        }
        val callsAudioDisabled = if (callsSetting is SettingsReadResult.Failed) {
            readAudioServiceDisabled(svc, RoutingChannel.CALLS, activeAidAddrs)
        } else {
            null
        }

        val mediaRaw = AudioRoutingPolicy.resolveEffectiveRawValue(
            settingsReadOk = mediaSetting is SettingsReadResult.Value,
            settingsValue = (mediaSetting as? SettingsReadResult.Value)?.value,
            audioServiceDisabled = mediaAudioDisabled,
            fallbackRawValue = _state.value.mediaRawValue,
        )
        val callsRaw = AudioRoutingPolicy.resolveEffectiveRawValue(
            settingsReadOk = callsSetting is SettingsReadResult.Value,
            settingsValue = (callsSetting as? SettingsReadResult.Value)?.value,
            audioServiceDisabled = callsAudioDisabled,
            fallbackRawValue = _state.value.callsRawValue,
        )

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
        if (changed || !nextMedia || !nextCalls || btActiveBridge?.hasForbiddenAidProfiles(knownAddrs) == true) {
            scheduleActiveDeviceEnforcement(ctx, delayMs = 0L)
        }
        return SyncReadSummary(
            mediaFromSettings = mediaSetting is SettingsReadResult.Value,
            callsFromSettings = callsSetting is SettingsReadResult.Value,
        )
    }

    private fun collectConnectedAidAddresses(ctx: Context, knownAddrs: Set<String>): Set<String> {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return emptySet()
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { AudioRoutingPolicy.matchesHearingAidOutput(it.type, it.address, knownAddrs) }
            .mapNotNull { it.address.trim().uppercase().takeIf { addr -> addr.isNotEmpty() } }
            .toSet()
    }

    private fun readAudioServiceDisabled(
        svc: ShizukuAudioService,
        channel: RoutingChannel,
        matchAddresses: Set<String>,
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
        if (strategies.isEmpty()) return@runCatching null
        strategies.any { stratId ->
            val nonDefaults = svc.getNonDefault(stratId).mapNotNull { ada ->
                val t = svc.deviceTypeOf(ada) ?: return@mapNotNull null
                t to svc.deviceAddressOf(ada)
            }
            val preferredTypes = svc.getPreferred(stratId).mapNotNull { svc.deviceTypeOf(it) }.toSet()
            when (channel) {
                RoutingChannel.MEDIA -> AudioRoutingPolicy.inferMediaDisabledFromAudioService(
                    nonDefaults,
                    preferredTypes,
                    matchAddresses,
                )
                RoutingChannel.CALLS -> AudioRoutingPolicy.inferCallsDisabledFromAudioService(
                    nonDefaults,
                    preferredTypes,
                    matchAddresses,
                )
            }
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
        matchedAidInfos.firstOrNull()?.let(::cacheAidDeviceMetadata)
        val connectedTargets = matchedAidInfos.map { info ->
            AudioRoutingPolicy.AidRoutingTarget(info.type, info.address.orEmpty())
        }
        val targetDevices = AudioRoutingPolicy.buildTargetAidDevices(connectedTargets, knownAddrs)

        return when (channel) {
            RoutingChannel.MEDIA -> applyMediaRouting(svc, matchedAidInfos, targetDevices, knownAddrs, enabled)
            RoutingChannel.CALLS -> applyCallRouting(svc, outputs, matchedAidInfos, targetDevices, knownAddrs, enabled)
        }
    }

    /**
     * Removes both canonical 3-arg non-default entries AND any legacy 1-arg `AudioDeviceInfo`
     * entries (including cloned peer-ear entries) so AOSP's `AudioDeviceInventory` `.equals()`
     * check clears every hearing aid device cleanly.
     */
    private fun removeAllAidNonDefaults(
        svc: ShizukuAudioService,
        strategyId: Int,
        matchedAidInfos: List<AudioDeviceInfo>,
        targetDevices: List<AudioRoutingPolicy.AidRoutingTarget>,
        knownAddrs: Set<String>,
    ) {
        val existing = runCatching { svc.getNonDefault(strategyId) }.getOrDefault(emptyList())
        for (dev in existing) {
            val t = svc.deviceTypeOf(dev) ?: continue
            val a = svc.deviceAddressOf(dev)
            if (AudioRoutingPolicy.matchesHearingAidOutput(t, a, knownAddrs)) {
                runCatching { svc.removeNonDefault(strategyId, dev) }
            }
        }

        // Canonical 3-arg entries for every target device + both LE Audio & ASHA across all known ears.
        val canonicalTargets = linkedSetOf<AudioRoutingPolicy.AidRoutingTarget>()
        canonicalTargets += targetDevices
        for (addr in knownAddrs) {
            val norm = addr.trim().uppercase()
            if (norm.isNotEmpty() && !AudioRoutingPolicy.isAnonymizedAddress(norm)) {
                canonicalTargets += AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_BLE_HEADSET, norm)
                canonicalTargets += AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_HEARING_AID, norm)
            }
        }
        for (target in canonicalTargets) {
            val canonical = svc.attributesFor(output = true, type = target.type, address = target.address)
            if (canonical != null) {
                runCatching { svc.removeNonDefault(strategyId, canonical) }
            }
        }

        // Legacy 1-arg AudioDeviceAttributes(info) entries + peer-address 6-arg clones for ghost purge.
        for (info in matchedAidInfos) {
            svc.attributesFromInfo(info)?.let { ada ->
                runCatching { svc.removeNonDefault(strategyId, ada) }
            }
            val infoAddr = info.address.trim().uppercase()
            for (addr in knownAddrs) {
                val peer = addr.trim().uppercase()
                if (peer.isEmpty() || peer == infoAddr || AudioRoutingPolicy.isAnonymizedAddress(peer)) continue
                svc.attributesClonedForAddress(info, peer)?.let { cloned ->
                    runCatching { svc.removeNonDefault(strategyId, cloned) }
                }
            }
        }
        // If LE Audio was inactive during enable, also purge using cached AudioDeviceInfo metadata
        // so SystemUI 1-arg entries are removed even before AudioDeviceInfo re-appears.
        if (matchedAidInfos.isEmpty()) {
            val meta = cachedAidMeta
            if (meta != null) {
                for (addr in knownAddrs) {
                    val norm = addr.trim().uppercase()
                    if (norm.isEmpty() || AudioRoutingPolicy.isAnonymizedAddress(norm)) continue
                    svc.attributesClonedFromCached(
                        type = meta.type,
                        address = norm,
                        productName = meta.productName,
                        profiles = meta.profiles,
                        descriptors = meta.descriptors,
                    )?.let { cloned ->
                        runCatching { svc.removeNonDefault(strategyId, cloned) }
                    }
                }
            }
        }
    }

    private fun applyMediaRouting(
        svc: ShizukuAudioService,
        matchedAidInfos: List<AudioDeviceInfo>,
        targetDevices: List<AudioRoutingPolicy.AidRoutingTarget>,
        knownAddrs: Set<String>,
        enabled: Boolean,
    ): Boolean {
        val strategies = svc.resolveStrategies(
            AudioRoutingPolicy.MEDIA_USAGES,
            AudioRoutingPolicy.FALLBACK_MEDIA_STRATEGY_IDS,
        )
        // Always use canonical 3-arg AudioDeviceAttributes(ROLE_OUTPUT, type, addr) so
        // AudioDeviceInventory.saveRemoveDeviceAsNonDefault matches cleanly on later removal.
        val canonicalAttrs = targetDevices.mapNotNull { t ->
            svc.attributesFor(output = true, type = t.type, address = t.address)
        }
        var anyApplied = false
        for (stratId in strategies) {
            // Always clear preferred overrides first so car/headphones/default routing stays clean.
            runCatching { svc.removePreferred(stratId) }
            if (enabled) {
                removeAllAidNonDefaults(svc, stratId, matchedAidInfos, targetDevices, knownAddrs)
                anyApplied = true
            } else {
                var strategyApplied = false
                for (dev in canonicalAttrs) {
                    if (runCatching { svc.setNonDefault(stratId, dev) }.getOrDefault(false)) {
                        strategyApplied = true
                    }
                }
                if (!strategyApplied && canonicalAttrs.isNotEmpty()) {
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
        matchedAidInfos: List<AudioDeviceInfo>,
        targetDevices: List<AudioRoutingPolicy.AidRoutingTarget>,
        knownAddrs: Set<String>,
        enabled: Boolean,
    ): Boolean {
        val strategies = svc.resolveStrategies(
            AudioRoutingPolicy.CALL_USAGES,
            AudioRoutingPolicy.FALLBACK_CALL_STRATEGY_IDS,
        )
        val canonicalAttrs = targetDevices.mapNotNull { t ->
            svc.attributesFor(output = true, type = t.type, address = t.address)
        }
        var anyApplied = false
        if (enabled) {
            for (stratId in strategies) {
                runCatching { svc.removePreferred(stratId) }
                removeAllAidNonDefaults(svc, stratId, matchedAidInfos, targetDevices, knownAddrs)
                anyApplied = true
            }
            runCatching { svc.clearPreferredCapturePreset(MediaRecorder.AudioSource.VOICE_COMMUNICATION) }
        } else {
            val fallbackType = AudioRoutingPolicy.chooseCallFallbackOutputType(outputs.map { it.type }.toSet())
            val phoneOut = svc.attributesFor(output = true, type = fallbackType)
            val phoneMic = svc.attributesFor(output = false, type = AudioRoutingPolicy.TYPE_BUILTIN_MIC)
            val hasBtSuppression = btActiveBridge?.isReady == true
            val hasOtherBt = outputs.any {
                AudioRoutingPolicy.isOtherBluetoothAudioOutput(it.type, it.address, knownAddrs)
            }
            for (stratId in strategies) {
                if (hasBtSuppression) {
                    // When Bluetooth LE Audio / ASHA active-device suppression is active, clear
                    // STRATEGY_PHONE preferred override so voice calls use earpiece, video calls
                    // use speaker, and Car Bluetooth HFP works natively.
                    runCatching { svc.removePreferred(stratId) }
                } else if (phoneOut != null &&
                    runCatching { svc.setPreferred(stratId, listOf(phoneOut)) }.getOrDefault(false)
                ) {
                    // Fallback on builds without LE Audio / ASHA profile proxy
                    anyApplied = true
                }
                // AudioPolicyManager uses non-default for VoIP / WebRTC communication streams (both CSIP ears)
                for (dev in canonicalAttrs) {
                    if (runCatching { svc.setNonDefault(stratId, dev) }.getOrDefault(false)) {
                        anyApplied = true
                    }
                }
            }
            if (phoneMic != null && !hasOtherBt) {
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

    fun isCallOrMediaActive(context: Context): Boolean {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am != null) {
            if (am.mode != AudioManager.MODE_NORMAL) return true
            if (am.isMusicActive) return true
        }
        if (telecomService?.isInCallOrRinging() == true) return true
        return false
    }

    @SuppressLint("MissingPermission")
    fun isDeviceConnectedInBluetooth(context: Context, address: String): Boolean {
        val ctx = context.applicationContext
        if (btActiveBridge?.isConnected(address) == true) return true
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val bm = ctx.getSystemService(BluetoothManager::class.java) ?: return false
        return runCatching {
            bm.getConnectedDevices(BluetoothProfile.GATT)
                .any { it.address.equals(address, ignoreCase = true) }
        }.getOrDefault(false)
    }

    /**
     * Cleanly bounces all enabled Bluetooth profiles (LE Audio, HAP, VCS, CSIS, BASS, Battery) for
     * ONLY the specified hearing aid [devices] via Shizuku (`UID 2000`, `BLUETOOTH_PRIVILEGED`),
     * forcing Android to tear down a wedged/half-encrypted ACL link and re-establish a fresh
     * encrypted connection without toggling global Bluetooth or touching other devices.
     *
     * When [automatic] is `true`, call/media activity is rechecked after acquiring [opMutex]
     * immediately before disconnecting. Once disconnection succeeds, the wait + reconnect step runs
     * under [NonCancellable] so cancellation cannot leave the hearing aids disconnected.
     */
    @SuppressLint("MissingPermission")
    suspend fun resetHearingAidBluetoothLink(
        context: Context,
        devices: List<BluetoothDevice>,
        automatic: Boolean = false,
    ): BluetoothLinkResetResult = withContext(Dispatchers.IO) {
        if (devices.isEmpty()) return@withContext BluetoothLinkResetResult(disconnected = false, reconnected = false)
        val ctx = context.applicationContext
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            return@withContext BluetoothLinkResetResult(disconnected = false, reconnected = false)
        }
        opMutex.withLock {
            if (automatic && isCallOrMediaActive(ctx)) {
                return@withLock BluetoothLinkResetResult(disconnected = false, reconnected = false)
            }
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return@withLock BluetoothLinkResetResult(disconnected = false, reconnected = false)
            val btService = wrapAdapterServiceWithShizuku(adapter)
                ?: return@withLock BluetoothLinkResetResult(disconnected = false, reconnected = false)
            val attr = AttributionSource.Builder(2000)
                .setPackageName("com.android.shell")
                .build()

            val disconnectedDevices = mutableListOf<BluetoothDevice>()
            for (dev in devices) {
                val rc = invokeAdapterProfileAction(btService, "disconnectAllEnabledProfiles", dev, attr)
                Log.i(TAG, "Shizuku disconnectAllEnabledProfiles(${dev.address.takeLast(5)}) -> $rc")
                if (rc == 0) disconnectedDevices += dev
            }
            if (disconnectedDevices.isEmpty()) {
                return@withLock BluetoothLinkResetResult(disconnected = false, reconnected = false)
            }

            // Once any profile disconnect was accepted, guarantee reconnection even if the caller
            // coroutine is cancelled during the settle delay.
            val reconnectedAny = withContext(NonCancellable) {
                delay(2_500L)
                var anyOk = false
                for (dev in disconnectedDevices) {
                    val rc = invokeAdapterProfileAction(btService, "connectAllEnabledProfiles", dev, attr)
                    Log.i(TAG, "Shizuku connectAllEnabledProfiles(${dev.address.takeLast(5)}) -> $rc")
                    if (rc == 0) anyOk = true
                }
                anyOk
            }
            BluetoothLinkResetResult(disconnected = true, reconnected = reconnectedAny)
        }
    }

    private fun wrapAdapterServiceWithShizuku(adapter: BluetoothAdapter): Any? = runCatching {
        val rawService = runCatching {
            val m = BluetoothDevice::class.java.getDeclaredMethod("getService")
            m.isAccessible = true
            m.invoke(null)
        }.getOrNull() ?: runCatching {
            val m = adapter.javaClass.getDeclaredMethod("getBluetoothService")
            m.isAccessible = true
            m.invoke(adapter)
        }.getOrNull() ?: runCatching {
            val f = adapter.javaClass.getDeclaredField("mService")
            f.isAccessible = true
            f.get(adapter)
        }.getOrNull() ?: return@runCatching null

        val asBinder = rawService.javaClass.getMethod("asBinder").invoke(rawService) as? IBinder
            ?: return@runCatching null
        val wrapped = ShizukuBinderWrapper(asBinder)
        val stub = Class.forName("android.bluetooth.IBluetooth\$Stub")
        stub.getMethod("asInterface", IBinder::class.java).invoke(null, wrapped)
    }.onFailure {
        Log.w(TAG, "Shizuku IBluetooth wrap failed: ${it.cause?.message ?: it.message}")
    }.getOrNull()

    private fun invokeAdapterProfileAction(
        btService: Any,
        methodName: String,
        device: BluetoothDevice,
        attr: AttributionSource,
    ): Int = runCatching {
        val methods = btService.javaClass.methods.filter { it.name == methodName }
        // Android 13–15 Bluetooth APEX: oneway void(BluetoothDevice, AttributionSource, SynchronousResultReceiver)
        val m3 = methods.firstOrNull {
            it.parameterCount == 3 &&
                it.parameterTypes[0] == BluetoothDevice::class.java &&
                it.parameterTypes[1] == AttributionSource::class.java &&
                it.parameterTypes[2].simpleName == "SynchronousResultReceiver"
        }
        if (m3 != null) {
            val recvClass = m3.parameterTypes[2]
            val recv = recvClass.getMethod("get").invoke(null) ?: return@runCatching -1
            m3.invoke(btService, device, attr, recv)
            val result = recvClass.getMethod("awaitResultNoInterrupt", java.time.Duration::class.java)
                .invoke(recv, java.time.Duration.ofSeconds(5))
            val value = result?.javaClass?.getMethod("getValue", Any::class.java)?.invoke(result, -1)
            return@runCatching (value as? Number)?.toInt() ?: -1
        }
        // Android 16–17 Bluetooth APEX: int(BluetoothDevice, AttributionSource)
        val m2 = methods.firstOrNull {
            it.parameterCount == 2 &&
                it.parameterTypes[0] == BluetoothDevice::class.java &&
                it.parameterTypes[1] == AttributionSource::class.java
        }
        if (m2 != null) {
            return@runCatching (m2.invoke(btService, device, attr) as? Int) ?: -1
        }
        val m1 = methods.firstOrNull {
            it.parameterCount == 1 && it.parameterTypes[0] == BluetoothDevice::class.java
        }
        if (m1 != null) {
            return@runCatching (m1.invoke(btService, device) as? Int) ?: -1
        }
        -1
    }.onFailure {
        Log.w(TAG, "Shizuku $methodName(${device.address.takeLast(5)}) failed: ${it.cause?.message ?: it.message}")
    }.getOrDefault(-1)

    private fun handleIpcError(ctx: Context, err: Throwable) {
        val root = err.cause ?: err
        if (root is SecurityException || shizukuClient?.pingBinder() != true) {
            synchronized(lock) {
                audioService = null
                telecomService = null
            }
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
