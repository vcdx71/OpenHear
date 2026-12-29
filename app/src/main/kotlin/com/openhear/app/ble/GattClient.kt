package com.openhear.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import com.openhear.protocol.Gn
import java.io.IOException
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Pure-JVM BLE GATT safety policy.
 *
 * Android's Bluetooth APEX (`GattUtil.LE_AUDIO_SERVICE_UUIDS`) restricts all LE Audio GATT
 * services (including BASS `0x184F`) to `BLUETOOTH_PRIVILEGED`. On modern Android builds
 * (`targetSdk >= 33`), calling `BluetoothGatt.readCharacteristic()` / `writeCharacteristic()` /
 * `writeDescriptor()` on any characteristic inside these services throws `SecurityException`
 * *after* `BluetoothGatt` has already set `mDeviceBusy = true`, and `BluetoothGatt` only resets
 * `mDeviceBusy` inside `catch (RemoteException)` — permanently wedging every subsequent GATT read
 * or write on that `BluetoothGatt` instance.
 */
object GattPolicy {
    val RESTRICTED_LE_AUDIO_SERVICES: Set<UUID> = setOf(
        UUID.fromString("00001843-0000-1000-8000-00805f9b34fb"), // AICS
        UUID.fromString("00001844-0000-1000-8000-00805f9b34fb"), // VCS
        UUID.fromString("00001845-0000-1000-8000-00805f9b34fb"), // VOCS
        UUID.fromString("00001846-0000-1000-8000-00805f9b34fb"), // CSIS
        UUID.fromString("0000184e-0000-1000-8000-00805f9b34fb"), // ASCS
        UUID.fromString("0000184f-0000-1000-8000-00805f9b34fb"), // BASS
        UUID.fromString("00001850-0000-1000-8000-00805f9b34fb"), // PACS
        UUID.fromString("00001854-0000-1000-8000-00805f9b34fb"), // HAP
    )

    const val ERROR_GATT_WRITE_REQUEST_BUSY = 201
    const val MAX_CONSECUTIVE_BUSY_REJECTIONS = 2

    const val GATT_INSUFFICIENT_AUTHENTICATION = 5
    const val GATT_INSUFFICIENT_ENCRYPTION = 15
    const val GATT_AUTH_FAIL = 137

    const val STALLED_LINK_FAILURE_THRESHOLD = 2
    const val AUTO_BT_RESET_FAILURE_THRESHOLD = 3
    const val AUTO_BT_RESET_COOLDOWN_MS = 10 * 60_000L

    fun isRestrictedService(serviceUuid: UUID?): Boolean =
        serviceUuid != null && serviceUuid in RESTRICTED_LE_AUDIO_SERVICES

    fun isBusyWriteStatus(statusCode: Int): Boolean =
        statusCode == ERROR_GATT_WRITE_REQUEST_BUSY

    fun shouldResetWedgedGatt(consecutiveBusyRejections: Int): Boolean =
        consecutiveBusyRejections >= MAX_CONSECUTIVE_BUSY_REJECTIONS

    fun isLinkEncryptionFailure(statusCode: Int): Boolean =
        statusCode == GATT_INSUFFICIENT_AUTHENTICATION ||
            statusCode == GATT_INSUFFICIENT_ENCRYPTION ||
            statusCode == GATT_AUTH_FAIL

    fun shouldFlagStalledLink(consecutiveStallFailures: Int): Boolean =
        consecutiveStallFailures >= STALLED_LINK_FAILURE_THRESHOLD

    fun shouldAutoResetBluetoothLink(
        consecutiveStallFailures: Int,
        nowMs: Long,
        lastResetMs: Long,
        isCallOrMediaActive: Boolean,
        isSystemConnected: Boolean,
        hasShizuku: Boolean,
    ): Boolean = hasShizuku &&
        isSystemConnected &&
        !isCallOrMediaActive &&
        consecutiveStallFailures >= AUTO_BT_RESET_FAILURE_THRESHOLD &&
        (lastResetMs <= 0L || nowMs - lastResetMs >= AUTO_BT_RESET_COOLDOWN_MS)
}

/** Structured GATT status error preserving the Android ATT/GATT status code. */
class GattStatusException(
    val status: Int,
    val uuid: UUID,
    message: String,
) : IOException(message)

/**
 * Serialized BluetoothGatt wrapper holding at most one live connection per aid.
 * Stale closed GATT instances have their late callbacks ignored, restricted LE Audio services are
 * never queried over unprivileged GATT, and a wedged `BluetoothGatt.mDeviceBusy` lock triggers an
 * immediate clean disconnect so the supervisor reconnects with a fresh GATT client.
 */
@SuppressLint("MissingPermission")
class GattClient(context: Context, val device: BluetoothDevice) {

    private class BusyRejectionException(message: String) : IOException(message)

    private val appContext = context.applicationContext
    @Volatile private var gatt: BluetoothGatt? = null
    private val stale: MutableSet<BluetoothGatt> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    private val mutex = Mutex()
    private var consecutiveBusyRejections = 0

    private var connectDeferred: CompletableDeferred<Int>? = null
    private var servicesDeferred: CompletableDeferred<Int>? = null
    private var mtuDeferred: CompletableDeferred<Int>? = null
    private var readDeferred: CompletableDeferred<Pair<Int, ByteArray?>>? = null
    private var writeDeferred: CompletableDeferred<Int>? = null
    private var cccdDeferred: CompletableDeferred<Int>? = null
    private var rssiDeferred: CompletableDeferred<Int>? = null

    private val _linkUp = MutableStateFlow(false)
    val linkUp: StateFlow<Boolean> = _linkUp

    @Volatile var lastDisconnectStatus: Int = 0
        private set

    @Volatile var wedgedBusy: Boolean = false
        private set

    private val _notifications = MutableSharedFlow<Pair<UUID, ByteArray>>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val notifications: SharedFlow<Pair<UUID, ByteArray>> = _notifications

    private fun failPending(reason: String) {
        val e = IOException(reason)
        listOf(servicesDeferred, mtuDeferred, readDeferred, writeDeferred, cccdDeferred, rssiDeferred)
            .forEach { it?.completeExceptionally(e) }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g in stale) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                _linkUp.value = true
                connectDeferred?.complete(0)
            } else {
                lastDisconnectStatus = status
                _linkUp.value = false
                connectDeferred?.complete(if (status == 0) -1 else status)
                failPending("link lost (status $status)")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !in stale) servicesDeferred?.complete(status)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !in stale) mtuDeferred?.complete(mtu)
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            if (g !in stale) readDeferred?.complete(status to value)
        }

        @Deprecated("Android 12 compatibility")
        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            if (g !in stale) readDeferred?.complete(status to ch.value)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            if (g !in stale) writeDeferred?.complete(status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (g !in stale) cccdDeferred?.complete(status)
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (g !in stale) rssiDeferred?.complete(rssi)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (g !in stale) _notifications.tryEmit(ch.uuid to value)
        }

        @Deprecated("Android 12 compatibility")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (g !in stale) ch.value?.let { _notifications.tryEmit(ch.uuid to it.copyOf()) }
        }
    }

    suspend fun connect(
        timeoutMs: Long? = 25_000,
        autoConnect: Boolean = true,
        settleMs: Long = 1_500L,
    ) {
        close()
        lastDisconnectStatus = 0
        wedgedBusy = false
        consecutiveBusyRejections = 0
        val d = CompletableDeferred<Int>()
        connectDeferred = d
        gatt = device.connectGatt(appContext, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("connectGatt returned null")
        val status = if (timeoutMs == null) d.await() else withTimeout(timeoutMs) { d.await() }
        if (status != 0) throw IOException("connect failed ($status)")
        if (settleMs > 0L) {
            delay(settleMs)
            if (!_linkUp.value) throw IOException("link lost during settle")
        }
        try {
            val m = CompletableDeferred<Int>()
            mtuDeferred = m
            gatt?.requestMtu(247)
            withTimeout(3_000) { m.await() }
        } catch (_: TimeoutCancellationException) {
            // Best-effort MTU negotiation
        }
        val s = CompletableDeferred<Int>()
        servicesDeferred = s
        if (gatt?.discoverServices() != true) throw IOException("discoverServices failed")
        val st = withTimeout(20_000) { s.await() }
        if (st != 0) throw IOException("service discovery failed ($st)")
    }

    private fun requireGatt(): BluetoothGatt =
        gatt?.takeIf { _linkUp.value } ?: throw IOException("not connected")

    fun isLinkAlive(): Boolean = gatt != null && _linkUp.value && !wedgedBusy

    /** Best-effort Android hidden `BluetoothGatt.refresh()` to flush a stale GATT DB cache. */
    fun refreshCache(): Boolean {
        val g = gatt ?: return false
        return runCatching {
            val m = g.javaClass.getMethod("refresh")
            (m.invoke(g) as? Boolean) == true
        }.getOrDefault(false)
    }

    private fun checkNotRestricted(ch: BluetoothGattCharacteristic) {
        val svcUuid = ch.service?.uuid
        if (GattPolicy.isRestrictedService(svcUuid)) {
            throw IOException("GATT service $svcUuid is restricted by Android Bluetooth")
        }
    }

    private fun resetWedgedGatt(reason: String, cause: Throwable? = null): Nothing {
        lastDisconnectStatus = 0
        wedgedBusy = true
        close()
        throw IOException(reason, cause)
    }

    private fun recordBusyRejection(op: String): Nothing {
        consecutiveBusyRejections++
        if (GattPolicy.shouldResetWedgedGatt(consecutiveBusyRejections)) {
            resetWedgedGatt("$op rejected: BluetoothGatt busy lock wedged — resetting link")
        }
        throw IOException("$op rejected (busy)")
    }

    fun hasService(uuid: UUID): Boolean = gatt?.getService(uuid) != null

    fun serviceUuids(): List<UUID> = gatt?.services?.map { it.uuid }.orEmpty()

    fun characteristic(uuid: UUID): BluetoothGattCharacteristic? =
        gatt?.services?.firstNotNullOfOrNull { it.getCharacteristic(uuid) }

    suspend fun read(uuid: UUID, timeoutMs: Long = 6_000): ByteArray = mutex.withLock {
        val g = requireGatt()
        val ch = characteristic(uuid) ?: throw IOException("missing characteristic $uuid")
        checkNotRestricted(ch)
        if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_READ) == 0) {
            throw IOException("characteristic $uuid is not readable")
        }
        for (attempt in 0..1) {
            val d = CompletableDeferred<Pair<Int, ByteArray?>>()
            readDeferred = d
            val started = try {
                requireGatt().readCharacteristic(ch)
            } catch (e: SecurityException) {
                if (readDeferred === d) readDeferred = null
                resetWedgedGatt("read $uuid blocked by Android GATT permission — resetting link", e)
            }
            if (!started) {
                if (readDeferred === d) readDeferred = null
                if (!_linkUp.value) throw IOException("not connected")
                if (attempt == 0) {
                    consecutiveBusyRejections++
                    if (GattPolicy.shouldResetWedgedGatt(consecutiveBusyRejections)) {
                        resetWedgedGatt("read $uuid rejected: BluetoothGatt busy lock wedged — resetting link")
                    }
                    delay(200L)
                    continue
                }
                recordBusyRejection("read $uuid")
            }
            val (status, value) = try {
                withTimeout(timeoutMs) { d.await() }
            } catch (e: TimeoutCancellationException) {
                // Android's BluetoothGatt keeps mDeviceBusy=true when a read never receives a
                // callback; prime the counter so the next busy rejection resets immediately.
                consecutiveBusyRejections = maxOf(consecutiveBusyRejections, 1)
                throw e
            } finally {
                if (readDeferred === d) readDeferred = null
            }
            consecutiveBusyRejections = 0
            if (status != 0) throw GattStatusException(status, uuid, "read status $status on $uuid")
            return@withLock value ?: throw IOException("empty read on $uuid")
        }
        throw IOException("read rejected on $uuid")
    }

    /** Reads every readable characteristic matching [charUuid] inside a non-restricted [serviceUuid]. */
    suspend fun readAllInService(serviceUuid: UUID, charUuid: UUID, timeoutMs: Long = 3_000): List<ByteArray> =
        mutex.withLock {
            if (GattPolicy.isRestrictedService(serviceUuid)) return@withLock emptyList()
            val g = requireGatt()
            val svc = g.getService(serviceUuid) ?: return@withLock emptyList()
            val chars = svc.characteristics.orEmpty().filter {
                it.uuid == charUuid && (it.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0
            }
            val out = ArrayList<ByteArray>(chars.size)
            for (ch in chars) {
                val d = CompletableDeferred<Pair<Int, ByteArray?>>()
                readDeferred = d
                val started = try {
                    g.readCharacteristic(ch)
                } catch (e: SecurityException) {
                    if (readDeferred === d) readDeferred = null
                    resetWedgedGatt("read $charUuid blocked by Android GATT permission — resetting link", e)
                }
                if (!started) {
                    if (readDeferred === d) readDeferred = null
                    if (!_linkUp.value) break
                    continue
                }
                val result = try {
                    runCatching { withTimeout(timeoutMs) { d.await() } }.getOrNull()
                } finally {
                    if (readDeferred === d) readDeferred = null
                }
                if (result != null) {
                    consecutiveBusyRejections = 0
                    val (status, value) = result
                    if (status == 0 && value != null) out += value
                }
            }
            out
        }

    /** Retries the exact same ciphertext bytes on transient ATT busy status (never on timeout). */
    suspend fun write(
        uuid: UUID,
        data: ByteArray,
        response: Boolean = true,
        timeoutMs: Long = 6_000,
        attempts: Int = 1,
    ) = mutex.withLock {
        var last: Exception? = null
        var nonBusyAttempts = 0
        val maxNonBusy = maxOf(attempts, 1)
        while (nonBusyAttempts < maxNonBusy) {
            val d = CompletableDeferred<Int>()
            try {
                val g = requireGatt()
                val ch = characteristic(uuid) ?: throw IOException("missing characteristic $uuid")
                checkNotRestricted(ch)
                val type = if (response) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                if (response) writeDeferred = d
                writeCompat(g, ch, data, type)
                if (response) {
                    val status = withTimeout(timeoutMs) { d.await() }
                    consecutiveBusyRejections = 0
                    if (status != 0) throw GattStatusException(status, uuid, "write status $status on $uuid")
                } else {
                    consecutiveBusyRejections = 0
                }
                return@withLock
            } catch (e: TimeoutCancellationException) {
                consecutiveBusyRejections = maxOf(consecutiveBusyRejections, 1)
                throw e
            } catch (e: SecurityException) {
                resetWedgedGatt("write $uuid blocked by Android GATT permission — resetting link", e)
            } catch (e: BusyRejectionException) {
                last = e
                if (!_linkUp.value) throw e
                consecutiveBusyRejections++
                if (GattPolicy.shouldResetWedgedGatt(consecutiveBusyRejections)) {
                    resetWedgedGatt("write $uuid rejected (busy): BluetoothGatt busy lock wedged — resetting link", e)
                }
                delay(200L)
            } catch (e: Exception) {
                last = e
                nonBusyAttempts++
                if (!_linkUp.value) throw e
                if (nonBusyAttempts < maxNonBusy) delay(120L * nonBusyAttempts)
            } finally {
                if (writeDeferred === d) writeDeferred = null
            }
        }
        throw last ?: IOException("write failed")
    }

    private fun writeCompat(g: BluetoothGatt, ch: BluetoothGattCharacteristic, data: ByteArray, type: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val rc = g.writeCharacteristic(ch, data, type)
            if (GattPolicy.isBusyWriteStatus(rc)) {
                throw BusyRejectionException("write rejected ($rc)")
            }
            if (rc != BluetoothStatusCodes.SUCCESS) throw IOException("write rejected ($rc)")
        } else {
            @Suppress("DEPRECATION")
            run {
                ch.writeType = type
                ch.value = data
                if (!g.writeCharacteristic(ch)) throw BusyRejectionException("write rejected")
            }
        }
    }

    private fun writeDescriptorCompat(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val rc = g.writeDescriptor(d, value)
            if (GattPolicy.isBusyWriteStatus(rc)) {
                throw BusyRejectionException("CCCD write rejected ($rc)")
            }
            if (rc != BluetoothStatusCodes.SUCCESS) throw IOException("CCCD write rejected ($rc)")
        } else {
            @Suppress("DEPRECATION")
            run {
                d.value = value
                if (!g.writeDescriptor(d)) throw BusyRejectionException("CCCD write rejected")
            }
        }
    }

    suspend fun readRssi(timeoutMs: Long = 4_000): Int = mutex.withLock {
        val d = CompletableDeferred<Int>()
        rssiDeferred = d
        try {
            if (!requireGatt().readRemoteRssi()) throw IOException("readRemoteRssi rejected")
            withTimeout(timeoutMs) { d.await() }
        } finally {
            if (rssiDeferred === d) rssiDeferred = null
        }
    }

    suspend fun subscribe(uuid: UUID, timeoutMs: Long = 4_000) = mutex.withLock {
        val g = requireGatt()
        val ch = characteristic(uuid) ?: throw IOException("missing characteristic $uuid")
        checkNotRestricted(ch)
        g.setCharacteristicNotification(ch, true)
        val cccd = ch.getDescriptor(Gn.CCCD) ?: return@withLock
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        for (attempt in 0..1) {
            val d = CompletableDeferred<Int>()
            cccdDeferred = d
            try {
                writeDescriptorCompat(requireGatt(), cccd, value)
                val status = withTimeout(timeoutMs) { d.await() }
                consecutiveBusyRejections = 0
                if (status != 0) throw GattStatusException(status, uuid, "CCCD write status $status")
                return@withLock
            } catch (e: TimeoutCancellationException) {
                consecutiveBusyRejections = maxOf(consecutiveBusyRejections, 1)
                throw e
            } catch (e: SecurityException) {
                resetWedgedGatt("CCCD write $uuid blocked by Android GATT permission — resetting link", e)
            } catch (e: BusyRejectionException) {
                if (!_linkUp.value) throw e
                if (attempt == 0) {
                    consecutiveBusyRejections++
                    if (GattPolicy.shouldResetWedgedGatt(consecutiveBusyRejections)) {
                        resetWedgedGatt("CCCD write $uuid rejected: BluetoothGatt busy lock wedged — resetting link", e)
                    }
                    delay(200L)
                    continue
                }
                recordBusyRejection("CCCD write $uuid")
            } finally {
                if (cccdDeferred === d) cccdDeferred = null
            }
        }
    }

    fun close() {
        val g = gatt
        gatt = null
        consecutiveBusyRejections = 0
        _linkUp.value = false
        connectDeferred?.complete(-1)
        failPending("closed")
        if (g != null) {
            stale += g
            runCatching { g.disconnect() }
            runCatching { g.close() }
        }
    }
}
