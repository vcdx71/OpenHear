package com.openhear.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import com.openhear.app.service.OpenHearService
import com.openhear.protocol.Frames
import com.openhear.protocol.Gn
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class ScanHit(
    val address: String,
    val name: String?,
    val rssi: Int?,
    val osBonded: Boolean,
    val gnBonded: Boolean,
)

enum class PairStep {
    IDLE,
    SCANNING,
    OS_BONDING,
    CONNECTING,
    FIRST_AUTH,
    WAIT_FOR_RESTART,
    WAIT_RECONNECT,
    FINALIZING,
    DONE,
    FAILED,
}

data class PairState(
    val step: PairStep = PairStep.IDLE,
    val address: String? = null,
    val message: String = "",
    val protocolInfo: String? = null,
)

/**
 * Process-wide GN boot-bonding manager so navigating between screens mid-reboot
 * does not interrupt pairing.
 */
@SuppressLint("MissingPermission")
class PairingManager private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var scanner: BluetoothLeScanner? = null

    val scanHits = MutableStateFlow<List<ScanHit>>(emptyList())
    val state = MutableStateFlow(PairState())

    private val adapter
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun bondedCandidates(): List<ScanHit> {
        val store = BondStore(context)
        val known = store.knownAddresses()
        val bonded = runCatching { adapter?.bondedDevices }.getOrNull().orEmpty()
        return bonded
            .filter { AidFilter.isCandidate(it, known) }
            .map { dev ->
                ScanHit(
                    address = dev.address,
                    name = runCatching { dev.name }.getOrNull() ?: "Hearing Aid",
                    rssi = null,
                    osBonded = true,
                    gnBonded = dev.address.uppercase() in known,
                )
            }
            .sortedBy { it.address }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val rec = result.scanRecord
            val name = rec?.deviceName ?: runCatching { result.device.name }.getOrNull()
            val isGn = rec?.serviceUuids?.any { it.uuid == Gn.SERVICE || it.uuid == Gn.OTC_SERVICE || it.uuid == Gn.HAP_SERVICE } == true
            if (!isGn && !AidFilter.nameLooksLikeAid(name)) return
            val known = BondStore(context).knownAddresses()
            val hit = ScanHit(
                address = result.device.address,
                name = name ?: "GN Hearing Aid",
                rssi = result.rssi,
                osBonded = result.device.bondState == BluetoothDevice.BOND_BONDED,
                gnBonded = result.device.address.uppercase() in known,
            )
            scanHits.value = (scanHits.value.filterNot { it.address == hit.address } + hit)
                .sortedByDescending { it.rssi ?: -120 }
        }
    }

    fun startScan() {
        val s = runCatching { adapter?.bluetoothLeScanner }.getOrNull() ?: run {
            state.value = PairState(PairStep.FAILED, message = "Bluetooth is turned off or scanner unavailable.")
            return
        }
        scanner = s
        scanHits.value = emptyList()
        state.value = PairState(PairStep.SCANNING, message = "Scanning for advertising hearing aids…")
        runCatching { s.startScan(scanCallback) }.onFailure {
            state.value = PairState(PairStep.FAILED, message = "BLE scan failed: ${it.message}")
        }
    }

    fun stopScan() {
        runCatching { scanner?.stopScan(scanCallback) }
        scanner = null
        if (state.value.step == PairStep.SCANNING) {
            state.value = PairState(PairStep.IDLE)
        }
    }

    fun pair(address: String) {
        stopScan()
        if (job?.isActive == true) return
        job = scope.launch { runPair(address) }
    }

    fun cancel() {
        job?.cancel()
        stopScan()
        state.value = PairState(PairStep.IDLE)
    }

    fun clearResult() {
        if (state.value.step == PairStep.DONE || state.value.step == PairStep.FAILED) {
            state.value = PairState(PairStep.IDLE)
        }
    }

    private suspend fun runPair(address: String) {
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
        if (device == null) {
            state.value = PairState(PairStep.FAILED, address, "Device $address not found.")
            return
        }
        val gatt = GattClient(context, device)
        try {
            if (device.bondState != BluetoothDevice.BOND_BONDED) {
                state.value = PairState(PairStep.OS_BONDING, address, "Pairing with Android Bluetooth… accept any system prompt.")
                device.createBond()
                val bonded = withTimeoutOrNull(45_000) {
                    while (device.bondState != BluetoothDevice.BOND_BONDED) delay(400)
                    true
                }
                if (bonded != true) {
                    state.value = PairState(PairStep.FAILED, address, "Android Bluetooth pairing timed out. Pair in system Settings first.")
                    return
                }
            }

            state.value = PairState(PairStep.CONNECTING, address, "Connecting over BLE GATT…")
            gatt.connect(timeoutMs = 20_000, autoConnect = false)
            if (!gatt.hasService(Gn.SERVICE)) {
                state.value = PairState(
                    PairStep.FAILED,
                    address,
                    "GN control service (0xFEFE) not found on this device. Services: ${
                        gatt.serviceUuids().joinToString { it.toString().substring(4, 8).uppercase() }
                    }",
                )
                return
            }

            val session = GnSession(gatt, scope)
            session.prepare()
            val info = session.info
            val protoDesc = info?.let { "GN v${it.protocolVersion}.${it.handleListVersion} · sec v${it.secVersion} · MIC=${it.mic}" }
            OpenHearService.addLog("pair $address: prepared ($protoDesc, bondMethod=${info?.bondMethod})")

            if (info != null && info.bondMethod != 1) {
                val reason = if (info.bondMethod == 2) {
                    "This aid requests a passcode bond (method 2), which is not supported."
                } else {
                    "This aid is in firmware-update mode (method ${info.bondMethod}). Restart it and retry."
                }
                state.value = PairState(PairStep.FAILED, address, reason, protoDesc)
                return
            }

            val secVersion = info?.secVersion ?: 2
            val mic = info?.mic ?: false

            state.value = PairState(PairStep.FIRST_AUTH, address, "Sending ECDH P-256 boot challenge…", protoDesc)
            val first = session.bootAuthFirst()
            session.close()
            if (first.sharedAppKey == null) {
                state.value = PairState(PairStep.FAILED, address, "Auth failed: ${Frames.authCodeDescription(first.code)}", protoDesc)
                return
            }
            if (first.code == 0) {
                finish(address, first.sharedAppKey, first.sharedIndex, mic, secVersion, protoDesc)
                return
            }
            if (first.code != 21) {
                state.value = PairState(PairStep.FAILED, address, Frames.authCodeDescription(first.code), protoDesc)
                return
            }

            var awaitReboot = true
            for (attempt in 1..5) {
                if (awaitReboot) {
                    state.value = PairState(
                        PairStep.WAIT_FOR_RESTART,
                        address,
                        "Place this hearing aid in its charger for ~3 seconds (or open/close battery door), then take it out to authorize OpenHear.",
                        protoDesc,
                    )
                    withTimeoutOrNull(180_000) { gatt.linkUp.first { !it } }
                }
                gatt.close()
                state.value = PairState(
                    PairStep.WAIT_RECONNECT,
                    address,
                    "Aid reboot detected — waiting for it to power back on and reconnect…",
                    protoDesc,
                )
                gatt.connect(timeoutMs = 120_000, autoConnect = true)
                val s2 = GnSession(gatt, scope)
                val fin = try {
                    s2.prepare()
                    state.value = PairState(
                        PairStep.FINALIZING,
                        address,
                        if (attempt > 1) "Finalizing trusted bond (attempt $attempt of 5)…" else "Finalizing trusted bond…",
                        protoDesc,
                    )
                    s2.bootAuthFinal(first.sharedAppKey)
                } catch (_: IOException) {
                    null
                } finally {
                    s2.close()
                }
                when (fin?.code) {
                    0 -> {
                        finish(address, first.sharedAppKey, fin.sharedIndex, mic, secVersion, protoDesc)
                        return
                    }
                    21 -> awaitReboot = true
                    3 -> {
                        state.value = PairState(PairStep.FAILED, address, Frames.authCodeDescription(3), protoDesc)
                        return
                    }
                    else -> awaitReboot = false
                }
                gatt.close()
                delay(1_000L shl minOf(attempt, 4))
            }
            state.value = PairState(PairStep.FAILED, address, "Aid did not accept final auth after 5 attempts. Make sure Smart 3D is force-stopped and retry.", protoDesc)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            state.value = PairState(PairStep.FAILED, address, t.message ?: t.javaClass.simpleName)
        } finally {
            gatt.close()
        }
    }

    private fun finish(
        address: String,
        sharedKey: ByteArray,
        index: Int,
        mic: Boolean,
        secVersion: Int,
        protoDesc: String?,
    ) {
        BondStore(context).save(address, StoredBond(sharedKey, index, mic, secVersion))
        OpenHearService.addLog("pair $address: trusted bond sealed in Keystore (slot $index)")
        OpenHearService.bondsChanged.tryEmit(address)
        OpenHearService.start(context)
        state.value = PairState(PairStep.DONE, address, "Trusted bond complete! Connecting now…", protoDesc)
    }

    companion object {
        @Volatile private var instance: PairingManager? = null
        fun get(context: Context): PairingManager = instance ?: synchronized(this) {
            instance ?: PairingManager(context.applicationContext).also { instance = it }
        }
    }
}
