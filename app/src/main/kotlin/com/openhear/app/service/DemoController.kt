package com.openhear.app.service

import com.openhear.app.data.BatterySampleRow
import com.openhear.app.data.ConnectionEventRow
import com.openhear.app.data.FavoriteScene
import com.openhear.app.data.ProgramUsageRow
import com.openhear.app.data.SceneApplyProgress
import com.openhear.app.data.ScenePart
import com.openhear.app.data.ScenePartStatus
import com.openhear.protocol.Eq
import com.openhear.protocol.MixInButtons
import com.openhear.protocol.ReceiverCheck
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import com.openhear.protocol.StandardFeatures
import com.openhear.protocol.StreamVolume
import kotlin.math.sin
import kotlinx.coroutines.flow.update

/**
 * Interactive local simulation of a paired ReSound Vivia 9 (GN Protocol 5.1) pair
 * so every phone & Wear OS screen can be previewed and verified before the one-time boot bond.
 */
object DemoController {
    const val LEFT_ADDR = "DEMO:00:00:00:22:BD"
    const val RIGHT_ADDR = "DEMO:00:00:00:EE:07"

    private var activeProgram = 0
    private var leftVol = 170
    private var rightVol = 170
    private var leftLastAudible = 170
    private var rightLastAudible = 170
    private var streamVol = 160
    private var streamLastAudible = 160
    private var streamType = 0
    private var tapBits = 0x0303 // program + call tap allowed & enabled
    private var eq = Eq(0, 1, 2)
    private var cxLow = 3
    private var cxHigh = 6
    private var bands = MutableList(10) { 0 }
    private var activePreset: SoundPresets.Kind? = null
    private var activeMixIn: MixInButtons.Kind? = null
    private var noisePos = SoundEnhancer.Position.NOISE_AUTO
    private var impulsePos = SoundEnhancer.Position.IMPULSE_MILD
    private var dnrPos = SoundEnhancer.Position.DNR_MODERATE
    private var focusPos = SoundEnhancer.Position.FOCUS_AUTO
    private var dirPos = SoundEnhancer.Position.DIR_DYNAMIC
    private var bandPos = SoundEnhancer.Position.BAND_LOW
    private var windPos = SoundEnhancer.Position.WIND_MILD
    private var tsgVariation: Int? = 1
    private var tsgNature: Int? = null
    private var tsgHighPass = 1
    private var tsgLowPass = 5
    private var tickCounter = 0

    private val programs = listOf(
        0 to "All-Around",
        1 to "Hear in Noise",
        2 to "Music",
        3 to "Outdoor",
    )
    private val environments = listOf(1, 15, 3, 4)

    fun activate() {
        OpenHearService.sides.value = mapOf(LEFT_ADDR to Side.LEFT, RIGHT_ADDR to Side.RIGHT)
        OpenHearService.info.value = mapOf(
            LEFT_ADDR to AidDeviceInfo(
                manufacturer = "GN Hearing A/S",
                model = "ReSound Vivia 9 RIE",
                firmware = "4.12.0.8421",
                hardware = "Rev C",
                serial = "2614908112",
                protocolLabel = "GN Protocol 5.1",
                tier = "Top",
                productString = "RS.Vivia.Top.60",
                readOnly = false,
            ),
            RIGHT_ADDR to AidDeviceInfo(
                manufacturer = "GN Hearing A/S",
                model = "ReSound Vivia 9 RIE",
                firmware = "4.12.0.8421",
                hardware = "Rev C",
                serial = "2614908113",
                protocolLabel = "GN Protocol 5.1",
                tier = "Top",
                productString = "RS.Vivia.Top.60",
                readOnly = false,
            ),
        )
        OpenHearService.links.value = mapOf(
            LEFT_ADDR to LinkState(LinkPhase.LINKED, "Demo · GN Protocol 5.1"),
            RIGHT_ADDR to LinkState(LinkPhase.LINKED, "Demo · GN Protocol 5.1"),
        )
        OpenHearService.connected.value = 2
        publish()
    }

    fun deactivate() {
        if (OpenHearService.links.value.keys.any { it.startsWith("DEMO:") }) {
            OpenHearService.links.value = emptyMap()
            OpenHearService.ui.value = emptyMap()
            OpenHearService.info.value = emptyMap()
            OpenHearService.sides.value = emptyMap()
            OpenHearService.connected.value = 0
        }
    }

    fun toggleSimulatedStream() {
        streamType = when (streamType) {
            0 -> 1 // LE Audio stream
            1 -> 3 // TV Streamer
            3 -> 5 // Auracast broadcast
            else -> 0
        }
        activeMixIn = null
        publish()
    }

    fun pulseRssi() {
        tickCounter++
        publish()
    }

    fun handle(cmd: Cmd) {
        when (cmd) {
            is Cmd.SelectProgram -> {
                activeProgram = cmd.index.coerceIn(0, programs.lastIndex)
                activePreset = null
                eq = when (activeProgram) {
                    1 -> Eq(-1, 3, 4)
                    2 -> Eq(2, 0, 1)
                    3 -> Eq(-2, 1, 1)
                    else -> Eq.FLAT
                }
            }
            is Cmd.SelectProgramAll -> {
                activeProgram = cmd.index.coerceIn(0, programs.lastIndex)
                activePreset = null
            }
            is Cmd.NextProgram -> {
                activeProgram = (activeProgram + 1) % programs.size
                activePreset = null
            }
            is Cmd.SetVolume -> {
                val v = cmd.value.coerceIn(0, 255)
                if (cmd.address == LEFT_ADDR) {
                    if (leftVol > 0) leftLastAudible = leftVol
                    leftVol = v
                } else {
                    if (rightVol > 0) rightLastAudible = rightVol
                    rightVol = v
                }
            }
            is Cmd.SetVolumeStepAll -> {
                val v = StreamVolume.attenuationOf(cmd.step)
                leftVol = v; rightVol = v
                leftLastAudible = v; rightLastAudible = v
            }
            is Cmd.VolumeAll -> {
                val lb = if (leftVol == 0) leftLastAudible else leftVol
                val rb = if (rightVol == 0) rightLastAudible else rightVol
                leftVol = StreamVolume.stepped(lb, cmd.steps, 170)
                rightVol = StreamVolume.stepped(rb, cmd.steps, 170)
                leftLastAudible = leftVol
                rightLastAudible = rightVol
            }
            is Cmd.Mute -> {
                when (cmd.address) {
                    LEFT_ADDR -> {
                        val m = cmd.on ?: (leftVol > 0)
                        if (m) { if (leftVol > 0) leftLastAudible = leftVol; leftVol = 0 } else leftVol = leftLastAudible
                    }
                    RIGHT_ADDR -> {
                        val m = cmd.on ?: (rightVol > 0)
                        if (m) { if (rightVol > 0) rightLastAudible = rightVol; rightVol = 0 } else rightVol = rightLastAudible
                    }
                    else -> {
                        val m = cmd.on ?: (leftVol > 0 || rightVol > 0)
                        if (m) {
                            if (leftVol > 0) leftLastAudible = leftVol
                            if (rightVol > 0) rightLastAudible = rightVol
                            leftVol = 0; rightVol = 0
                        } else {
                            leftVol = leftLastAudible; rightVol = rightLastAudible
                        }
                    }
                }
            }
            is Cmd.SoundPreset -> {
                if (activePreset == cmd.kind) {
                    activePreset = null
                    eq = Eq.FLAT
                } else {
                    activePreset = cmd.kind
                    eq = when (cmd.kind) {
                        SoundPresets.Kind.NOISE_FILTER -> Eq(-5, -5, -5)
                        SoundPresets.Kind.SPEECH_CLARITY -> Eq(-2, 4, 5)
                        SoundPresets.Kind.SPEECH_FOCUS -> Eq(-2, 3, 5)
                        SoundPresets.Kind.HEAR_EVERYONE -> Eq(5, 5, 5)
                        SoundPresets.Kind.BASS_BOOST -> Eq(6, 0, -6)
                        SoundPresets.Kind.TREBLE_BOOST -> Eq(-6, 0, 6)
                    }
                }
            }
            is Cmd.SoundEq -> {
                eq = cmd.eq.clamped()
                activePreset = null
            }
            is Cmd.SoundProGain -> {
                cmd.crossoverLow?.let { cxLow = it.coerceIn(0, 7) }
                cmd.crossoverHigh?.let { cxHigh = it.coerceIn(0, 7) }
                cmd.bands?.takeIf { it.size == 10 }?.let { bands = it.map { b -> b.coerceIn(-6, 6) }.toMutableList() }
            }
            is Cmd.SoundReset -> {
                eq = Eq.FLAT
                cxLow = 3; cxHigh = 6; bands = MutableList(10) { 0 }
                activePreset = null
                noisePos = SoundEnhancer.Position.NOISE_AUTO
                impulsePos = SoundEnhancer.Position.IMPULSE_MILD
                dnrPos = SoundEnhancer.Position.DNR_MODERATE
                focusPos = SoundEnhancer.Position.FOCUS_AUTO
                dirPos = SoundEnhancer.Position.DIR_DYNAMIC
                bandPos = SoundEnhancer.Position.BAND_LOW
                windPos = SoundEnhancer.Position.WIND_MILD
                tsgVariation = 1; tsgNature = null; tsgHighPass = 1; tsgLowPass = 5
            }
            is Cmd.SoundFeature -> {
                when (cmd.position.control) {
                    SoundEnhancer.Control.NOISE -> noisePos = cmd.position
                    SoundEnhancer.Control.IMPULSE -> impulsePos = cmd.position
                    SoundEnhancer.Control.DNR -> dnrPos = cmd.position
                    SoundEnhancer.Control.FOCUS -> focusPos = cmd.position
                    SoundEnhancer.Control.DIRECTIONALITY -> dirPos = cmd.position
                    SoundEnhancer.Control.SPEECH_BAND -> bandPos = cmd.position
                    SoundEnhancer.Control.WIND -> windPos = cmd.position
                }
            }
            is Cmd.Chirp -> OpenHearService.addLog("demo: chirp sent (${cmd.side?.label ?: "both"} ×${cmd.repeat})")
            is Cmd.TinnitusSet -> when (val ch = cmd.change) {
                is TinnitusChange.Variation -> { tsgVariation = ch.value; tsgNature = null }
                is TinnitusChange.Nature -> {
                    tsgNature = ch.index.takeIf { it >= 0 }
                    if (tsgNature != null) tsgVariation = null else tsgVariation = 0
                }
                is TinnitusChange.HighPass -> {
                    tsgHighPass = ch.index
                    if (tsgHighPass == 0 && tsgLowPass == 0) tsgLowPass = 6
                    if (tsgHighPass == 5 && tsgLowPass == 1) tsgLowPass = 2
                }
                is TinnitusChange.LowPass -> {
                    tsgLowPass = ch.index
                    if (tsgLowPass == 0 && tsgHighPass == 0) tsgHighPass = 1
                    if (tsgLowPass == 1 && tsgHighPass == 5) tsgHighPass = 4
                }
            }
            is Cmd.StreamLevel -> {
                streamVol = cmd.value.coerceIn(0, 255)
                if (streamVol > 0) streamLastAudible = streamVol
            }
            is Cmd.StreamMute -> {
                streamVol = if (cmd.on) 0 else streamLastAudible
            }
            is Cmd.MixIn -> {
                activeMixIn = if (activeMixIn == cmd.kind) null else cmd.kind
                val v = activeMixIn?.let { MixInButtons.attenuation(it, 170) } ?: 170
                leftVol = v; rightVol = v
            }
            is Cmd.Tap -> {
                cmd.program?.let { tapBits = if (it) tapBits or 0x0001 else tapBits and 0x0001.inv() }
                cmd.calls?.let { tapBits = if (it) tapBits or 0x0002 else tapBits and 0x0002.inv() }
            }
            is Cmd.RefreshRssi -> tickCounter++
            is Cmd.ApplyScene -> applyScene(cmd.scene)
            else -> Unit
        }
        publish()
    }

    private fun applyScene(s: FavoriteScene) {
        s.program?.let { activeProgram = it.coerceIn(0, programs.lastIndex) }
        s.leftVolumeRaw?.let { leftVol = it; if (it > 0) leftLastAudible = it }
        s.rightVolumeRaw?.let { rightVol = it; if (it > 0) rightLastAudible = it }
        s.streamVolumeRaw?.let { streamVol = it }
        activePreset = s.presetOrNull()
        s.eqOrNull()?.let { eq = it.clamped() }
        s.enhancerOrEmpty().forEach { pos ->
            when (pos.control) {
                SoundEnhancer.Control.NOISE -> noisePos = pos
                SoundEnhancer.Control.IMPULSE -> impulsePos = pos
                SoundEnhancer.Control.DNR -> dnrPos = pos
                SoundEnhancer.Control.FOCUS -> focusPos = pos
                SoundEnhancer.Control.DIRECTIONALITY -> dirPos = pos
                SoundEnhancer.Control.SPEECH_BAND -> bandPos = pos
                SoundEnhancer.Control.WIND -> windPos = pos
            }
        }
        s.tinnitusVariation?.let { tsgVariation = it; tsgNature = null }
        s.tinnitusNature?.let { tsgNature = it.takeIf { n -> n >= 0 } }
        s.tinnitusHighPass?.let { tsgHighPass = it }
        s.tinnitusLowPass?.let { tsgLowPass = it }
        OpenHearService.sceneProgress.value = SceneApplyProgress(
            sceneId = s.id,
            sceneName = s.name,
            running = false,
            current = null,
            results = mapOf(
                ScenePart.PROGRAM to ScenePartStatus.DONE,
                ScenePart.VOLUME to if (s.leftVolumeRaw != null || s.rightVolumeRaw != null) ScenePartStatus.DONE else ScenePartStatus.SKIPPED,
                ScenePart.SOUND to if (s.presetName != null || s.eqOrNull() != null) ScenePartStatus.DONE else ScenePartStatus.SKIPPED,
                ScenePart.ENHANCER to if (s.enhancerPositions.isNotEmpty()) ScenePartStatus.DONE else ScenePartStatus.SKIPPED,
            ),
            finishedAtMs = System.currentTimeMillis(),
        )
    }

    private fun publish() {
        val leftRssi = (-58 + (sin(tickCounter * 0.7) * 9).toInt()).coerceIn(-90, -38)
        val rightRssi = (-51 + (sin(tickCounter * 0.5 + 1.4) * 6).toInt()).coerceIn(-90, -38)
        val presets = when {
            streamType in setOf(1, 5) -> emptyList()
            streamType == 3 -> listOf(SoundPresets.Kind.BASS_BOOST, SoundPresets.Kind.TREBLE_BOOST)
            activeProgram == 1 -> listOf(SoundPresets.Kind.NOISE_FILTER, SoundPresets.Kind.SPEECH_FOCUS, SoundPresets.Kind.HEAR_EVERYONE)
            activeProgram == 2 -> listOf(SoundPresets.Kind.BASS_BOOST, SoundPresets.Kind.TREBLE_BOOST)
            else -> listOf(SoundPresets.Kind.NOISE_FILTER, SoundPresets.Kind.SPEECH_CLARITY)
        }
        val mixIn = if (streamType in setOf(1, 5)) listOf(MixInButtons.Kind.FOCUS, MixInButtons.Kind.HEAR_ALL) else emptyList()
        val canReset = eq != Eq.FLAT || activePreset != null || noisePos != SoundEnhancer.Position.NOISE_AUTO || windPos != SoundEnhancer.Position.WIND_MILD || tsgNature != null
        val sound = SoundUiState(
            program = activeProgram,
            eq = eq,
            crossoverLow = cxLow,
            crossoverHigh = cxHigh,
            bands = bands.toList(),
            presets = presets,
            active = activePreset,
            canReset = canReset,
            mixIn = mixIn,
            activeMixIn = activeMixIn,
            enhancer = listOf(
                EnhancerControlState(SoundEnhancer.Control.NOISE, SoundEnhancer.Position.entries.filter { it.control == SoundEnhancer.Control.NOISE }, noisePos),
                EnhancerControlState(SoundEnhancer.Control.IMPULSE, SoundEnhancer.Position.entries.filter { it.control == SoundEnhancer.Control.IMPULSE }, impulsePos),
                EnhancerControlState(SoundEnhancer.Control.DNR, SoundEnhancer.Position.entries.filter { it.control == SoundEnhancer.Control.DNR }, dnrPos),
                EnhancerControlState(SoundEnhancer.Control.DIRECTIONALITY, SoundEnhancer.Position.entries.filter { it.control == SoundEnhancer.Control.DIRECTIONALITY }, dirPos),
                EnhancerControlState(SoundEnhancer.Control.SPEECH_BAND, SoundEnhancer.Position.entries.filter { it.control == SoundEnhancer.Control.SPEECH_BAND }, bandPos),
                EnhancerControlState(SoundEnhancer.Control.WIND, SoundEnhancer.Position.entries.filter { it.control == SoundEnhancer.Control.WIND }, windPos),
            ),
            tinnitus = TinnitusUiState(
                showVariation = true,
                variation = tsgVariation,
                showNature = true,
                nature = tsgNature,
                showRange = true,
                highPass = tsgHighPass,
                lowPass = tsgLowPass,
            ),
        )
        val rie = ReceiverCheck.Status(
            version = 2,
            flags = 0x07,
            current = ReceiverCheck.Record(0x21, 1, 1, 2, 1, 9001234L),
            fitted = ReceiverCheck.Record(0x21, 1, 1, 2, 1, 9001234L),
        )
        val feats = listOf(
            StandardFeatures.Feature("Noise reduction", noisePos.label),
            StandardFeatures.Feature("Dynamic noise", dnrPos.label),
            StandardFeatures.Feature("Speech focus", focusPos.label),
            StandardFeatures.Feature("Wind noise", windPos.label),
            StandardFeatures.Feature("Impulse noise", "Moderate"),
        )
        val now = System.currentTimeMillis()
        OpenHearService.ui.value = mapOf(
            LEFT_ADDR to AidUiState(
                batteryCoarse = 8,
                batteryExact = 84,
                estimatedHoursLeft = 18.4f,
                hiState = 0x00,
                program = activeProgram,
                programName = programs[activeProgram].second,
                programs = programs,
                volume = leftVol,
                tap = tapBits,
                streamStatus = if (streamType != 0) 4 else 0,
                streamType = streamType,
                rssi = leftRssi,
                features = feats,
                confirmedAt = now,
                sound = sound,
                streamControl = true,
                streamAttenuation = streamVol,
                micDefault = 170,
                streamDefault = 160,
                environments = environments,
                tinnitusPrograms = setOf(0, 1, 2, 3),
                receiver = rie,
            ),
            RIGHT_ADDR to AidUiState(
                batteryCoarse = 8,
                batteryExact = 79,
                estimatedHoursLeft = 17.1f,
                hiState = 0x00,
                program = activeProgram,
                programName = programs[activeProgram].second,
                programs = programs,
                volume = rightVol,
                tap = tapBits,
                streamStatus = if (streamType != 0) 4 else 0,
                streamType = streamType,
                rssi = rightRssi,
                features = feats,
                confirmedAt = now,
                sound = sound,
                streamControl = true,
                streamAttenuation = streamVol,
                micDefault = 170,
                streamDefault = 160,
                environments = environments,
                tinnitusPrograms = setOf(0, 1, 2, 3),
                receiver = rie,
            ),
        )
    }

    fun demoBatteryHistory(): List<BatterySampleRow> {
        val now = System.currentTimeMillis()
        val list = mutableListOf<BatterySampleRow>()
        for (h in 10 downTo 0) {
            val ts = now - h * 3_600_000L
            list += BatterySampleRow(ts, "LEFT", LEFT_ADDR, (100 - h * 1.6f).toInt().coerceIn(20, 100), null, false, false)
            list += BatterySampleRow(ts, "RIGHT", RIGHT_ADDR, (100 - h * 2.1f).toInt().coerceIn(20, 100), null, false, false)
        }
        return list.mapIndexed { idx, row ->
            // Invert so newest is lowest
            val ageIdx = idx / 2
            val isLeft = row.side == "LEFT"
            val pct = if (isLeft) 100 - (ageIdx * 16) / 10 else 100 - (ageIdx * 21) / 10
            row.copy(percent = pct.coerceIn(10, 100))
        }
    }

    fun demoProgramUsage(): List<ProgramUsageRow> = listOf(
        ProgramUsageRow(0, "All-Around", 412),
        ProgramUsageRow(1, "Hear in Noise", 96),
        ProgramUsageRow(2, "Music", 58),
        ProgramUsageRow(3, "Outdoor", 34),
    )

    fun demoConnectionEvents(): List<ConnectionEventRow> {
        val now = System.currentTimeMillis()
        return listOf(
            ConnectionEventRow(1, now - 14 * 60_000L, "LEFT", LEFT_ADDR, "CONNECTED", 0, "Reconnected (direct)"),
            ConnectionEventRow(2, now - 14 * 60_000L - 2_000L, "LEFT", LEFT_ADDR, "DISCONNECTED", 8, "Supervision timeout (status 8)"),
            ConnectionEventRow(3, now - 68 * 60_000L, "LEFT", LEFT_ADDR, "CONNECTED", 0, "Reconnected (direct)"),
            ConnectionEventRow(4, now - 68 * 60_000L - 1_500L, "LEFT", LEFT_ADDR, "DISCONNECTED", 8, "Supervision timeout (status 8)"),
            ConnectionEventRow(5, now - 320 * 60_000L, "RIGHT", RIGHT_ADDR, "CONNECTED", 0, "Session bond ok"),
            ConnectionEventRow(6, now - 320 * 60_000L, "LEFT", LEFT_ADDR, "CONNECTED", 0, "Session bond ok"),
        )
    }
}
