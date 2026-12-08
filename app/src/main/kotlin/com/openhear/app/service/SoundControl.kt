package com.openhear.app.service

import android.content.Context
import com.openhear.app.ble.GnSession
import com.openhear.app.data.PreferencesStore
import com.openhear.protocol.Crypto
import com.openhear.protocol.Eq
import com.openhear.protocol.FeatureSlice
import com.openhear.protocol.Frames
import com.openhear.protocol.GainRecord
import com.openhear.protocol.Handles
import com.openhear.protocol.Melody
import com.openhear.protocol.MixInButtons
import com.openhear.protocol.PriceTier
import com.openhear.protocol.ProgramNames
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import com.openhear.protocol.SoundWriteGuard
import com.openhear.protocol.Tinnitus
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EnhancerControlState(
    val control: SoundEnhancer.Control,
    val positions: List<SoundEnhancer.Position>,
    val selected: SoundEnhancer.Position?,
)

data class TinnitusUiState(
    val showVariation: Boolean,
    val variation: Int?,
    val showNature: Boolean,
    val nature: Int?,
    val showRange: Boolean,
    val highPass: Int?,
    val lowPass: Int?,
    /** False when tinnitus DSP slots exist in handle 36 but handle 19 bit 0 has the generator disabled at fitting. */
    val generatorFittedActive: Boolean = true,
)

sealed class TinnitusChange {
    data class Variation(val value: Int) : TinnitusChange()
    data class Nature(val index: Int) : TinnitusChange()
    data class HighPass(val index: Int) : TinnitusChange()
    data class LowPass(val index: Int) : TinnitusChange()
}

data class SoundUiState(
    val program: Int,
    val eq: Eq,
    val crossoverLow: Int = 3,
    val crossoverHigh: Int = 6,
    val bands: List<Int> = List(10) { 0 },
    val presets: List<SoundPresets.Kind>,
    val active: SoundPresets.Kind? = null,
    val canReset: Boolean = false,
    val busy: Boolean = false,
    val failed: Boolean = false,
    val mixIn: List<MixInButtons.Kind> = emptyList(),
    val activeMixIn: MixInButtons.Kind? = null,
    val enhancer: List<EnhancerControlState> = emptyList(),
    val tinnitus: TinnitusUiState? = null,
    val rawGainHex: String = "",
    val rawFeatureHex: String = "",
)

/**
 * Per-program 3-band EQ, Pro 10-band + crossover controls, quick presets,
 * full DSP Sound Enhancer (Noise Reduction, Impulse Noise, DNR, Speech Focus /
 * unbundled Directionality + Speech Band, Wind Noise), and Tinnitus Sound Generator
 * with optional per-ear targeting (L / R / Both) and full read-back verification.
 */
class SoundControl(
    private val context: Context,
    private val scope: CoroutineScope,
    private val sessions: Map<String, GnSession>,
    private val log: (String) -> Unit,
) {
    private data class AidSound(
        val serial: String,
        val cros: Boolean,
        val tier: PriceTier,
        val inputModes: List<Int>,
        val environments: List<Int>,
        val gain: List<ByteArray>,
        val features: List<ByteArray>,
    )

    private val prefs = context.getSharedPreferences("openhear_sound", Context.MODE_PRIVATE)
    private val appPrefs = PreferencesStore.get(context)
    private val aids = ConcurrentHashMap<String, AidSound>()
    private val rereads = ConcurrentHashMap<String, Job>()
    @Volatile private var busy = false
    @Volatile private var failed = false

    suspend fun onConnect(address: String, session: GnSession, serial: String?, cros: Boolean) {
        if (session.platform?.programSound != true) return
        val key = serial?.takeIf { it.isNotBlank() } ?: address.uppercase()
        val product = runCatching { session.readHandle(Handles.PRODUCT_ID) }.getOrNull()
        val deviceId = runCatching { session.readHandle(Handles.DEVICE_ID) }.getOrNull()
        val tier = PriceTier.fromDeviceId(deviceId).takeIf { it != PriceTier.UNKNOWN } ?: PriceTier.parse(product)
        val modes = runCatching { session.readHandle(Handles.INPUT_MODE).map { it.toInt() and 0xff } }.getOrDefault(emptyList())
        val envs = runCatching { ProgramNames.parseEnvironmentIds(session.readHandle(Handles.ENVIRONMENT_ID)) }.getOrDefault(emptyList())
        val fittedId = runCatching { session.readHandle(Handles.LAST_FITTED_ID) }.getOrNull()
        val gainBlob = runCatching { session.readHandle(Handles.ALL_GAIN_DATA) }.getOrNull()
        val stdBlob = runCatching { session.readHandle(Handles.ALL_STANDARD_FEATURES) }.getOrNull()
        val gain = GainRecord.slices(gainBlob)
        val features = FeatureSlice.slices(stdBlob)

        val idHex = fittedId?.let(Crypto::toSpacedHex) ?: "?"
        val storedId = prefs.getString("fit.$key.id", null)
        if (gainBlob != null && gain.isNotEmpty() && (storedId == null || (fittedId != null && storedId != idHex))) {
            val e = prefs.edit()
                .putString("fit.$key.id", idHex)
                .putString("fit.$key.gain", Crypto.toSpacedHex(gainBlob))
                .putString("fit.$key.std", stdBlob?.let(Crypto::toSpacedHex) ?: "")
            prefs.all.keys.filter { it.startsWith("before.$key.") }.forEach { e.remove(it) }
            e.apply()
            log("$address: saved audiologist fitting snapshot (id=$idHex)")
        }

        val prodDisplay = formatProductId(product)
        log("$address: tier=${tier.label} product=$prodDisplay modes=$modes gainRecords=${gain.size} featureSlices=${features.size}")
        aids[address] = AidSound(key, cros, tier, modes, envs, gain, features)
        OpenHearService.info.update { m ->
            val cur = m[address] ?: AidDeviceInfo()
            m + (address to cur.copy(tier = tier.label, productString = prodDisplay))
        }
        publish()
    }

    private fun formatProductId(raw: ByteArray?): String? {
        if (raw == null || raw.isEmpty()) return null
        val trimmed = raw.dropLastWhile { it.toInt() == 0 }.toByteArray()
        if (trimmed.isEmpty()) return null
        val allPrintable = trimmed.all { b -> val c = b.toInt() and 0xff; c in 0x20..0x7e }
        val looksStructured = allPrintable && trimmed.any { it.toInt().toChar() == '.' || it.toInt().toChar().isLetter() }
        return if (looksStructured) String(trimmed, Charsets.UTF_8).trim()
        else "0x${Crypto.toHex(trimmed)}"
    }

    fun forget(address: String) {
        rereads.remove(address)?.cancel()
        aids.remove(address)
        publish()
    }

    fun programChanged(address: String) {
        publish()
        if (!aids.containsKey(address)) return
        rereads.remove(address)?.cancel()
        rereads[address] = scope.launch {
            delay(750)
            reread(address)
            publish()
        }
    }

    private suspend fun reread(address: String): AidSound? {
        val session = sessions[address] ?: return null
        val aid = aids[address] ?: return null
        val gain = runCatching { GainRecord.slices(session.readHandle(Handles.ALL_GAIN_DATA)) }.getOrNull() ?: return null
        val features = runCatching { FeatureSlice.slices(session.readHandle(Handles.ALL_STANDARD_FEATURES)) }.getOrNull() ?: aid.features
        return aid.copy(gain = gain, features = features).also { aids[address] = it }
    }

    private fun charging(address: String): Boolean =
        Frames.isChargingOrInCase(OpenHearService.ui.value[address]?.hiState)

    private fun tinnitusFlagOn(address: String, program: Int): Boolean =
        OpenHearService.ui.value[address]?.tinnitusPrograms?.contains(program) == true

    private fun sideOf(address: String): Side? = OpenHearService.sides.value[address]
    private fun programOf(address: String): Int? = OpenHearService.ui.value[address]?.program
    private fun proMode(): Boolean = appPrefs.settings.value.proDspMode

    private fun fittedGain(aid: AidSound, program: Int): ByteArray? =
        prefs.getString("fit.${aid.serial}.gain", null)?.let(::unhex)?.let { GainRecord.slices(it).getOrNull(program) }

    private fun fittedSlice(aid: AidSound, program: Int): ByteArray? =
        prefs.getString("fit.${aid.serial}.std", null)?.let(::unhex)?.let { FeatureSlice.slices(it).getOrNull(program) }

    /** True when an aid's live RAM gain & feature slice still match its saved audiologist fitting snapshot. */
    fun isAtFittedBaseline(address: String, program: Int): Boolean {
        val aid = aids[address] ?: return false
        val rec = aid.gain.getOrNull(program) ?: return false
        val fGain = fittedGain(aid, program)
        val slice = aid.features.getOrNull(program)
        val fSlice = fittedSlice(aid, program)
        if (fGain == null && fSlice == null) return false
        val gainMatch = fGain == null || rec.contentEquals(fGain)
        val sliceMatch = fSlice == null || slice == null || slice.contentEquals(fSlice)
        return gainMatch && sliceMatch
    }

    /** True when applying [positions] to [address]'s [program] slice would produce no byte changes. */
    fun matchesEnhancers(address: String, program: Int, positions: List<SoundEnhancer.Position>): Boolean {
        val aid = aids[address] ?: return true
        val slice = aid.features.getOrNull(program) ?: return true
        return applyFeatureBatch(aid, program, slice, positions).contentEquals(slice)
    }

    /** True when applying [crossoverLow]/[crossoverHigh]/[bands] to [address]'s [program] record changes nothing. */
    fun matchesProGain(
        address: String,
        program: Int,
        crossoverLow: Int?,
        crossoverHigh: Int?,
        bands: List<Int>?,
    ): Boolean {
        val aid = aids[address] ?: return true
        val rec = aid.gain.getOrNull(program) ?: return true
        return GainRecord.withPro(rec, crossoverLow = crossoverLow, crossoverHigh = crossoverHigh, bands = bands).contentEquals(rec)
    }

    private fun applyFeatureBatch(
        aid: AidSound,
        program: Int,
        slice: ByteArray,
        positions: List<SoundEnhancer.Position>,
    ): ByteArray {
        val fitted = fittedSlice(aid, program) ?: slice
        val mode = aid.inputModes.getOrNull(program)
        var out = slice.copyOf()
        for (pos in positions) {
            val allowed = when (pos.control) {
                SoundEnhancer.Control.FOCUS -> FeatureSlice.hasSpeechFocus(fitted) && mode in SoundPresets.FOCUS_MODES
                else -> pos in SoundEnhancer.positions(pos.control, fitted, mode, proMode = true)
            }
            if (allowed) out = SoundEnhancer.apply(out, pos, transmitter = aid.cros)
        }
        return out
    }

    fun tinnitusMembers(): List<String> {
        val entries = aids.entries.sortedBy { if (it.value.cros) 1 else 0 }
        val pro = proMode()
        return entries.mapNotNull { (addr, aid) ->
            val p = programOf(addr) ?: return@mapNotNull null
            val slice = aid.features.getOrNull(p) ?: return@mapNotNull null
            if ((tinnitusFlagOn(addr, p) || (pro && Tinnitus.any(slice))) && sideOf(addr) != null) addr else null
        }
    }

    private fun enhancerForAid(aid: AidSound, program: Int, pro: Boolean): List<EnhancerControlState> {
        val slice = aid.features.getOrNull(program) ?: return emptyList()
        val fitted = fittedSlice(aid, program) ?: slice
        val mode = aid.inputModes.getOrNull(program)
        return SoundEnhancer.Control.entries.mapNotNull { c ->
            val positions = SoundEnhancer.positions(c, fitted, mode, proMode = pro)
            if (positions.isEmpty() || SoundEnhancer.idOf(c, slice) == null) return@mapNotNull null
            EnhancerControlState(c, positions, SoundEnhancer.selected(c, slice, proMode = pro))
        }
    }

    private fun tinnitusForAid(address: String, aid: AidSound, program: Int, pro: Boolean): TinnitusUiState? {
        val slice = aid.features.getOrNull(program) ?: return null
        val fittedOn = tinnitusFlagOn(address, program)
        if (!fittedOn && !(pro && Tinnitus.any(slice))) return null
        if (sideOf(address) == null) return null
        val nature = Tinnitus.nature(slice)?.takeIf { it >= 0 }
        return TinnitusUiState(
            showVariation = Tinnitus.hasVariation(slice),
            variation = if (nature == null) Tinnitus.variation(slice) else null,
            showNature = Tinnitus.hasNature(slice),
            nature = nature,
            showRange = Tinnitus.hasRange(slice),
            highPass = Tinnitus.highPass(slice),
            lowPass = Tinnitus.lowPass(slice),
            generatorFittedActive = fittedOn,
        )
    }

    fun publish() {
        runCatching { publishNow() }.onFailure { log("sound publish: ${it.message}") }
    }

    private fun publishNow() {
        val pro = proMode()
        val entries = aids.entries.sortedBy { if (it.value.cros) 1 else 0 }
        val topPresent = entries.any { it.value.tier == PriceTier.TOP }

        OpenHearService.ui.update { m ->
            m.mapValues { (address, st) ->
                val aid = aids[address]
                val program = st.program
                if (aid == null || program == null || program >= aid.gain.size) {
                    if (st.sound == null) st else st.copy(sound = null)
                } else {
                    val record = aid.gain[program]
                    val slice = aid.features.getOrNull(program)
                    val tier = if (topPresent) PriceTier.TOP else aid.tier
                    val apply = SoundPresets.featuresApply(tier) || pro
                    val mode = aid.inputModes.getOrNull(program)
                    val focus = SoundPresets.speechFocusAvailable(tier, slice, mode)
                    val mixIn = MixInButtons.offered(st.streamType)
                    val mixPairs = if (st.micDefault != null && st.volume != null) listOf(st.micDefault to st.volume) else emptyList()
                    val activeMixIn = if (mixIn.isNotEmpty()) MixInButtons.active(mixPairs) else null
                    val presets = when {
                        mixIn.isNotEmpty() -> emptyList()
                        else -> SoundPresets.forStream(st.streamType)
                            ?: SoundPresets.forProgram(aid.environments.getOrNull(program), mode, tier, focus)
                    }
                    val activePreset = SoundPresets.active(
                        presets,
                        listOf(GainRecord.read(record) to slice),
                        SoundPresets.featuresApply(tier),
                    )
                    val fGain = fittedGain(aid, program)
                    val fSlice = fittedSlice(aid, program)
                    val side = sideOf(address)
                    val gainChanged = if (fGain != null) !record.contentEquals(fGain) else GainRecord.read(record) != Eq.FLAT
                    val sliceChanged = apply && slice != null && fSlice != null &&
                        !FeatureSlice.restore(slice, fSlice).contentEquals(slice)
                    val tsgChanged = side != null && slice != null && fSlice != null &&
                        !Tinnitus.restore(slice, fSlice, side).contentEquals(slice)
                    val (cxLo, cxHi) = GainRecord.readCrossover(record)
                    val sound = SoundUiState(
                        program = program,
                        eq = GainRecord.read(record),
                        crossoverLow = cxLo,
                        crossoverHigh = cxHi,
                        bands = GainRecord.readBands(record),
                        presets = presets.map { it.kind },
                        active = activePreset?.kind,
                        canReset = gainChanged || sliceChanged || tsgChanged,
                        busy = busy,
                        failed = failed,
                        mixIn = mixIn,
                        activeMixIn = activeMixIn,
                        enhancer = if (apply) enhancerForAid(aid, program, pro) else emptyList(),
                        tinnitus = tinnitusForAid(address, aid, program, pro),
                        rawGainHex = Crypto.toSpacedHex(record),
                        rawFeatureHex = slice?.let(Crypto::toSpacedHex) ?: "",
                    )
                    if (st.sound == sound) st else st.copy(sound = sound)
                }
            }
        }
    }

    private fun targetMembers(program: Int, targetAddress: String?): List<String> {
        val entries = aids.entries.sortedBy { if (it.value.cros) 1 else 0 }
        return entries
            .filter { (addr, aid) ->
                (targetAddress == null || addr.equals(targetAddress, ignoreCase = true)) &&
                    programOf(addr) == program &&
                    aid.gain.size > program
            }
            .map { it.key }
    }

    private class Target(
        val record: ByteArray,
        val slice: ByteArray?,
        val tinnitus: Boolean = false,
        val proGain: Boolean = false,
        val allowDnrOff: Boolean = false,
    )

    private fun beforeOf(aid: AidSound, program: Int): Pair<ByteArray, ByteArray?>? {
        val raw = prefs.getString("before.${aid.serial}.$program", null) ?: return null
        val parts = raw.split('|')
        val record = unhex(parts[0]).takeIf { it.size == GainRecord.SIZE } ?: return null
        val slice = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let(::unhex)?.takeIf { it.size == FeatureSlice.SIZE }
        return record to slice
    }

    private fun saveBefore(aid: AidSound, program: Int, record: ByteArray, slice: ByteArray?) {
        prefs.edit().putString("before.${aid.serial}.$program", Crypto.toSpacedHex(record) + "|" + (slice?.let(Crypto::toSpacedHex) ?: "")).apply()
    }

    private fun clearBefore(aid: AidSound, program: Int) {
        prefs.edit().remove("before.${aid.serial}.$program").apply()
    }

    suspend fun applyPreset(
        program: Int,
        kind: SoundPresets.Kind,
        targetAddress: String? = null,
        silent: Boolean = false,
    ): Boolean {
        val members = targetMembers(program, targetAddress)
        val leadAddr = members.firstOrNull() ?: return refuse("preset $kind: no aid on P${program + 1}")
        val leadAid = aids[leadAddr] ?: return false
        val tier = if (aids.values.any { it.tier == PriceTier.TOP }) PriceTier.TOP else leadAid.tier
        val mode = leadAid.inputModes.getOrNull(program)
        val st = OpenHearService.ui.value[leadAddr]
        val focus = SoundPresets.speechFocusAvailable(tier, leadAid.features.getOrNull(program), mode)
        val presets = SoundPresets.forStream(st?.streamType)
            ?: SoundPresets.forProgram(leadAid.environments.getOrNull(program), mode, tier, focus)
        val def = presets.firstOrNull { it.kind == kind } ?: return refuse("preset $kind: not offered on P${program + 1}")
        val apply = SoundPresets.featuresApply(tier)
        val activeNow = st?.sound?.active == kind
        val ok = write(if (activeNow) "preset $kind off" else "preset $kind", program, members, silent = silent) { _, aid, record, slice ->
            val before = beforeOf(aid, program)
            if (activeNow) {
                val sliceTarget = if (!apply || slice == null) null
                else (before?.second ?: fittedSlice(aid, program))?.let { FeatureSlice.restore(slice, it) }
                Target(GainRecord.withEq(record, before?.first?.let(GainRecord::read) ?: Eq.FLAT), sliceTarget)
            } else {
                val base = when {
                    st?.sound?.active == null -> (record to slice).also { saveBefore(aid, program, record, slice) }
                    before != null -> before
                    else -> (GainRecord.withEq(record, Eq.FLAT) to (fittedSlice(aid, program) ?: slice))
                        .also { (r, s) -> saveBefore(aid, program, r, s) }
                }
                val sliceTarget = if (!apply || !def.touchesFeatures || slice == null) null
                else FeatureSlice.apply(base.second?.let { FeatureSlice.restore(slice, it) } ?: slice, def.noiseReduction, def.wind, def.focus)
                Target(GainRecord.withEq(record, def.eq), sliceTarget)
            }
        }
        if (ok && activeNow) members.mapNotNull { aids[it] }.forEach { clearBefore(it, program) }
        return ok
    }

    suspend fun setEq(
        program: Int,
        eq: Eq,
        targetAddress: String? = null,
        silent: Boolean = false,
    ): Boolean {
        val members = targetMembers(program, targetAddress)
        return write("eq ${eq.clamped()}", program, members, silent = silent) { _, _, record, _ ->
            Target(GainRecord.withEq(record, eq), null)
        }
    }

    suspend fun setProGain(
        program: Int,
        crossoverLow: Int?,
        crossoverHigh: Int?,
        bands: List<Int>?,
        targetAddress: String? = null,
        silent: Boolean = false,
    ): Boolean {
        val members = targetMembers(program, targetAddress)
        return write("proGain", program, members, silent = silent) { _, _, record, _ ->
            Target(
                record = GainRecord.withPro(record, crossoverLow = crossoverLow, crossoverHigh = crossoverHigh, bands = bands),
                slice = null,
                proGain = true,
            )
        }
    }

    suspend fun reset(program: Int, targetAddress: String? = null): Boolean {
        val members = targetMembers(program, targetAddress)
        val pro = proMode()
        val ok = write("reset", program, members) { address, aid, record, slice ->
            val fGain = fittedGain(aid, program)
            val fSlice = fittedSlice(aid, program)
            val side = sideOf(address)
            var sliceTarget = if (slice != null && fSlice != null) FeatureSlice.restore(slice, fSlice) else null
            if (side != null && slice != null && fSlice != null) {
                sliceTarget = Tinnitus.restore(sliceTarget ?: slice, fSlice, side)
            }
            val gainTarget = fGain?.takeIf { it.size == GainRecord.SIZE } ?: GainRecord.withEq(record, Eq.FLAT)
            Target(gainTarget, sliceTarget, tinnitus = side != null, proGain = true, allowDnrOff = pro)
        }
        if (ok) members.mapNotNull { aids[it] }.forEach { clearBefore(it, program) }
        return ok
    }

    suspend fun setFeature(
        program: Int,
        position: SoundEnhancer.Position,
        targetAddress: String? = null,
        silent: Boolean = false,
    ): Boolean {
        val members = targetMembers(program, targetAddress)
        val allowDnrOff = position == SoundEnhancer.Position.DNR_OFF && proMode()
        return write("enhancer $position", program, members, silent = silent) { _, aid, record, slice ->
            Target(
                record = record,
                slice = slice?.let { SoundEnhancer.apply(it, position, transmitter = aid.cros) },
                allowDnrOff = allowDnrOff,
            )
        }
    }

    /** Apply multiple Sound Enhancer positions in a single verified handle-37 write per aid. */
    suspend fun setFeaturesBatch(
        program: Int,
        positions: List<SoundEnhancer.Position>,
        targetAddress: String? = null,
        silent: Boolean = false,
    ): Boolean {
        if (positions.isEmpty()) return true
        val members = targetMembers(program, targetAddress)
        val allowDnrOff = positions.any { it == SoundEnhancer.Position.DNR_OFF }
        return write("enhancer batch (${positions.size})", program, members, silent = silent) { _, aid, record, slice ->
            Target(
                record = record,
                slice = slice?.let { applyFeatureBatch(aid, program, it, positions) },
                allowDnrOff = allowDnrOff,
            )
        }
    }

    suspend fun setTinnitus(program: Int, change: TinnitusChange, targetAddress: String? = null): Boolean {
        val pro = proMode()
        val members = targetMembers(program, targetAddress).filter { addr ->
            val slice = aids[addr]?.features?.getOrNull(program)
            sideOf(addr) != null && slice != null && (tinnitusFlagOn(addr, program) || (pro && Tinnitus.any(slice)))
        }
        return write("tinnitus $change", program, members) { address, _, record, slice ->
            val side = sideOf(address)
            val target = if (slice == null || side == null) null else when (change) {
                is TinnitusChange.Variation -> Tinnitus.withVariation(slice, change.value)
                is TinnitusChange.Nature -> Tinnitus.withNature(slice, change.index, side)
                is TinnitusChange.HighPass -> Tinnitus.withHighPass(slice, change.index)
                is TinnitusChange.LowPass -> Tinnitus.withLowPass(slice, change.index)
            }
            Target(record, target ?: slice, tinnitus = true)
        }
    }

    suspend fun playChirp(address: String): Boolean {
        val session = sessions[address] ?: return false
        val platform = session.platform ?: return false
        return runCatching {
            session.writeHandle(Handles.MELODY, Melody.confirm(platform))
            true
        }.getOrDefault(false)
    }

    private suspend fun beep(address: String) {
        if (!appPrefs.settings.value.confirmationTone) return
        playChirp(address)
    }

    private fun refuse(msg: String): Boolean {
        log(msg)
        return false
    }

    private suspend fun write(
        label: String,
        program: Int,
        members: List<String>,
        silent: Boolean = false,
        build: (String, AidSound, ByteArray, ByteArray?) -> Target,
    ): Boolean {
        if (members.isEmpty()) return refuse("$label: no aid ready on P${program + 1}")
        members.firstOrNull { charging(it) }?.let {
            log("$it: $label blocked — aid is in charger")
            failed = true
            publish()
            return false
        }
        busy = true
        failed = false
        publish()
        var written = 0
        val changed = ArrayList<String>()
        try {
            for (address in members) {
                val session = sessions[address] ?: continue
                if (session.platform?.programSound != true) continue
                if (charging(address)) { failed = true; return false }
                val p = runCatching { session.readHandle(Handles.ACTIVE_PROGRAM)[0].toInt() and 0xff }.getOrNull()
                if (p != program) continue
                val aid = reread(address) ?: run { failed = true; return false }
                val record = aid.gain.getOrNull(p) ?: continue
                val slice = aid.features.getOrNull(p)
                val t = build(address, aid, record, slice)
                val fitted = fittedSlice(aid, p)
                val tsgSide = if (t.tinnitus) sideOf(address) else null
                val gainAllowed = if (t.proGain) SoundWriteGuard.gainOkPro(record, t.record)
                else SoundWriteGuard.gainOk(record, t.record)
                val featAllowed = t.slice == null || (slice != null && SoundWriteGuard.featuresOk(
                    current = slice,
                    target = t.slice,
                    fitted = fitted,
                    tinnitusSide = tsgSide,
                    allowDnrOff = t.allowDnrOff,
                ))
                if (!gainAllowed || !featAllowed) {
                    log("$address: $label blocked by SoundWriteGuard")
                    failed = true
                    return false
                }
                var sentAny = false
                if (!t.record.contentEquals(record)) {
                    val payload = GainRecord.writeRaw(p, t.record)
                    session.writeHandle(Handles.GAIN_DATA, payload)
                    sentAny = true
                }
                if (t.slice != null && slice != null && !t.slice.contentEquals(slice)) {
                    session.writeHandle(Handles.STANDARD_FEATURES, FeatureSlice.write(p, t.slice))
                    sentAny = true
                }
                if (!sentAny) { written++; continue }
                delay(240)
                val back = reread(address)
                val gainBack = back?.gain?.getOrNull(p)
                val sliceBack = back?.features?.getOrNull(p)
                val gainOk = gainBack?.contentEquals(t.record) == true
                val sliceOk = t.slice == null || sliceBack?.contentEquals(t.slice) == true
                if (!gainOk || !sliceOk) {
                    log("$address: $label P${p + 1} readback mismatch (wanted g=${Crypto.toHex(t.record)} got g=${Crypto.toHex(gainBack)})")
                    failed = true
                    return false
                }
                log("$address: $label P${p + 1} verified")
                if (!aid.cros) changed += address
                written++
            }
            if (written == 0) failed = true
            if (written > 0 && !silent) changed.forEach { beep(it) }
            return written > 0
        } catch (t: Throwable) {
            log("$label failed: ${t.message}")
            failed = true
            return false
        } finally {
            busy = false
            publish()
        }
    }

    companion object {
        fun unhex(s: String): ByteArray =
            s.split(' ').filter { it.isNotBlank() }.mapNotNull { it.toIntOrNull(16)?.toByte() }.toByteArray()
    }
}
