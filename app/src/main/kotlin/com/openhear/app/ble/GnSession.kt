package com.openhear.app.ble

import android.util.Log
import com.openhear.protocol.Encoder
import com.openhear.protocol.Frames
import com.openhear.protocol.Gn
import com.openhear.protocol.Platform
import com.openhear.protocol.authPayload
import com.openhear.protocol.deriveKeys
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

class AidError(val handle: Int, val code: Int) :
    IOException("aid error 0x%02X on handle $handle".format(code))

data class PrepareInfo(
    val protocolVersion: Int,
    val handleListVersion: Int,
    val secVersion: Int,
    val appKeyIndex: Int,
    val bondMethod: Int,
    val mic: Boolean,
)

data class BondResult(val code: Int, val sharedAppKey: ByteArray?, val sharedIndex: Int)

/**
 * Trusted encrypted GN Hearing BLE session for a single hearing aid.
 * Adapted from I-Hear-You (MIT License).
 */
class GnSession(
    private val gatt: GattClient,
    private val scope: CoroutineScope,
) {
    private lateinit var encoder: Encoder

    var info: PrepareInfo? = null
        private set

    /** Null on unrecognized protocol versions; writes are strictly blocked when null. */
    val platform: Platform? get() = info?.let { Platform.of(it.protocolVersion, it.handleListVersion) }

    private val txn = Mutex()
    private val frames = Channel<Pair<Int, ByteArray>>(Channel.UNLIMITED)
    private val _events = MutableSharedFlow<Pair<Int, ByteArray>>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<Pair<Int, ByteArray>> = _events
    private var collector: Job? = null

    private var micFailures = 0
    private val _desync = MutableStateFlow(false)
    val desync: StateFlow<Boolean> = _desync

    private fun decryptOrNull(type: Int, packet: ByteArray): ByteArray? = try {
        encoder.decrypt(packet).also { micFailures = 0 }
    } catch (e: Exception) {
        Log.w("OpenHear", "notify type $type dropped: ${e.message}")
        if (++micFailures >= 4) _desync.value = true
        null
    }

    private fun onNotify(raw: ByteArray) {
        if (raw.isEmpty()) return
        val type = raw[0].toInt() and 0xff
        val body = when {
            type in 2..7 -> decryptOrNull(type, raw.copyOfRange(1, raw.size)) ?: return
            type == 1 && raw.size > 2 -> byteArrayOf(raw[1]) +
                (decryptOrNull(type, raw.copyOfRange(2, raw.size)) ?: return)
            else -> raw.copyOfRange(1, raw.size)
        }
        if (type != Frames.TYPE_NOTIFY) frames.trySend(type to body)
        _events.tryEmit(type to body)
    }

    suspend fun prepare() {
        gatt.subscribe(Gn.NOTIFY)
        collector = scope.launch {
            gatt.notifications.collect { (uuid, data) ->
                if (uuid == Gn.NOTIFY) onNotify(data)
            }
        }
        val v = readBusyRetry(Gn.VERSION)
        require(v.size >= 2) { "invalid GN version frame" }
        gatt.write(Gn.SEC_CAP, byteArrayOf(4, 0, 0, 0, 0), attempts = 3)
        val cap = gatt.read(Gn.SEC_CAP)
        val secVersion = (cap[0].toInt() and 0xff) or ((cap[1].toInt() and 0xff) shl 8)
        val keyIndex = (cap[2].toInt() and 0xff) or ((cap[3].toInt() and 0xff) shl 8)
        val method = cap[4].toInt() and 3
        val mic = runCatching {
            val f = gatt.read(Gn.FIT_PROTOCOL_CONFIG)
            f.isNotEmpty() && (f[0].toInt() and 3) != 0
        }.getOrDefault(false)
        info = PrepareInfo(
            protocolVersion = v[0].toInt() and 0xff,
            handleListVersion = v[1].toInt() and 0xff,
            secVersion = secVersion,
            appKeyIndex = keyIndex,
            bondMethod = method,
            mic = mic,
        )
        encoder = Encoder(mic)
    }

    private suspend fun <T> waitFrame(timeoutMs: Long, pick: (Int, ByteArray) -> T?): T {
        return withTimeout(timeoutMs) {
            while (true) {
                val (type, body) = frames.receive()
                pick(type, body)?.let { return@withTimeout it }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IOException("unreachable")
        }
    }

    private suspend fun readBusyRetry(uuid: UUID, tries: Int = 8): ByteArray {
        var last: Exception? = null
        var authFailures = 0
        for (attempt in 0 until tries) {
            try {
                return gatt.read(uuid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (!gatt.isLinkAlive()) throw e
                if (e is GattStatusException && GattPolicy.isLinkEncryptionFailure(e.status)) {
                    // Link-layer SMP encryption failure (e.g. GATT_AUTH_FAIL 137 / status 15).
                    // Allow one brief retry in case encryption was mid-handshake right after connect,
                    // then fail fast instead of stalling for 10+ seconds on a broken ACL.
                    if (++authFailures >= 2) throw e
                    delay(400L)
                    continue
                }
                if (attempt + 1 < tries) delay(1_200L)
            }
        }
        throw last ?: IOException("read failed on $uuid")
    }

    private suspend fun authenticate(
        connType: Int,
        sharedIndex: Int,
        hiPublic: ByteArray?,
        shared: ByteArray?,
    ): BondResult {
        val challenge = readBusyRetry(Gn.CHALLENGE)
        require(challenge.size >= 36) { "challenge too short (${challenge.size})" }
        val inf = info ?: throw IOException("prepare() must run first")
        val result = deriveKeys(challenge, inf.secVersion, hiPublic, shared)
        encoder.setKeys(result.derived.hiSession, result.derived.appSession)
        val packet = authPayload(encoder, connType, sharedIndex, result.ownPublicPoint)
        gatt.write(Gn.CHALLENGE, packet)
        val reply = waitFrame(25_000) { type, body -> if (type == Frames.TYPE_AUTH) body else null }
        val code = reply[0].toInt() and 0xff
        var index = 0
        if (code == 0 && reply.size > 1) {
            val dec = reply.copyOfRange(1, reply.size)
            if (dec.size < 2 || !dec.copyOfRange(1, dec.size).contentEquals("HI says hi".toByteArray())) {
                throw IOException("unexpected auth reply payload")
            }
            index = dec[0].toInt() and 0xff
        }
        return BondResult(code, result.derived.sharedAppKey, index)
    }

    suspend fun sessionBond(shared: ByteArray, index: Int): BondResult =
        authenticate(if (info?.mic == true) 12 else 4, index, null, shared)

    suspend fun bootAuthFirst(): BondResult {
        val pub = readBusyRetry(Gn.PUBLIC_KEY)
        return authenticate(if (info?.mic == true) 9 else 1, 0, pub, null)
    }

    suspend fun bootAuthFinal(shared: ByteArray): BondResult =
        authenticate(if (info?.mic == true) 10 else 2, 0, null, shared)

    suspend fun setNotifyVector(handles: List<Int>) {
        val vec = ByteArray(16)
        for (h in handles) {
            if (h in 1..128) {
                val bit = h - 1
                vec[bit / 8] = (vec[bit / 8].toInt() or (1 shl (bit % 8))).toByte()
            }
        }
        txn.withLock { send(byteArrayOf(1) + vec) }
    }

    private suspend fun send(payload: ByteArray) {
        gatt.write(Gn.COMMAND, encoder.encrypt(payload), attempts = 4)
    }

    suspend fun readHandle(handle: Int, timeoutMs: Long = 7_000): ByteArray = txn.withLock {
        while (frames.tryReceive().isSuccess) Unit
        send(byteArrayOf(4, handle.toByte()))
        waitFrame(timeoutMs) { type, body ->
            when (type) {
                Frames.TYPE_READ -> Frames.parseHandleValues(body).firstOrNull { it.handle == handle }?.data
                Frames.TYPE_ERROR -> Frames.parseErrors(body).firstOrNull { it.handle == handle }
                    ?.let { throw AidError(handle, it.code) }
                else -> null
            }
        }
    }

    suspend fun writeHandle(handle: Int, data: ByteArray) {
        val p = platform ?: throw IOException("unknown GN protocol version — read-only safety lock")
        if (handle !in p.writable) throw IOException("handle $handle is read-only on ${p.label}")
        if (!p.writeAllowed(handle, data)) throw IOException("payload blocked for handle $handle on ${p.label}")
        txn.withLock { send(byteArrayOf(3, handle.toByte()) + data) }
    }

    fun close() {
        collector?.cancel()
        frames.close()
    }
}
