package com.openhear.protocol

object StandardFeatures {

    data class Feature(val name: String, val value: String)

    private val IDS: Map<Int, Feature> = buildMap {
        fun put(vararg ids: Int, name: String, value: String) {
            ids.forEach { put(it, Feature(name, value)) }
        }
        put(0, name = "Speech focus", value = "High")
        put(1, name = "Speech focus", value = "Medium")
        put(2, name = "Speech focus", value = "Mild")
        put(3, name = "Speech focus", value = "Low")
        put(4, name = "Directionality", value = "Narrow")
        put(5, name = "Directionality", value = "Medium")
        put(6, name = "Directionality", value = "Wide")
        put(7, name = "Directionality", value = "Dynamic")
        put(8, name = "Impulse noise", value = "Off")
        put(9, name = "Impulse noise", value = "Mild")
        put(10, name = "Impulse noise", value = "Moderate")
        put(11, name = "Impulse noise", value = "Strong")
        put(12, name = "Noise reduction", value = "Off")
        put(13, name = "Noise reduction", value = "Very mild")
        put(14, name = "Noise reduction", value = "Mild")
        put(15, name = "Noise reduction", value = "Moderate")
        put(16, name = "Noise reduction", value = "Medium")
        put(17, name = "Noise reduction", value = "Strong")
        put(18, name = "Noise reduction", value = "Very strong")
        put(19, name = "Noise reduction", value = "Disabled")
        put(20, name = "Noise reduction", value = "Per environment")
        put(21, name = "Tinnitus modulation", value = "Off")
        put(22, name = "Tinnitus modulation", value = "Mild")
        put(23, name = "Tinnitus modulation", value = "Moderate")
        put(24, name = "Tinnitus modulation", value = "Strong")
        put(25, name = "Tinnitus high-pass", value = "Off")
        put(26, name = "Tinnitus high-pass", value = "500 Hz")
        put(27, name = "Tinnitus high-pass", value = "750 Hz")
        put(28, name = "Tinnitus high-pass", value = "1000 Hz")
        put(29, name = "Tinnitus high-pass", value = "1500 Hz")
        put(30, name = "Tinnitus high-pass", value = "2000 Hz")
        put(31, name = "Tinnitus low-pass", value = "Off")
        put(32, name = "Tinnitus low-pass", value = "2000 Hz")
        put(33, name = "Tinnitus low-pass", value = "3000 Hz")
        put(34, name = "Tinnitus low-pass", value = "4000 Hz")
        put(35, name = "Tinnitus low-pass", value = "5000 Hz")
        put(36, name = "Tinnitus low-pass", value = "6000 Hz")
        put(37, name = "Tinnitus low-pass", value = "8000 Hz")
        put(38, name = "Tinnitus sound", value = "Off")
        put(39, 40, 41, 42, 43, 44, name = "Tinnitus sound", value = "Nature (left)")
        put(45, 46, 47, 48, 49, 50, name = "Tinnitus sound", value = "Nature (right)")
        put(51, name = "Wind noise", value = "Off")
        put(52, name = "Wind noise", value = "Mild")
        put(53, name = "Wind noise", value = "Medium")
        put(54, name = "Wind noise", value = "Strong")
        put(55, name = "Dynamic noise", value = "Off")
        put(56, name = "Dynamic noise", value = "Mild")
        put(57, name = "Dynamic noise", value = "Moderate")
        put(58, name = "Dynamic noise", value = "Strong")
    }

    fun decode(id: Int): Feature? = IDS[id]

    fun decodePrograms(blob: ByteArray): List<List<Feature>> {
        val slice = when {
            blob.size % 9 == 0 && blob.size / 9 in 1..9 -> 9
            blob.size % 8 == 0 -> 8
            else -> return emptyList()
        }
        val out = ArrayList<List<Feature>>()
        var i = 0
        while (i + slice <= blob.size) {
            val features = ArrayList<Feature>()
            for (j in 0 until slice) {
                val id = blob[i + j].toInt() and 0xff
                if (id == 0xFF) continue
                decode(id)?.let { features += it }
            }
            out += features
            i += slice
        }
        return out
    }
}

object Tinnitus {
    val VARIATION = 21..24
    val HIGH_PASS = 25..30
    val LOW_PASS = 31..37
    val NATURE = 38..50
    const val NATURE_OFF = 38
    val NATURE_LEFT = 39..44
    val NATURE_RIGHT = 45..50
    const val NATURE_SOUNDS = 6
    const val HIGH_PASS_OFF = 25
    const val LOW_PASS_OFF = 31

    val VARIATION_LABELS = listOf("Off", "Slight", "Medium", "Strong")
    val HIGH_PASS_LABELS = listOf("Off", "500 Hz", "750 Hz", "1 kHz", "1.5 kHz", "2 kHz")
    val LOW_PASS_LABELS = listOf("Off", "2 kHz", "3 kHz", "4 kHz", "5 kHz", "6 kHz", "8 kHz")
    val NATURE_LABELS = listOf(
        "Breaking waves",
        "Calming waves",
        "Ocean surf",
        "Water shore",
        "Creek stream",
        "Rain shower",
    )

    fun programs(flags: ByteArray?, platform: Platform): Set<Int>? {
        if (flags == null || flags.size != platform.criticalAlgoLength) return null
        return (0 until flags.size / 2).filter { (flags[2 * it].toInt() and 0x01) != 0 }.toSet()
    }

    private fun ids(slice: ByteArray) = slice.map { it.toInt() and 0xff }
    private fun slot(slice: ByteArray, range: IntRange): Int? = ids(slice).indexOfFirst { it in range }.takeIf { it >= 0 }
    private fun id(slice: ByteArray, range: IntRange): Int? = slot(slice, range)?.let { slice[it].toInt() and 0xff }

    fun hasVariation(slice: ByteArray?) = slice != null && slot(slice, VARIATION) != null
    fun hasNature(slice: ByteArray?) = slice != null && slot(slice, NATURE) != null
    fun hasRange(slice: ByteArray?) =
        slice != null && slot(slice, HIGH_PASS) != null && slot(slice, LOW_PASS) != null &&
            hasVariation(slice) && hasNature(slice)

    fun any(slice: ByteArray?) = hasVariation(slice) || hasNature(slice) || hasRange(slice)

    fun variation(slice: ByteArray): Int? = id(slice, VARIATION)?.minus(VARIATION.first)
    fun nature(slice: ByteArray): Int? = id(slice, NATURE)?.let(::natureIndex)
    fun highPass(slice: ByteArray): Int? = id(slice, HIGH_PASS)?.minus(HIGH_PASS.first)
    fun lowPass(slice: ByteArray): Int? = id(slice, LOW_PASS)?.minus(LOW_PASS.first)

    fun natureIndex(id: Int): Int = when (id) {
        in NATURE_LEFT -> id - NATURE_LEFT.first
        in NATURE_RIGHT -> id - NATURE_RIGHT.first
        else -> -1
    }

    fun natureId(index: Int, side: Side): Int {
        require(index in 0 until NATURE_SOUNDS)
        return (if (side == Side.LEFT) NATURE_LEFT.first else NATURE_RIGHT.first) + index
    }

    private fun put(slice: ByteArray, range: IntRange, id: Int): Boolean {
        val i = slot(slice, range) ?: return false
        slice[i] = id.toByte()
        return true
    }

    fun withVariation(slice: ByteArray, v: Int): ByteArray? {
        require(v in 0..3)
        val out = slice.copyOf()
        if (!put(out, VARIATION, VARIATION.first + v)) return null
        put(out, NATURE, NATURE_OFF)
        return out
    }

    fun withNature(slice: ByteArray, index: Int, side: Side): ByteArray? {
        val out = slice.copyOf()
        val id = if (index < 0) NATURE_OFF else natureId(index, side)
        return out.takeIf { put(it, NATURE, id) }
    }

    fun withHighPass(slice: ByteArray, h: Int): ByteArray? {
        require(h in 0..5)
        val out = slice.copyOf()
        val hp = HIGH_PASS.first + h
        if (!put(out, HIGH_PASS, hp)) return null
        val lp = id(out, LOW_PASS)
        if (hp == HIGH_PASS_OFF && lp == LOW_PASS_OFF) put(out, LOW_PASS, 37)
        if (hp == 30 && lp == 32) put(out, LOW_PASS, 33)
        return out
    }

    fun withLowPass(slice: ByteArray, l: Int): ByteArray? {
        require(l in 0..6)
        val out = slice.copyOf()
        val lp = LOW_PASS.first + l
        if (!put(out, LOW_PASS, lp)) return null
        val hp = id(out, HIGH_PASS)
        if (lp == LOW_PASS_OFF && hp == HIGH_PASS_OFF) put(out, HIGH_PASS, 26)
        if (lp == 32 && hp == 30) put(out, HIGH_PASS, 29)
        return out
    }

    fun sameFeature(current: Int, target: Int, side: Side): Boolean = when {
        current in VARIATION -> target in VARIATION
        current in HIGH_PASS -> target in HIGH_PASS
        current in LOW_PASS -> target in LOW_PASS
        current in NATURE -> target == NATURE_OFF || target in (if (side == Side.LEFT) NATURE_LEFT else NATURE_RIGHT)
        else -> false
    }

    fun restore(current: ByteArray, fitted: ByteArray, side: Side): ByteArray {
        require(current.size == FeatureSlice.SIZE && fitted.size == FeatureSlice.SIZE)
        val out = current.copyOf()
        for (i in out.indices) {
            val now = current[i].toInt() and 0xff
            val was = fitted[i].toInt() and 0xff
            if (now != was && sameFeature(now, was, side)) out[i] = was.toByte()
        }
        return out
    }
}
