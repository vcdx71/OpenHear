package com.openhear.app.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.openhear.protocol.Auracast
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ScannedBroadcast(
    val key: String,
    val broadcastId: Int,
    val address: String,
    val addressType: Int,
    val advertisingSid: Int?,
    val periodicInterval: Int?,
    val rssi: Int,
    val primaryPhy: Int,
    val secondaryPhy: Int,
    val announcement: Auracast.ParsedAnnouncement,
    val lastSeenMs: Long,
    val isDemo: Boolean = false,
) {
    val broadcastIdHex: String get() = Auracast.formatBroadcastId(broadcastId)
    val displayName: String get() = announcement.displayName
    val encrypted: Boolean get() = announcement.encrypted
    val phyLabel: String
        get() = when (secondaryPhy) {
            BluetoothDevice.PHY_LE_2M -> "LE 2M"
            BluetoothDevice.PHY_LE_CODED -> "LE Coded"
            else -> when (primaryPhy) {
                BluetoothDevice.PHY_LE_CODED -> "LE Coded"
                else -> "LE 1M"
            }
        }

    fun toUri(broadcastCode: String? = null): String = Auracast.buildBroadcastUri(
        broadcastId = broadcastId,
        address = address,
        addressType = addressType,
        broadcastName = announcement.broadcastName ?: announcement.localName,
        advertisingSid = advertisingSid,
        broadcastCode = broadcastCode,
        qualityMask = announcement.uriQualityMask,
        paInterval = periodicInterval?.takeIf { it in 6..0xFFFF },
        rawPublicMetadata = announcement.rawPublicMetadata,
    )
}

/**
 * Pure public-API BLE Extended Advertising scanner for nearby Bluetooth SIG Auracast broadcasts
 * (`0x1852` Broadcast Audio Announcement & `0x1856` Public Broadcast Announcement).
 * Joining delegates to Android's native `BassClientService` via exported `BLUETOOTH:UUID:184F` URIs
 * or `android.settings.BLUETOOTH_AUDIO_STREAMS_SETTINGS` — no Shizuku or private APIs required.
 */
object AuracastScanner {

    const val ACTION_AUDIO_STREAMS_SETTINGS = "android.settings.BLUETOOTH_AUDIO_STREAMS_SETTINGS"
    const val ACTION_AUDIO_SHARING_SETTINGS = "com.android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS"
    private const val STALE_MS = 22_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val seen = ConcurrentHashMap<String, ScannedBroadcast>()
    private var scanner: BluetoothLeScanner? = null
    private var pruneJob: Job? = null

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _extendedSupported = MutableStateFlow(true)
    val extendedSupported: StateFlow<Boolean> = _extendedSupported

    private val _broadcasts = MutableStateFlow<List<ScannedBroadcast>>(emptyList())
    val broadcasts: StateFlow<List<ScannedBroadcast>> = _broadcasts

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach(::handleResult)
        }

        override fun onScanFailed(errorCode: Int) {
            _scanning.value = false
            _error.value = when (errorCode) {
                SCAN_FAILED_ALREADY_STARTED -> "BLE scan already active."
                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "Bluetooth scanner registration failed — toggle Bluetooth if this persists."
                SCAN_FAILED_FEATURE_UNSUPPORTED -> "BLE Extended Advertising scan unsupported on this hardware."
                SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "Scanning restarted too quickly — wait a few seconds."
                else -> "BLE scan error ($errorCode)."
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleResult(result: ScanResult) {
        val raw = result.scanRecord?.bytes ?: return
        val parsed = Auracast.parseAdvertisement(raw)
        val bid = parsed.broadcastId ?: return
        val addr = result.device?.address ?: return
        val addrType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            when (result.device.addressType) {
                BluetoothDevice.ADDRESS_TYPE_PUBLIC -> 0
                else -> 1
            }
        } else 1
        val sid = result.advertisingSid.takeIf { it != ScanResult.SID_NOT_PRESENT && it in 0..15 }
        val paInterval = result.periodicAdvertisingInterval
            .takeIf { it != ScanResult.PERIODIC_INTERVAL_NOT_PRESENT && it in 6..0xFFFF }
        val key = "${Auracast.formatBroadcastId(bid)}@$addr"
        val prev = seen[key]
        // Merge fields if a device splits 0x1852 / 0x1856 / 0x30 across aux packets
        val merged = if (prev != null) {
            parsed.copy(
                broadcastName = parsed.broadcastName ?: prev.announcement.broadcastName,
                localName = parsed.localName ?: prev.announcement.localName,
                publicBroadcastFeatures = parsed.publicBroadcastFeatures ?: prev.announcement.publicBroadcastFeatures,
                metadata = if (parsed.metadata == Auracast.LtvMetadata()) prev.announcement.metadata else parsed.metadata,
                rawPublicMetadata = parsed.rawPublicMetadata ?: prev.announcement.rawPublicMetadata,
            )
        } else parsed

        seen[key] = ScannedBroadcast(
            key = key,
            broadcastId = bid,
            address = addr,
            addressType = addrType,
            advertisingSid = sid ?: prev?.advertisingSid,
            periodicInterval = paInterval ?: prev?.periodicInterval,
            rssi = result.rssi,
            primaryPhy = result.primaryPhy,
            secondaryPhy = result.secondaryPhy,
            announcement = merged,
            lastSeenMs = System.currentTimeMillis(),
        )
        publish()
    }

    private fun publish() {
        val now = System.currentTimeMillis()
        seen.entries.removeIf { !it.value.isDemo && now - it.value.lastSeenMs > STALE_MS }
        _broadcasts.value = seen.values.sortedByDescending { it.rssi }
    }

    fun hasScanPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start(context: Context, demoMode: Boolean) {
        stop()
        _error.value = null
        seen.clear()
        if (demoMode) {
            val now = System.currentTimeMillis()
            demoSamples(now).forEach { seen[it.key] = it }
            _scanning.value = true
            _extendedSupported.value = true
            publish()
            return
        }
        if (!hasScanPermission(context)) {
            _error.value = "Bluetooth Scan permission required to discover nearby Auracast broadcasts."
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _error.value = "Turn on Bluetooth to scan for Auracast broadcasts."
            return
        }
        val ext = adapter.isLeExtendedAdvertisingSupported
        _extendedSupported.value = ext
        val leScanner = adapter.bluetoothLeScanner
        if (leScanner == null) {
            _error.value = "Bluetooth LE scanner unavailable."
            return
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setLegacy(!ext)
            .apply {
                if (ext) setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            }
            .build()
        runCatching {
            leScanner.startScan(null, settings, callback)
            scanner = leScanner
            _scanning.value = true
            pruneJob = scope.launch {
                while (isActive && _scanning.value) {
                    delay(4_000L)
                    publish()
                }
            }
        }.onFailure { t ->
            _scanning.value = false
            _error.value = t.message ?: "Failed to start BLE scan."
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        pruneJob?.cancel()
        pruneJob = null
        val s = scanner
        scanner = null
        if (s != null) {
            runCatching { s.stopScan(callback) }
        }
        _scanning.value = false
    }

    fun openSystemStreamsPicker(context: Context): Boolean =
        startExported(context, Intent(ACTION_AUDIO_STREAMS_SETTINGS)) ||
            startExported(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    fun openAudioSharing(context: Context): Boolean =
        startExported(context, Intent(ACTION_AUDIO_SHARING_SETTINGS)) ||
            startExported(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    fun launchBroadcastUri(context: Context, uri: String): Boolean =
        startExported(context, Intent(Intent.ACTION_VIEW, Uri.parse(uri)))

    private fun startExported(context: Context, intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            val resolved = context.packageManager.resolveActivity(intent, 0) ?: return false
            if (!resolved.activityInfo.exported) return false
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun demoSamples(now: Long): List<ScannedBroadcast> = listOf(
        ScannedBroadcast(
            key = "DEMO:A1B2C3",
            broadcastId = 0xA1B2C3,
            address = "D4:11:22:33:44:55",
            addressType = 1,
            advertisingSid = 1,
            periodicInterval = 0x0030,
            rssi = -54,
            primaryPhy = BluetoothDevice.PHY_LE_1M,
            secondaryPhy = BluetoothDevice.PHY_LE_2M,
            announcement = Auracast.ParsedAnnouncement(
                broadcastId = 0xA1B2C3,
                broadcastName = "Gate B12 Announcements",
                localName = null,
                publicBroadcastFeatures = 0x02, // open + SQ
                metadata = Auracast.LtvMetadata(
                    programInfo = "Boarding & Flight Status",
                    language = "eng",
                    streamingContextMask = 0x0040, // Live
                ),
            ),
            lastSeenMs = now,
            isDemo = true,
        ),
        ScannedBroadcast(
            key = "DEMO:44EF10",
            broadcastId = 0x44EF10,
            address = "E2:AA:BB:CC:DD:04",
            addressType = 1,
            advertisingSid = 2,
            periodicInterval = 0x0028,
            rssi = -67,
            primaryPhy = BluetoothDevice.PHY_LE_1M,
            secondaryPhy = BluetoothDevice.PHY_LE_2M,
            announcement = Auracast.ParsedAnnouncement(
                broadcastId = 0x44EF10,
                broadcastName = "Gym TV 4",
                localName = null,
                publicBroadcastFeatures = 0x05, // encrypted + HQ
                metadata = Auracast.LtvMetadata(
                    programInfo = "Live Sports HD",
                    language = "eng",
                    streamingContextMask = 0x0004, // Media
                ),
            ),
            lastSeenMs = now,
            isDemo = true,
        ),
        ScannedBroadcast(
            key = "DEMO:90C412",
            broadcastId = 0x90C412,
            address = "F0:99:88:77:66:11",
            addressType = 0,
            advertisingSid = 0,
            periodicInterval = 0x0030,
            rssi = -76,
            primaryPhy = BluetoothDevice.PHY_LE_1M,
            secondaryPhy = BluetoothDevice.PHY_LE_2M,
            announcement = Auracast.ParsedAnnouncement(
                broadcastId = 0x90C412,
                broadcastName = "Main Auditorium",
                localName = null,
                publicBroadcastFeatures = 0x06, // open + SQ + HQ
                metadata = Auracast.LtvMetadata(
                    programInfo = "Assistive Listening — English",
                    language = "eng",
                    streamingContextMask = 0x0040,
                ),
            ),
            lastSeenMs = now,
            isDemo = true,
        ),
    )
}
