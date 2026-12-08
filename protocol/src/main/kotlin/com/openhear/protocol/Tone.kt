package com.openhear.protocol

enum class Side(val label: String, val shortLabel: String) {
    LEFT("Left", "L"),
    RIGHT("Right", "R"),
    ;

    companion object {
        fun fromHandleByte(b: Int): Side? = when (b) {
            0 -> LEFT
            1 -> RIGHT
            else -> null
        }

        fun of(label: String?): Side? = when (label?.trim()?.lowercase()) {
            "left", "l" -> LEFT
            "right", "r" -> RIGHT
            else -> null
        }
    }
}

enum class PriceTier(val label: String) {
    TOP("Top"), PLUS("Plus"), BASIC("Basic"), BUDGET("Budget"), UNKNOWN("Unknown");

    companion object {
        fun parse(product: String?): PriceTier {
            val token = product?.trim('\u0000', ' ')?.split('.')?.getOrNull(2)?.trim() ?: return UNKNOWN
            if (token.length != 3) return UNKNOWN
            return when {
                token == "Top" -> TOP
                token == "Pls" || token == "Prp" -> PLUS
                token == "Bas" || token == "Prm" || token.startsWith("Bs") -> BASIC
                token == "Bdg" || token.startsWith("Bd") -> BUDGET
                else -> UNKNOWN
            }
        }

        fun fromDeviceId(raw: ByteArray?): PriceTier {
            if (raw == null || raw.size < 4) return UNKNOWN
            val v = (raw[0].toLong() and 0xff) or ((raw[1].toLong() and 0xff) shl 8) or
                ((raw[2].toLong() and 0xff) shl 16) or ((raw[3].toLong() and 0xff) shl 24)
            return when (((v shr 24) and 0x0f).toInt()) {
                1 -> TOP
                2, 3 -> PLUS
                4, 5 -> BASIC
                6, 7, 8 -> BUDGET
                else -> UNKNOWN
            }
        }

        fun parse(raw: ByteArray?): PriceTier = parse(raw?.let { String(it, Charsets.UTF_8) })
    }
}

/** Bass / middle / treble in whole dB (-6..+6). */
data class Eq(val bass: Int, val middle: Int, val treble: Int) {
    fun clamped() = Eq(bass.coerceIn(MIN, MAX), middle.coerceIn(MIN, MAX), treble.coerceIn(MIN, MAX))
    override fun toString() = "B$bass M$middle T$treble"

    companion object {
        const val MIN = -6
        const val MAX = 6
        val FLAT = Eq(0, 0, 0)
    }
}

object GainRecord {
    const val SIZE = 13
    const val DEFAULT_CROSSOVER = 0x36

    fun slices(blob: ByteArray?): List<ByteArray> {
        if (blob == null || blob.isEmpty() || blob.size % SIZE != 0) return emptyList()
        return (0 until blob.size / SIZE).map { blob.copyOfRange(it * SIZE, (it + 1) * SIZE) }
    }

    private fun signed(nibble: Int): Int = if (nibble >= 8) nibble - 16 else nibble

    fun read(record: ByteArray): Eq {
        require(record.size == SIZE) { "gain record must be $SIZE bytes" }
        val b1 = record[1].toInt() and 0xff
        val b2 = record[2].toInt() and 0xff
        return Eq(bass = signed(b1 and 0x0f), middle = signed(b2 shr 4), treble = signed(b2 and 0x0f))
    }

    fun withEq(record: ByteArray, eq: Eq): ByteArray {
        require(record.size == SIZE) { "gain record must be $SIZE bytes" }
        val e = eq.clamped()
        val out = record.copyOf()
        if (out[0].toInt() == 0) out[0] = DEFAULT_CROSSOVER.toByte()
        out[1] = (((record[1].toInt() and 0xf0)) or (e.bass and 0x0f)).toByte()
        out[2] = (((e.middle and 0x0f) shl 4) or (e.treble and 0x0f)).toByte()
        return out
    }

    /** Low/mid crossover nibble (0..15, high nibble of byte 0) and mid/high nibble (0..15, low nibble). */
    fun readCrossover(record: ByteArray): Pair<Int, Int> {
        require(record.size == SIZE) { "gain record must be $SIZE bytes" }
        val b0 = record[0].toInt() and 0xff
        return ((b0 shr 4) and 0x0f) to (b0 and 0x0f)
    }

    /** Ten extra per-band signed offsets at bytes 3..12. */
    fun readBands(record: ByteArray): List<Int> {
        require(record.size == SIZE) { "gain record must be $SIZE bytes" }
        return (3 until SIZE).map { record[it].toInt() }
    }

    /** Pro gain record edit: updates crossover byte, Bass/Mid/Treble, and optional 10 band bytes. */
    fun withPro(
        record: ByteArray,
        eq: Eq? = null,
        crossoverLow: Int? = null,
        crossoverHigh: Int? = null,
        bands: List<Int>? = null,
    ): ByteArray {
        require(record.size == SIZE) { "gain record must be $SIZE bytes" }
        val out = if (eq != null) withEq(record, eq) else record.copyOf()
        val (curLo, curHi) = readCrossover(out)
        val lo = (crossoverLow ?: curLo).coerceIn(0, 7)
        val hi = (crossoverHigh ?: curHi).coerceIn(0, 7)
        if (crossoverLow != null || crossoverHigh != null) {
            out[0] = ((lo shl 4) or hi).toByte()
        }
        if (bands != null && bands.size == 10) {
            for (i in 0 until 10) {
                out[3 + i] = bands[i].coerceIn(Eq.MIN, Eq.MAX).toByte()
            }
        }
        return out
    }

    fun writeRaw(program: Int, record: ByteArray): ByteArray {
        require(program in 0..0xff && record.size == SIZE)
        return byteArrayOf(program.toByte()) + record
    }

    fun write(program: Int, record: ByteArray, eq: Eq): ByteArray {
        require(program in 0..0xff)
        return byteArrayOf(program.toByte()) + withEq(record, eq)
    }
}

enum class Focus(val beam: Int, val band: Int) {
    NARROW(4, 0), MEDIUM(5, 1), WIDE_MILD(6, 2), WIDE_LOW(6, 3), AUTO(7, 1),
}

object FeatureSlice {
    const val SIZE = 9
    const val UNUSED = 0xFF
    val NOISE_REDUCTION = 12..18
    val NOISE_REDUCTION_FIXED = 19..20
    const val NOISE_REDUCTION_AUTO = 20
    const val NOISE_REDUCTION_DISABLED = 19
    val WIND = 51..54
    val DNR = 55..58
    val DNR_WRITABLE = 56..58
    val DIRECTIONALITY = 4..7
    val SPEECH_BAND = 0..3
    val IMPULSE = 8..11

    fun slices(blob: ByteArray?): List<ByteArray> {
        if (blob == null || blob.isEmpty() || blob.size % SIZE != 0) return emptyList()
        return (0 until blob.size / SIZE).map { blob.copyOfRange(it * SIZE, (it + 1) * SIZE) }
    }

    private fun ids(slice: ByteArray) = slice.map { it.toInt() and 0xff }
    private fun groupOf(id: Int): IntRange? =
        listOf(NOISE_REDUCTION, IMPULSE, WIND, DIRECTIONALITY, SPEECH_BAND, DNR).firstOrNull { id in it }

    fun hasSpeechFocus(slice: ByteArray?): Boolean =
        slice != null && ids(slice).any { it in DIRECTIONALITY } && ids(slice).any { it in SPEECH_BAND }

    fun noiseReduction(slice: ByteArray): Int? = ids(slice).firstOrNull { it in NOISE_REDUCTION }
    fun wind(slice: ByteArray): Int? = ids(slice).firstOrNull { it in WIND }
    fun focus(slice: ByteArray): Pair<Int, Int>? {
        val beam = ids(slice).firstOrNull { it in DIRECTIONALITY } ?: return null
        val band = ids(slice).firstOrNull { it in SPEECH_BAND } ?: return null
        return beam to band
    }

    fun apply(slice: ByteArray, noiseReduction: Int?, wind: Int?, focus: Focus?): ByteArray {
        require(slice.size == SIZE) { "feature slice must be $SIZE bytes" }
        require(noiseReduction == null || noiseReduction in NOISE_REDUCTION)
        require(wind == null || wind in WIND)
        val out = slice.copyOf()
        val withFocus = focus != null && hasSpeechFocus(slice)
        for (i in out.indices) {
            val id = out[i].toInt() and 0xff
            val next = when {
                id == UNUSED -> null
                noiseReduction != null && id in NOISE_REDUCTION -> noiseReduction
                wind != null && id in WIND -> wind
                withFocus && id in DIRECTIONALITY -> focus.beam
                withFocus && id in SPEECH_BAND -> focus.band
                else -> null
            }
            if (next != null) out[i] = next.toByte()
        }
        return out
    }

    fun restore(current: ByteArray, saved: ByteArray): ByteArray {
        require(current.size == SIZE && saved.size == SIZE)
        val out = current.copyOf()
        for (i in out.indices) {
            val now = current[i].toInt() and 0xff
            val was = saved[i].toInt() and 0xff
            if (now == was) continue
            if (now == NOISE_REDUCTION_DISABLED) continue
            val noiseSlot = now in NOISE_REDUCTION || now == NOISE_REDUCTION_AUTO
            when {
                noiseSlot && (was in NOISE_REDUCTION || was == NOISE_REDUCTION_AUTO) -> out[i] = was.toByte()
                now in DNR && was in DNR_WRITABLE -> out[i] = was.toByte()
                now in DNR -> Unit
                else -> {
                    val group = groupOf(now) ?: continue
                    if (was in group) out[i] = was.toByte()
                }
            }
        }
        return out
    }

    fun write(program: Int, slice: ByteArray): ByteArray {
        require(program in 0..0xff && slice.size == SIZE)
        return byteArrayOf(program.toByte()) + slice
    }
}

object SoundWriteGuard {
    fun gainOk(current: ByteArray, target: ByteArray): Boolean {
        if (current.size != GainRecord.SIZE || target.size != GainRecord.SIZE) return false
        val c0 = current[0].toInt() and 0xff
        val t0 = target[0].toInt() and 0xff
        if (c0 != t0 && !(c0 == 0 && t0 == GainRecord.DEFAULT_CROSSOVER)) return false
        if ((current[1].toInt() and 0xf0) != (target[1].toInt() and 0xf0)) return false
        for (i in 3 until GainRecord.SIZE) if (current[i] != target[i]) return false
        val eq = GainRecord.read(target)
        return eq == eq.clamped()
    }

    /** Pro mode allows crossover nibbles 0..7 and signed 10-band offsets within [-6, +6]. */
    fun gainOkPro(current: ByteArray, target: ByteArray): Boolean {
        if (current.size != GainRecord.SIZE || target.size != GainRecord.SIZE) return false
        if ((current[1].toInt() and 0xf0) != (target[1].toInt() and 0xf0)) return false
        val (lo, hi) = GainRecord.readCrossover(target)
        if (lo !in 0..7 || hi !in 0..7) return false
        val eq = GainRecord.read(target)
        if (eq != eq.clamped()) return false
        for (i in 3 until GainRecord.SIZE) {
            if (target[i].toInt() !in Eq.MIN..Eq.MAX) return false
        }
        return true
    }

    fun featuresOk(
        current: ByteArray,
        target: ByteArray,
        fitted: ByteArray? = null,
        tinnitusSide: Side? = null,
        allowDnrOff: Boolean = false,
    ): Boolean {
        if (current.size != FeatureSlice.SIZE || target.size != FeatureSlice.SIZE) return false
        if (fitted != null && fitted.size != FeatureSlice.SIZE) return false
        val simple = listOf(FeatureSlice.IMPULSE, FeatureSlice.WIND, FeatureSlice.DIRECTIONALITY, FeatureSlice.SPEECH_BAND)
        for (i in current.indices) {
            val c = current[i].toInt() and 0xff
            val t = target[i].toInt() and 0xff
            if (c == t) continue
            val f = fitted?.get(i)?.toInt()?.and(0xff)
            val auto = FeatureSlice.NOISE_REDUCTION_AUTO
            val ok = when {
                c == FeatureSlice.NOISE_REDUCTION_DISABLED || t == FeatureSlice.NOISE_REDUCTION_DISABLED -> false
                c in FeatureSlice.NOISE_REDUCTION || c == auto ->
                    t in FeatureSlice.NOISE_REDUCTION || (t == auto && f == auto)
                c in FeatureSlice.DNR -> t in FeatureSlice.DNR_WRITABLE || (allowDnrOff && t == 55)
                simple.any { c in it && t in it } -> true
                tinnitusSide != null -> Tinnitus.sameFeature(c, t, tinnitusSide)
                else -> false
            }
            if (!ok) return false
        }
        return true
    }
}
