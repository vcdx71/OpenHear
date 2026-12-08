package com.openhear.protocol

object SoundEnhancer {

    enum class Control(val label: String, val proOnly: Boolean = false) {
        NOISE("Noise reduction"),
        IMPULSE("Impulse noise"),
        DNR("Dynamic noise"),
        FOCUS("Speech focus"),
        DIRECTIONALITY("Mic beam (raw)", proOnly = true),
        SPEECH_BAND("Speech band (raw)", proOnly = true),
        WIND("Wind noise"),
    }

    enum class Position(
        val control: Control,
        val label: String,
        val id: Int,
        val band: Int? = null,
        val shows: Set<Int> = setOf(id),
        val proOnly: Boolean = false,
    ) {
        NOISE_OFF(Control.NOISE, "Off", 12),
        NOISE_VERY_MILD(Control.NOISE, "V. mild", 13, proOnly = true),
        NOISE_MILD(Control.NOISE, "Mild", 14, shows = setOf(13, 14)),
        NOISE_MOD_LOW(Control.NOISE, "Mod−", 15, proOnly = true),
        NOISE_MODERATE(Control.NOISE, "Medium", 16, shows = setOf(15, 16)),
        NOISE_CONSIDERABLE(Control.NOISE, "Strong", 17),
        NOISE_STRONG(Control.NOISE, "Max", 18),
        NOISE_AUTO(Control.NOISE, "Auto", 20),

        IMPULSE_OFF(Control.IMPULSE, "Off", 8),
        IMPULSE_MILD(Control.IMPULSE, "Mild", 9),
        IMPULSE_MODERATE(Control.IMPULSE, "Moderate", 10),
        IMPULSE_STRONG(Control.IMPULSE, "Strong", 11),

        DNR_OFF(Control.DNR, "Off", 55, proOnly = true),
        DNR_MODERATE(Control.DNR, "Mild", 56),
        DNR_CONSIDERABLE(Control.DNR, "Moderate", 57),
        DNR_STRONG(Control.DNR, "Strong", 58),

        FOCUS_WIDE(Control.FOCUS, "Wide", Focus.WIDE_MILD.beam, Focus.WIDE_MILD.band),
        FOCUS_MEDIUM(Control.FOCUS, "Medium", Focus.MEDIUM.beam, Focus.MEDIUM.band),
        FOCUS_NARROW(Control.FOCUS, "Narrow", Focus.NARROW.beam, Focus.NARROW.band),
        FOCUS_AUTO(Control.FOCUS, "Auto", Focus.AUTO.beam, Focus.AUTO.band),

        DIR_NARROW(Control.DIRECTIONALITY, "Narrow", 4, proOnly = true),
        DIR_MEDIUM(Control.DIRECTIONALITY, "Medium", 5, proOnly = true),
        DIR_WIDE(Control.DIRECTIONALITY, "Wide", 6, proOnly = true),
        DIR_DYNAMIC(Control.DIRECTIONALITY, "Dynamic", 7, proOnly = true),

        BAND_LOW(Control.SPEECH_BAND, "Low", 3, proOnly = true),
        BAND_MILD(Control.SPEECH_BAND, "Mild", 2, proOnly = true),
        BAND_MEDIUM(Control.SPEECH_BAND, "Medium", 1, proOnly = true),
        BAND_HIGH(Control.SPEECH_BAND, "High", 0, proOnly = true),

        WIND_OFF(Control.WIND, "Off", 51),
        WIND_MILD(Control.WIND, "Mild", 52),
        WIND_MEDIUM(Control.WIND, "Medium", 53),
        WIND_STRONG(Control.WIND, "Strong", 54),
    }

    private val NOISE_SLOT = 12..20
    private fun ids(slice: ByteArray) = slice.map { it.toInt() and 0xff }
    private fun first(slice: ByteArray, range: IntRange): Int? = ids(slice).firstOrNull { it in range }

    fun idOf(control: Control, slice: ByteArray?): Int? {
        if (slice == null) return null
        return when (control) {
            Control.NOISE -> first(slice, NOISE_SLOT)
            Control.IMPULSE -> first(slice, FeatureSlice.IMPULSE)
            Control.DNR -> first(slice, FeatureSlice.DNR)
            Control.FOCUS -> FeatureSlice.focus(slice)?.first
            Control.DIRECTIONALITY -> first(slice, FeatureSlice.DIRECTIONALITY)
            Control.SPEECH_BAND -> first(slice, FeatureSlice.SPEECH_BAND)
            Control.WIND -> first(slice, FeatureSlice.WIND)
        }
    }

    fun positions(control: Control, fitted: ByteArray?, inputMode: Int?, proMode: Boolean = false): List<Position> {
        if (fitted == null) return emptyList()
        if (control.proOnly && !proMode) return emptyList()
        val of = Position.entries.filter { it.control == control && (proMode || !it.proOnly) }
        return when (control) {
            Control.NOISE -> when (idOf(control, fitted)) {
                null, FeatureSlice.NOISE_REDUCTION_DISABLED -> emptyList()
                FeatureSlice.NOISE_REDUCTION_AUTO -> of
                else -> of - Position.NOISE_AUTO
            }
            Control.FOCUS -> if (!proMode && FeatureSlice.hasSpeechFocus(fitted) && inputMode in SoundPresets.FOCUS_MODES) of else emptyList()
            else -> if (idOf(control, fitted) != null) of else emptyList()
        }
    }

    fun selected(control: Control, slice: ByteArray?, proMode: Boolean = false): Position? {
        val id = idOf(control, slice) ?: return null
        if (proMode) {
            return Position.entries.firstOrNull { it.control == control && it.id == id }
        }
        return Position.entries.firstOrNull { it.control == control && !it.proOnly && id in it.shows }
    }

    fun apply(slice: ByteArray, position: Position, transmitter: Boolean = false): ByteArray {
        require(slice.size == FeatureSlice.SIZE)
        val out = slice.copyOf()
        val ids = ids(slice)
        fun replace(range: IntRange, id: Int) {
            val i = ids.indexOfFirst { it in range }
            if (i >= 0) out[i] = id.toByte()
        }
        when (position.control) {
            Control.NOISE -> {
                val now = first(slice, NOISE_SLOT) ?: return out
                if (now == FeatureSlice.NOISE_REDUCTION_DISABLED) return out
                if (transmitter && now in FeatureSlice.NOISE_REDUCTION_FIXED) return out
                replace(NOISE_SLOT, position.id)
            }
            Control.IMPULSE -> replace(FeatureSlice.IMPULSE, position.id)
            Control.DNR -> replace(FeatureSlice.DNR, position.id)
            Control.FOCUS -> {
                if (!FeatureSlice.hasSpeechFocus(slice)) return out
                replace(FeatureSlice.DIRECTIONALITY, position.id)
                replace(FeatureSlice.SPEECH_BAND, position.band!!)
            }
            Control.DIRECTIONALITY -> replace(FeatureSlice.DIRECTIONALITY, position.id)
            Control.SPEECH_BAND -> replace(FeatureSlice.SPEECH_BAND, position.id)
            Control.WIND -> replace(FeatureSlice.WIND, position.id)
        }
        return out
    }

    fun fittedEqual(control: Control, a: ByteArray?, b: ByteArray?): Boolean {
        if (a == null || b == null) return false
        if (control == Control.FOCUS) return FeatureSlice.focus(a) != null && FeatureSlice.focus(a) == FeatureSlice.focus(b)
        val x = idOf(control, a) ?: return false
        return x == idOf(control, b)
    }
}

object SoundPresets {

    enum class Kind(val label: String, val shortLabel: String) {
        NOISE_FILTER("Noise filter", "Noise"),
        SPEECH_CLARITY("Speech clarity", "Clarity"),
        SPEECH_FOCUS("Speech focus", "Focus"),
        HEAR_EVERYONE("Hear everyone", "All"),
        BASS_BOOST("Bass boost", "Bass+"),
        TREBLE_BOOST("Treble boost", "Treble+"),
    }

    enum class Tiers { ALL, NOT_BUDGET, TOP_ONLY }
    enum class FocusRule { ANY, NEEDS_FOCUS, NEEDS_NO_FOCUS }

    data class Preset(
        val kind: Kind,
        val eq: Eq,
        val noiseReduction: Int? = null,
        val focus: Focus? = null,
        val wind: Int? = null,
        val tiers: Tiers = Tiers.ALL,
        val focusRule: FocusRule = FocusRule.ANY,
    ) {
        val touchesFeatures: Boolean get() = noiseReduction != null || focus != null || wind != null
    }

    private const val NR_OFF = 12
    private const val NR_MILD = 14
    private const val NR_STRONG = 17
    private const val NR_VERY_STRONG = 18
    private const val WIND_MILD = 52
    private const val WIND_STRONG = 54

    private val noiseFilter = Preset(Kind.NOISE_FILTER, Eq(-5, -5, -5), NR_VERY_STRONG, Focus.NARROW, WIND_STRONG)
    private val clarity = Preset(Kind.SPEECH_CLARITY, Eq(-2, 4, 5), NR_VERY_STRONG, Focus.NARROW, WIND_STRONG)
    private val crowdFocus = Preset(
        Kind.SPEECH_FOCUS, Eq(-2, 3, 5), NR_VERY_STRONG, Focus.NARROW, WIND_STRONG,
        tiers = Tiers.TOP_ONLY, focusRule = FocusRule.NEEDS_FOCUS,
    )
    private val crowdClarity = Preset(
        Kind.SPEECH_CLARITY, Eq(-2, 3, 5), NR_VERY_STRONG, null, WIND_STRONG,
        focusRule = FocusRule.NEEDS_NO_FOCUS,
    )
    private val everyone = Preset(Kind.HEAR_EVERYONE, Eq(5, 5, 5), NR_MILD, Focus.WIDE_LOW, WIND_MILD)
    private val bass = Preset(Kind.BASS_BOOST, Eq(6, 0, -6))
    private val treble = Preset(Kind.TREBLE_BOOST, Eq(-6, 0, 6))
    private val coilBass = Preset(Kind.BASS_BOOST, Eq(6, 0, -6), NR_OFF, null, WIND_MILD)
    private val coilTreble = Preset(Kind.TREBLE_BOOST, Eq(-6, 0, 6), NR_VERY_STRONG, null, WIND_STRONG)
    private val beamNoiseFilter = Preset(Kind.NOISE_FILTER, Eq(0, -3, -3), NR_VERY_STRONG, tiers = Tiers.NOT_BUDGET)
    private val beamClarity = Preset(Kind.SPEECH_CLARITY, Eq(3, 3, 3), NR_STRONG, tiers = Tiers.NOT_BUDGET)

    private val everyday = listOf(noiseFilter, clarity)
    private val crowd = listOf(noiseFilter, crowdFocus, crowdClarity, everyone)
    private val tone = listOf(bass, treble)
    private val coil = listOf(coilBass, coilTreble)
    private val beam = listOf(beamNoiseFilter, beamClarity)

    val BEAMFORMER_MODES = setOf(28, 37, 38)
    val FOCUS_MODES = setOf(10, 11)

    private fun candidates(environmentId: Int, inputMode: Int?): List<Preset> = when (environmentId) {
        1, 13 -> everyday
        2, 12, 52 -> crowd
        15 -> if (inputMode in BEAMFORMER_MODES) beam else crowd
        3, 9, 50 -> tone
        4, 51 -> everyday
        5, 100 -> everyday
        6, 7 -> coil
        110, 111, 120, 121 -> tone
        else -> emptyList()
    }

    fun forStream(streamType: Int?): List<Preset>? =
        if (StreamRules.mixIn(streamType) in 3..4) tone else null

    private fun tierAllows(tiers: Tiers, tier: PriceTier) = when (tiers) {
        Tiers.ALL -> true
        Tiers.NOT_BUDGET -> tier != PriceTier.BUDGET
        Tiers.TOP_ONLY -> tier == PriceTier.TOP
    }

    fun speechFocusAvailable(tier: PriceTier, slice: ByteArray?, inputMode: Int?): Boolean =
        tier == PriceTier.TOP && FeatureSlice.hasSpeechFocus(slice) && inputMode in FOCUS_MODES

    fun forProgram(environmentId: Int?, inputMode: Int?, tier: PriceTier, speechFocus: Boolean): List<Preset> {
        val env = environmentId ?: return emptyList()
        return candidates(env, inputMode).filter { p ->
            tierAllows(p.tiers, tier) && when (p.focusRule) {
                FocusRule.ANY -> true
                FocusRule.NEEDS_FOCUS -> speechFocus
                FocusRule.NEEDS_NO_FOCUS -> !speechFocus
            }
        }
    }

    fun featuresApply(tier: PriceTier): Boolean = tier == PriceTier.TOP

    fun matches(preset: Preset, eq: Eq, slice: ByteArray?, featuresApply: Boolean): Boolean {
        if (eq != preset.eq) return false
        if (!featuresApply || slice == null) return true
        preset.noiseReduction?.let { want -> FeatureSlice.noiseReduction(slice)?.let { if (it != want) return false } }
        preset.wind?.let { want -> FeatureSlice.wind(slice)?.let { if (it != want) return false } }
        preset.focus?.let { want -> FeatureSlice.focus(slice)?.let { if (it != want.beam to want.band) return false } }
        return true
    }

    fun active(presets: List<Preset>, aids: List<Pair<Eq, ByteArray?>>, featuresApply: Boolean): Preset? {
        if (aids.isEmpty()) return null
        return presets.lastOrNull { p -> aids.all { (eq, slice) -> matches(p, eq, slice, featuresApply) } }
    }
}
