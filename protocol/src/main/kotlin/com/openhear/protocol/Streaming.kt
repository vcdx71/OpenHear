package com.openhear.protocol

object Melody {
    const val CONFIRM = 5

    fun confirm(platform: Platform): ByteArray =
        if (platform.melodySize == 1) byteArrayOf(CONFIRM.toByte()) else byteArrayOf(CONFIRM.toByte(), 0)

    fun allowed(platform: Platform, data: ByteArray): Boolean = data.contentEquals(confirm(platform))
}

object StreamVolume {
    const val MUTE = 0
    const val FALLBACK = 170
    const val STEPS = 13

    fun payload(program: Int, attenuation: Int): ByteArray {
        require(program in 0..0xff) { "program out of range" }
        require(attenuation in 0..255) { "attenuation out of range" }
        return byteArrayOf(program.toByte(), attenuation.toByte())
    }

    fun attenuation(data: ByteArray?): Int? = when {
        data == null || data.isEmpty() -> null
        data.size >= 2 -> data[1].toInt() and 0xff
        else -> data[0].toInt() and 0xff
    }

    fun micDefault(defaults: ByteArray?): Int? = defaults?.getOrNull(0)?.toInt()?.and(0xff)
    fun streamDefault(defaults: ByteArray?): Int? = defaults?.getOrNull(1)?.toInt()?.and(0xff)

    fun unmuteTo(lastAudible: Int?, default: Int?): Int =
        lastAudible?.takeIf { it in 1..255 } ?: default?.takeIf { it in 1..255 } ?: FALLBACK

    /** Slider position 1..13 for an attenuation (0, muted, maps to 1). */
    fun step(attenuation: Int): Int = ((attenuation.coerceIn(0, 255) / 255f) * 12f).toInt() + 1

    /** Lowest attenuation on slider position 1..13 (1 is never mute). */
    fun attenuationOf(step: Int): Int = ((step.coerceIn(1, STEPS) - 1) * 255 + 11).div(12).coerceIn(1, 255)

    fun stepped(attenuation: Int, steps: Int, default: Int? = null): Int {
        val target = (step(attenuation) + steps).coerceIn(1, STEPS)
        val d = default?.takeIf { it in 1..255 }
        return if (d != null && step(d) == target) d else attenuationOf(target)
    }
}

object StreamRules {
    const val CATEGORY_TELECOIL = 200
    const val CATEGORY_STREAMER = 201
    const val CATEGORY_AUDIO_INPUT = 255
    private val TELECOIL_TYPES = setOf(6, 7)
    private const val AUDIO_INPUT_TYPE = 9

    fun mixIn(streamType: Int?): Int = streamType?.takeIf { it in 0..5 } ?: 0

    fun connected(streamStatus: Int?): Boolean = streamStatus == 1 || streamStatus == 4

    fun label(streamType: Int?, streamStatus: Int?): String? {
        val mix = mixIn(streamType)
        if (mix == 0 && !connected(streamStatus)) return null
        return when (mix) {
            1 -> "LE Audio stream"
            2 -> "Bluetooth audio"
            3 -> "TV / Audio streamer"
            4 -> "Partner mic"
            5 -> "Auracast broadcast"
            else -> if (streamStatus == 4) "Streaming" else if (streamStatus == 1) "Searching…" else null
        }
    }

    fun streamVolumeShown(
        category: Int?,
        environment: Int?,
        tinnitus: Boolean,
        streamType: Int?,
        streamStatus: Int?,
    ): Boolean {
        val mix = mixIn(streamType)
        if (mix == 1 || mix == 2) return false
        if (tinnitus) return false
        val telecoil = category == CATEGORY_TELECOIL || (category == null && environment in TELECOIL_TYPES)
        val audioInput = category == CATEGORY_AUDIO_INPUT || (category == null && environment == AUDIO_INPUT_TYPE)
        val streamerProgram = category == CATEGORY_STREAMER && connected(streamStatus)
        val mixedIn = mix in 3..5 && connected(streamStatus)
        return telecoil || audioInput || streamerProgram || mixedIn
    }

    fun surroundings(
        category: Int?,
        environment: Int?,
        tinnitus: Boolean,
        streamType: Int?,
        streamStatus: Int?,
    ): Boolean = !tinnitus && (streamVolumeShown(category, environment, false, streamType, streamStatus) || mixIn(streamType) != 0)
}

object MixInButtons {
    enum class Kind(val label: String, val steps: Int) {
        FOCUS("Stream focus", -12),
        HEAR_ALL("Hear surroundings", 5),
    }

    fun offered(streamType: Int?): List<Kind> =
        if (StreamRules.mixIn(streamType) in setOf(1, 2, 5)) listOf(Kind.FOCUS, Kind.HEAR_ALL) else emptyList()

    fun attenuation(kind: Kind, default: Int): Int {
        val d = default.coerceIn(0, 255)
        val n = kind.steps / 6f
        val v = if (n >= 0) ((255 - d) * n + d).toInt() else (1 + d * (12 + kind.steps) / 12f).toInt()
        return v.coerceIn(1, 255)
    }

    fun matches(kind: Kind, default: Int, current: Int): Boolean =
        current != 0 && StreamVolume.step(attenuation(kind, default)) == StreamVolume.step(current)

    fun active(aids: List<Pair<Int, Int>>): Kind? {
        if (aids.isEmpty()) return null
        return Kind.entries.lastOrNull { k -> aids.all { (d, c) -> matches(k, d, c) } }
    }
}

object ProgramNames {
    fun parseEnvironmentIds(blob: ByteArray): List<Int> {
        if (blob.isEmpty() || blob.size % 4 != 0) return emptyList()
        return (0 until blob.size / 4).map { i ->
            val o = i * 4
            val v = (blob[o].toInt() and 0xff) or ((blob[o + 1].toInt() and 0xff) shl 8) or
                ((blob[o + 2].toInt() and 0xff) shl 16) or ((blob[o + 3].toInt() and 0xff) shl 24)
            if (v == 0) 1 else v
        }
    }

    fun iconKeyFor(environmentId: Int?, category: Int?, isTinnitus: Boolean): String = when {
        isTinnitus -> "waves"
        category == StreamRules.CATEGORY_TELECOIL || environmentId in setOf(6, 7) -> "telecoil"
        category == StreamRules.CATEGORY_STREAMER || environmentId in setOf(110, 111, 120, 121) -> "tv"
        environmentId in setOf(2, 52) -> "restaurant"
        environmentId == 3 -> "music"
        environmentId == 4 -> "outdoor"
        environmentId == 12 -> "lecture"
        environmentId == 15 -> "noise"
        environmentId == 51 -> "car"
        environmentId in setOf(5, 100) -> "phone"
        else -> "all_around"
    }
}

object ReceiverCheck {
    const val SIZE = 30
    private const val RECORD = 14
    private const val POLY = 0xD5
    private const val SEED = 0x67

    data class Record(val rom: Int, val side: Int, val power: Int, val tube: Int, val type: Int, val serial: Long) {
        val powerLabel: String get() = when (power) {
            0 -> "Low (LP)"
            1 -> "Medium (MP)"
            2 -> "High (HP)"
            3 -> "Ultra (UP)"
            else -> "Code $power"
        }
    }

    data class Status(
        val version: Int,
        val flags: Int,
        val current: Record?,
        val fitted: Record,
    ) {
        val attached get() = flags and 0x01 != 0
        private fun bit(mask: Int) = attached && flags and mask != 0
        val dataValid get() = bit(0x02)
        val supported get() = bit(0x04)
        val sideChanged get() = bit(0x08)
        val powerChanged get() = bit(0x10)
        val tubeChanged get() = bit(0x20)
        val typeChanged get() = bit(0x40)
        val safeLevel get() = bit(0x80)
        val error get() = !attached || !dataValid || !supported || sideChanged || powerChanged || typeChanged

        fun summary(): String = when {
            !attached -> "Receiver detached or loose"
            !dataValid -> "Receiver chip unreadable"
            !supported -> "Unsupported receiver attached"
            sideChanged -> "Wrong side receiver (L/R swapped)"
            powerChanged -> "Receiver power differs from fitting"
            typeChanged -> "Receiver type differs from fitting"
            safeLevel -> "OK (safe output level applied)"
            tubeChanged -> "OK (wire length differs from fitting)"
            else -> "Receiver OK (${current?.powerLabel ?: fitted.powerLabel})"
        }
    }

    fun crc8(data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        if (from >= to) return 0
        var c = SEED
        for (i in from until to) {
            c = c xor (data[i].toInt() and 0xff)
            repeat(8) { c = if (c and 0x80 != 0) ((c shl 1) xor POLY) and 0xff else (c shl 1) and 0xff }
        }
        return c
    }

    fun record(bytes: ByteArray, version: Int): Record? {
        require(bytes.size == RECORD)
        val o = if (version == 1) 0 else 1
        if (version == 2 && crc8(bytes, 1, RECORD) != (bytes[0].toInt() and 0xff)) return null
        var serial = 0L
        for (i in 0 until 8) serial = serial or ((bytes[6 + i].toLong() and 0xff) shl (8 * i))
        fun u(i: Int) = bytes[i + o].toInt() and 0xff
        return Record(rom = u(0), side = u(1), power = u(2), tube = u(3), type = u(4), serial = serial)
    }

    fun parse(data: ByteArray?): Status? {
        if (data == null || data.size != SIZE) return null
        val version = data[0].toInt() and 0xff
        if (version != 1 && version != 2) return null
        val flags = data[1].toInt() and 0xff
        val fitted = record(data.copyOfRange(16, 30), version) ?: return null
        val readable = flags and 0x07 == 0x07
        val current = if (readable) record(data.copyOfRange(2, 16), version) else null
        return Status(version, flags, current, fitted)
    }
}
