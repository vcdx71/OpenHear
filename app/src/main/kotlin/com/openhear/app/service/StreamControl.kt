package com.openhear.app.service

import com.openhear.app.ble.GnSession
import com.openhear.protocol.Frames
import com.openhear.protocol.Handles
import com.openhear.protocol.MixInButtons
import com.openhear.protocol.ReceiverCheck
import com.openhear.protocol.StreamRules
import com.openhear.protocol.StreamVolume
import com.openhear.protocol.Tinnitus
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update

class StreamControl(
    private val sessions: Map<String, GnSession>,
    private val log: (String) -> Unit,
    private val tinnitusMembers: () -> List<String>,
    private val onReceiverError: (String, ReceiverCheck.Status) -> Unit,
    private val micWritten: (String, ByteArray) -> Unit,
) {
    private val lastAudible = ConcurrentHashMap<String, Int>()
    private val micBefore = ConcurrentHashMap<String, Int>()

    private fun who(address: String): String = OpenHearService.sides.value[address]?.shortLabel ?: address.takeLast(5)
    private fun keyOf(address: String) = OpenHearService.info.value[address]?.serial?.takeIf { it.isNotBlank() } ?: address
    private fun charging(address: String): Boolean = Frames.isChargingOrInCase(OpenHearService.ui.value[address]?.hiState)

    private fun set(address: String, block: (AidUiState) -> AidUiState) {
        OpenHearService.ui.update { m -> m[address]?.let { m + (address to block(it)) } ?: m }
    }

    suspend fun onConnect(address: String, session: GnSession, cros: Boolean) {
        val platform = session.platform ?: return
        if (!platform.streamVolume) return
        val defaults = runCatching { session.readHandle(Handles.ATTENUATION_DEFAULTS) }.getOrNull()
        val flags = runCatching { session.readHandle(Handles.CRITICAL_ALGO) }.getOrNull()
        val tinnitus = Tinnitus.programs(flags, platform)
        val level = runCatching { session.readHandle(Handles.STREAMER_ATTENUATION) }.getOrNull()
        val att = StreamVolume.attenuation(level)
        if (att != null && att > 0) lastAudible[address] = att
        set(address) {
            it.copy(
                streamControl = true,
                streamAttenuation = att,
                micDefault = StreamVolume.micDefault(defaults),
                streamDefault = StreamVolume.streamDefault(defaults),
                tinnitusPrograms = tinnitus,
            )
        }
        platform.receiverCheck?.let { h ->
            runCatching { session.readHandle(h) }.onSuccess { receiver(address, it, cros) }
        }
    }

    fun level(address: String, data: ByteArray) {
        val att = StreamVolume.attenuation(data) ?: return
        if (att > 0) lastAudible[address] = att
        set(address) { it.copy(streamAttenuation = att, confirmedAt = System.currentTimeMillis()) }
    }

    suspend fun reread(address: String) {
        val session = sessions[address] ?: return
        if (session.platform?.streamVolume != true) return
        runCatching { session.readHandle(Handles.ATTENUATION_DEFAULTS) }.onSuccess { d ->
            set(address) { it.copy(micDefault = StreamVolume.micDefault(d), streamDefault = StreamVolume.streamDefault(d)) }
        }
        runCatching { session.readHandle(Handles.STREAMER_ATTENUATION) }.onSuccess { level(address, it) }
    }

    fun receiver(address: String, data: ByteArray, cros: Boolean) {
        val status = ReceiverCheck.parse(data)
        if (status != null && status.error && !cros) {
            log("${who(address)}: receiver issue — ${status.summary()}")
            onReceiverError(address, status)
        }
        set(address) { it.copy(receiver = status) }
    }

    private fun streamTargets(): List<String> =
        OpenHearService.ui.value.filter { (address, st) -> sessions.containsKey(address) && streamShownFor(st) }.keys.toList()

    private fun targets(tinnitus: Boolean): List<String> = if (tinnitus) tinnitusMembers() else streamTargets()

    suspend fun setLevel(value: Int, tinnitus: Boolean): Boolean {
        val t = targets(tinnitus)
        if (t.isEmpty()) return false
        return write(if (tinnitus) "tinnitus level" else "stream level", t, Handles.STREAMER_ATTENUATION) { value.coerceIn(0, 255) }
    }

    suspend fun mute(on: Boolean, tinnitus: Boolean): Boolean {
        val t = targets(tinnitus)
        if (t.isEmpty()) return false
        return write(if (tinnitus) "tinnitus mute=$on" else "stream mute=$on", t, Handles.STREAMER_ATTENUATION) { addr ->
            if (on) StreamVolume.MUTE else StreamVolume.unmuteTo(lastAudible[addr], OpenHearService.ui.value[addr]?.streamDefault)
        }
    }

    suspend fun mixIn(kind: MixInButtons.Kind): Boolean {
        val ui = OpenHearService.ui.value
        val aids = ui.filter { (address, st) -> sessions.containsKey(address) && st.micDefault != null && st.volume != null }
        if (aids.isEmpty()) return false
        val active = MixInButtons.active(aids.values.map { it.micDefault!! to it.volume!! })
        val off = active == kind
        if (active == null) aids.forEach { (addr, st) -> micBefore[keyOf(addr)] = st.volume!! }
        val ok = write(if (off) "mix $kind off" else "mix $kind", aids.keys.toList(), Handles.MIC_ATTENUATION) { addr ->
            val d = OpenHearService.ui.value[addr]?.micDefault ?: return@write null
            if (off) micBefore[keyOf(addr)] ?: d else MixInButtons.attenuation(kind, d)
        }
        if (ok && off) aids.keys.forEach { micBefore.remove(keyOf(it)) }
        return ok
    }

    private suspend fun write(label: String, targets: List<String>, handle: Int, levelFor: (String) -> Int?): Boolean {
        if (targets.any { charging(it) }) {
            log("$label blocked — aid charging")
            targets.forEach { a -> set(a) { it.copy(streamFailed = true) } }
            return false
        }
        targets.forEach { a -> set(a) { it.copy(streamFailed = false) } }
        var written = 0
        for (address in targets) {
            val session = sessions[address] ?: continue
            val value = levelFor(address) ?: continue
            try {
                val p = session.readHandle(Handles.ACTIVE_PROGRAM)[0].toInt() and 0xff
                val current = session.readHandle(handle)
                if (StreamVolume.attenuation(current) == value && (current.getOrNull(0)?.toInt()?.and(0xff)) == p) {
                    written++
                    continue
                }
                if (handle == Handles.STREAMER_ATTENUATION) {
                    StreamVolume.attenuation(current)?.takeIf { it > 0 }?.let { lastAudible[address] = it }
                }
                val payload = StreamVolume.payload(p, value)
                session.writeHandle(handle, payload)
                delay(240)
                val back = session.readHandle(handle)
                if (!back.contentEquals(payload)) {
                    log("${who(address)}: $label mismatch")
                    targets.forEach { a -> set(a) { it.copy(streamFailed = true) } }
                    return false
                }
                if (handle == Handles.MIC_ATTENUATION) micWritten(address, payload) else level(address, back)
                written++
            } catch (t: Throwable) {
                log("${who(address)}: $label failed: ${t.message}")
                targets.forEach { a -> set(a) { it.copy(streamFailed = true) } }
                return false
            }
        }
        return written > 0
    }

    companion object {
        fun streamShownFor(st: AidUiState): Boolean {
            if (!st.streamControl) return false
            val p = st.program ?: return false
            return StreamRules.streamVolumeShown(
                st.programCategories[p],
                st.environments.getOrNull(p),
                st.tinnitusPrograms?.contains(p) == true,
                st.streamType,
                st.streamStatus,
            )
        }

        fun surroundingsFor(st: AidUiState): Boolean {
            if (!st.streamControl) return false
            val p = st.program ?: return false
            return StreamRules.surroundings(
                st.programCategories[p],
                st.environments.getOrNull(p),
                st.tinnitusPrograms?.contains(p) == true,
                st.streamType,
                st.streamStatus,
            )
        }
    }
}
