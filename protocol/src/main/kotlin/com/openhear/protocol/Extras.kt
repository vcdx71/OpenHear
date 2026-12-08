package com.openhear.protocol

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class ButtonGesture(val label: String) {
    SHORT("Short press"),
    DOUBLE("Double press"),
    LONG("Long press"),
}

enum class MappedAction(val label: String, val description: String) {
    AID_DEFAULT("Aid default", "Keep the hearing aid's built-in action"),
    NONE("Do nothing", "Suppress the aid's built-in button action"),
    PLAY_PAUSE("Play / Pause", "Toggle active media playback"),
    NEXT_TRACK("Next track", "Skip to next track"),
    PREVIOUS_TRACK("Previous track", "Go to previous track"),
    PHONE_VOL_UP("Phone volume +", "Raise phone media volume"),
    PHONE_VOL_DOWN("Phone volume −", "Lower phone media volume"),
    TOGGLE_MUTE("Mute / Unmute aids", "Toggle hearing aid mic mute"),
    CYCLE_FAVORITE("Next favorite", "Cycle through saved scenes"),
    SPEECH_CLARITY("Speech clarity", "Toggle Speech Clarity preset"),
    NOISE_FILTER("Noise filter", "Toggle Noise Filter preset"),
    PROGRAM_NEXT("Next program", "Step to next fitted program"),
    PROGRAM_PREVIOUS("Previous program", "Step to previous fitted program"),
    VOLUME_UP("Aid volume +", "Step aid volume up"),
    VOLUME_DOWN("Aid volume −", "Step aid volume down"),
    LIVE_LISTEN("Live Listen", "Toggle phone remote microphone"),
    WEBHOOK("Send webhook", "Trigger custom HTTP webhook / Home Assistant"),
}

class ButtonEngine(
    private val scope: CoroutineScope,
    private val longMs: Long = 400,
    private val doubleWindowMs: Long = 1_300,
    private val doubleEnabled: () -> Boolean = { true },
    private val onGesture: (ButtonGesture) -> Unit,
) {
    private var pressedAt = 0L
    private var isDown = false
    private var pendingShort: Job? = null
    private var swallowRelease = false

    @Synchronized
    fun onPress(now: Long = System.currentTimeMillis()) {
        isDown = true
        pressedAt = now
        if (pendingShort?.isActive == true) {
            pendingShort?.cancel()
            pendingShort = null
            swallowRelease = true
            onGesture(ButtonGesture.DOUBLE)
        }
    }

    @Synchronized
    fun onRelease(now: Long = System.currentTimeMillis()) {
        if (!isDown) return
        isDown = false
        if (swallowRelease) {
            swallowRelease = false
            return
        }
        val held = now - pressedAt
        if (held >= longMs) {
            onGesture(ButtonGesture.LONG)
            return
        }
        pendingShort?.cancel()
        if (!doubleEnabled()) {
            pendingShort = null
            onGesture(ButtonGesture.SHORT)
            return
        }
        pendingShort = scope.launch {
            delay(doubleWindowMs)
            onGesture(ButtonGesture.SHORT)
        }
    }
}

object Compensation {
    data class Snapshot(val program: Int?, val attenuation: ByteArray?)

    const val VOLUME_STEP = 0x17

    fun target(snap: Snapshot, action: MappedAction, programs: List<Int>): Snapshot = when (action) {
        MappedAction.PROGRAM_NEXT, MappedAction.PROGRAM_PREVIOUS -> {
            val from = snap.program
            if (from == null || programs.isEmpty()) snap else {
                val step = if (action == MappedAction.PROGRAM_NEXT) 1 else -1
                val pos = programs.indexOf(from).takeIf { it >= 0 } ?: 0
                snap.copy(program = programs[(pos + step + programs.size) % programs.size])
            }
        }
        MappedAction.VOLUME_UP, MappedAction.VOLUME_DOWN -> {
            val at = snap.attenuation?.takeIf { it.size >= 2 }
            if (at == null) snap else {
                val step = if (action == MappedAction.VOLUME_UP) VOLUME_STEP else -VOLUME_STEP
                val level = ((at[1].toInt() and 0xff) + step).coerceIn(0, 255)
                snap.copy(attenuation = byteArrayOf(at[0], level.toByte()))
            }
        }
        else -> snap
    }
}

object BatteryEstimator {
    data class Point(val timestampMs: Long, val percent: Int, val charging: Boolean)

    /** Resolves display percentage (0..100) preferring exact BAS over GN 1..10 coarse deciles. */
    fun resolvePercent(exactBas: Int?, coarseGn: Int?): Int? = when {
        exactBas != null && exactBas in 0..100 -> exactBas
        coarseGn != null && coarseGn in 1..10 -> (coarseGn * 10).coerceIn(5, 100)
        coarseGn == 0 -> 0
        else -> null
    }

    /** Estimates remaining hours from discharging samples spanning >= 20 minutes. */
    fun estimateRemainingHours(samples: List<Point>, currentPercent: Int?): Float? {
        if (currentPercent == null || currentPercent <= 0) return null
        val sorted = samples.sortedBy { it.timestampMs }
        val active = mutableListOf<Point>()
        for (p in sorted.asReversed()) {
            if (p.charging) break
            active.add(p)
        }
        if (active.size < 2) return null
        val newest = active.first()
        val oldest = active.last()
        val elapsedHours = (newest.timestampMs - oldest.timestampMs) / 3_600_000f
        val drop = oldest.percent - newest.percent
        if (elapsedHours < 0.33f || drop <= 0) return null
        val ratePerHour = (drop / elapsedHours).coerceIn(1.2f, 25f)
        return (currentPercent / ratePerHour).coerceIn(0.1f, 48f)
    }

    fun formatDuration(hours: Float?): String {
        if (hours == null) return "—"
        val totalMin = (hours * 60).toInt().coerceAtLeast(1)
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }
}

object ProximityMath {
    enum class Trend(val label: String) {
        CLOSER("Getting closer"),
        STEADY("Steady"),
        FARTHER("Moving farther"),
        UNKNOWN("Scanning…"),
    }

    /** Maps RSSI (-100..-35 dBm) to normalized proximity score 0f..1f. */
    fun score(rssi: Int): Float = ((rssi + 100f) / 65f).coerceIn(0f, 1f)

    fun smooth(previous: Float?, sampleRssi: Int, alpha: Float = 0.35f): Float =
        if (previous == null) sampleRssi.toFloat() else previous + alpha * (sampleRssi - previous)

    fun trend(recentRssi: List<Int>): Trend {
        if (recentRssi.size < 4) return Trend.UNKNOWN
        val half = recentRssi.size / 2
        val older = recentRssi.take(half).average()
        val newer = recentRssi.takeLast(recentRssi.size - half).average()
        val delta = newer - older
        return when {
            delta >= 2.5 -> Trend.CLOSER
            delta <= -2.5 -> Trend.FARTHER
            else -> Trend.STEADY
        }
    }

    fun distanceHint(rssi: Int?): String = when {
        rssi == null -> "Out of range"
        rssi >= -50 -> "Right next to you"
        rssi >= -62 -> "Very close (< 1 m)"
        rssi >= -74 -> "Same room (1–4 m)"
        rssi >= -86 -> "Nearby (4–10 m)"
        else -> "Weak signal (> 10 m)"
    }

    /** Geiger tick delay in milliseconds: faster as the aid gets closer. */
    fun tickIntervalMs(rssi: Int): Long {
        val s = score(rssi)
        return (1_400L - (s * 1_180f).toLong()).coerceIn(220L, 1_400L)
    }
}
