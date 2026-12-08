package com.openhear.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NoiseControlOff
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openhear.app.data.PreferencesStore
import com.openhear.app.extras.LiveListenEngine
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.TinnitusChange
import com.openhear.app.ui.components.DbMeterBar
import com.openhear.app.ui.components.EqCurveCanvas
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.components.StepVolumeRow
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Eq
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import com.openhear.protocol.StreamVolume
import com.openhear.protocol.Tinnitus
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundScreen(
    onRequestMicPermission: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val infoMap by OpenHearService.info.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()

    val leftAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == com.openhear.protocol.Side.LEFT }
    val rightAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == com.openhear.protocol.Side.RIGHT }
    // 0 = Both, 1 = Left only, 2 = Right only
    var earScope by remember { mutableIntStateOf(0) }
    var show10Band by remember { mutableStateOf(false) }

    val targetAddress: String? = when (earScope) {
        1 -> leftAddr
        2 -> rightAddr
        else -> null
    }
    val lead = (targetAddress?.let { uiMap[it] })
        ?: uiMap.entries.firstOrNull { infoMap[it.key]?.cros != true }?.value
        ?: uiMap.values.firstOrNull()
    val sound = lead?.sound
    val readOnly = infoMap.values.any { it.readOnly }

    val db by LiveListenEngine.currentDb.collectAsState()
    val peakDb by LiveListenEngine.peakDb.collectAsState()
    val metering by LiveListenEngine.metering.collectAsState()
    val liveListen by LiveListenEngine.running.collectAsState()
    val gain by LiveListenEngine.gainBoost.collectAsState()
    val nsEnabled by LiveListenEngine.noiseSuppression.collectAsState()
    val audioErr by LiveListenEngine.error.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Sound Studio", style = MaterialTheme.typography.headlineMedium)
                    val pName = lead?.program?.let { prefs.displayProgramName(it, lead.programName) }
                    Text(
                        if (pName != null) "Active program: $pName" else "Connect aids or enable Demo Mode",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (sound != null && sound.canReset) {
                    TextButton(
                        onClick = { OpenHearService.send(Cmd.SoundReset(sound.program, targetAddress)) },
                        enabled = !sound.busy && !readOnly,
                    ) {
                        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                }
            }
            if (sound != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leftAddr != null && rightAddr != null) {
                        SingleChoiceSegmentedButtonRow {
                            listOf("Both", "Left", "Right").forEachIndexed { idx, lbl ->
                                SegmentedButton(
                                    selected = earScope == idx,
                                    onClick = { earScope = idx },
                                    shape = SegmentedButtonDefaults.itemShape(idx, 3),
                                    label = { Text(lbl) },
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    FilterChip(
                        selected = settings.proDspMode,
                        onClick = {
                            prefs.update { it.copy(proDspMode = !it.proDspMode) }
                            OpenHearService.send(Cmd.RefreshSoundUi)
                        },
                        leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(16.dp)) },
                        label = { Text("Pro DSP") },
                    )
                }
            }
        }

        if (sound == null) {
            item {
                SectionCard {
                    Text("No live equalizer loaded", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "3-band EQ, Sound Enhancer, and Tinnitus controls unlock automatically when connected to a GN Protocol 4 or 5 hearing aid.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        prefs.update { it.copy(demoMode = true) }
                        OpenHearService.send(Cmd.SetDemoMode(true))
                    }) {
                        Text("Preview Sound Studio in Demo Mode")
                    }
                }
            }
        } else {
            // 3-Band Equalizer
            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                            Text("3-Band Equalizer", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "−6 to +6 dB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (sound.busy) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (sound.failed) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Last sound write wasn't confirmed by the aid (check if charging).",
                            style = MaterialTheme.typography.labelSmall,
                            color = OpenHearColors.Coral,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    EqCurveCanvas(eq = sound.eq)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Low · 250 Hz", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Mid · 1.5 kHz", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("High · 4 kHz", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(12.dp))

                    val enabled = !sound.busy && !readOnly
                    EqBandSlider("Bass", sound.eq.bass, enabled) { v ->
                        OpenHearService.send(Cmd.SoundEq(sound.program, sound.eq.copy(bass = v), targetAddress))
                    }
                    Spacer(Modifier.height(8.dp))
                    EqBandSlider("Middle", sound.eq.middle, enabled) { v ->
                        OpenHearService.send(Cmd.SoundEq(sound.program, sound.eq.copy(middle = v), targetAddress))
                    }
                    Spacer(Modifier.height(8.dp))
                    EqBandSlider("Treble", sound.eq.treble, enabled) { v ->
                        OpenHearService.send(Cmd.SoundEq(sound.program, sound.eq.copy(treble = v), targetAddress))
                    }

                    Spacer(Modifier.height(10.dp))
                    val curves = listOf(
                        "Flat" to Eq(0, 0, 0),
                        "Voice" to Eq(-2, 3, 4),
                        "Warm" to Eq(3, 1, -2),
                        "Crisp" to Eq(-1, 1, 4),
                        "Soft" to Eq(-3, -2, -3),
                        "Concert" to Eq(4, 0, 3),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(curves) { (name, targetEq) ->
                            FilterChip(
                                selected = sound.eq == targetEq && sound.active == null,
                                enabled = enabled,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    OpenHearService.send(Cmd.SoundEq(sound.program, targetEq, targetAddress))
                                },
                                label = { Text(name) },
                            )
                        }
                    }

                    // Pro Crossover & 10-Band Raw Gain Record (handle 27/28)
                    if (settings.proDspMode) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { show10Band = !show10Band }) {
                            Icon(Icons.Rounded.Tune, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Crossover (0x${sound.crossoverLow}${sound.crossoverHigh}) & 10-Band Offsets")
                            Icon(if (show10Band) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                        }
                        if (show10Band) {
                            Text(
                                "Experimental handle 27 bytes (read-back verified; Reset restores audiologist baseline 0x36 + zeros).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text("Low XO: ${sound.crossoverLow} (def 3)", style = MaterialTheme.typography.labelSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FilledTonalIconButton(
                                            onClick = { OpenHearService.send(Cmd.SoundProGain(sound.program, crossoverLow = (sound.crossoverLow - 1).coerceAtLeast(0), targetAddress = targetAddress)) },
                                            enabled = enabled && sound.crossoverLow > 0,
                                            modifier = Modifier.size(34.dp),
                                        ) { Icon(Icons.Rounded.Remove, "Lower low crossover", Modifier.size(16.dp)) }
                                        FilledTonalIconButton(
                                            onClick = { OpenHearService.send(Cmd.SoundProGain(sound.program, crossoverLow = (sound.crossoverLow + 1).coerceAtMost(7), targetAddress = targetAddress)) },
                                            enabled = enabled && sound.crossoverLow < 7,
                                            modifier = Modifier.size(34.dp),
                                        ) { Icon(Icons.Rounded.Add, "Raise low crossover", Modifier.size(16.dp)) }
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("High XO: ${sound.crossoverHigh} (def 6)", style = MaterialTheme.typography.labelSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FilledTonalIconButton(
                                            onClick = { OpenHearService.send(Cmd.SoundProGain(sound.program, crossoverHigh = (sound.crossoverHigh - 1).coerceAtLeast(0), targetAddress = targetAddress)) },
                                            enabled = enabled && sound.crossoverHigh > 0,
                                            modifier = Modifier.size(34.dp),
                                        ) { Icon(Icons.Rounded.Remove, "Lower high crossover", Modifier.size(16.dp)) }
                                        FilledTonalIconButton(
                                            onClick = { OpenHearService.send(Cmd.SoundProGain(sound.program, crossoverHigh = (sound.crossoverHigh + 1).coerceAtMost(7), targetAddress = targetAddress)) },
                                            enabled = enabled && sound.crossoverHigh < 7,
                                            modifier = Modifier.size(34.dp),
                                        ) { Icon(Icons.Rounded.Add, "Raise high crossover", Modifier.size(16.dp)) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            sound.bands.forEachIndexed { bi, bv ->
                                EqBandSlider("Band ${bi + 1}", bv, enabled) { nv ->
                                    val next = sound.bands.toMutableList().apply { this[bi] = nv }
                                    OpenHearService.send(Cmd.SoundProGain(sound.program, bands = next, targetAddress = targetAddress))
                                }
                            }
                            if (sound.rawGainHex.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "H28: ${sound.rawGainHex}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Quick Program Presets
            if (sound.presets.isNotEmpty()) {
                item {
                    SectionCard {
                        Text("Quick Focus Presets", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Tap once to activate; tap again to restore your previous EQ and filters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            sound.presets.forEach { kind ->
                                FilterChip(
                                    selected = sound.active == kind,
                                    enabled = !sound.busy && !readOnly,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        OpenHearService.send(Cmd.SoundPreset(sound.program, kind, targetAddress))
                                    },
                                    label = { Text(kind.label) },
                                )
                            }
                        }
                    }
                }
            }

            // Sound Enhancer (Noise Reduction, DNR, Speech Focus, Wind Noise)
            if (sound.enhancer.isNotEmpty()) {
                item {
                    SectionCard {
                        Text("Sound Enhancer", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Hardware DSP filters fitted on this program. Your audiologist's baseline is saved for one-tap reset.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        sound.enhancer.forEachIndexed { idx, ctrl ->
                            if (idx > 0) Spacer(Modifier.height(12.dp))
                            val icon = when (ctrl.control) {
                                SoundEnhancer.Control.NOISE -> Icons.Rounded.NoiseControlOff
                                SoundEnhancer.Control.IMPULSE -> Icons.Rounded.FlashOn
                                SoundEnhancer.Control.DNR -> Icons.Rounded.Speed
                                SoundEnhancer.Control.FOCUS, SoundEnhancer.Control.DIRECTIONALITY -> Icons.Rounded.CenterFocusStrong
                                SoundEnhancer.Control.SPEECH_BAND -> Icons.Rounded.Hearing
                                SoundEnhancer.Control.WIND -> Icons.Rounded.Air
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    Text(ctrl.control.label, style = MaterialTheme.typography.titleSmall)
                                }
                                Text(
                                    ctrl.selected?.label ?: "Off",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(ctrl.positions, key = { it.name }) { pos ->
                                    FilterChip(
                                        selected = ctrl.selected == pos,
                                        enabled = !sound.busy && !readOnly,
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            OpenHearService.send(Cmd.SoundFeature(sound.program, pos, targetAddress))
                                        },
                                        label = { Text(pos.label) },
                                    )
                                }
                            }
                        }
                        if (settings.proDspMode && sound.rawFeatureHex.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "H36: ${sound.rawFeatureHex}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Tinnitus Sound Generator
            val tsg = sound.tinnitus
            if (tsg != null && (tsg.showVariation || tsg.showNature || tsg.showRange)) {
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Waves, null, tint = OpenHearColors.Violet)
                                Text("Tinnitus Sound Generator", style = MaterialTheme.typography.titleMedium)
                            }
                            if (!tsg.generatorFittedActive) {
                                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(
                                        "Slot only (H19 off)",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        if (!tsg.generatorFittedActive) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "DSP shaping slots are present in handle 36, but handle 19 indicates the audible generator wasn't activated at fitting.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val tAtt = lead.streamAttenuation ?: 120
                        val tMuted = tAtt == 0
                        StepVolumeRow(
                            label = "Relief sound level",
                            badgeColor = OpenHearColors.Violet,
                            currentStep = StreamVolume.step(tAtt),
                            startStep = lead.streamDefault?.let { StreamVolume.step(it) },
                            muted = tMuted,
                            enabled = !sound.busy && !readOnly,
                            onStepDelta = { d ->
                                OpenHearService.send(Cmd.StreamLevel(StreamVolume.stepped(tAtt, d, lead.streamDefault), tinnitus = true))
                            },
                            onCommitStep = { st ->
                                OpenHearService.send(Cmd.StreamLevel(StreamVolume.attenuationOf(st), tinnitus = true))
                            },
                            onToggleMute = { OpenHearService.send(Cmd.StreamMute(!tMuted, tinnitus = true)) },
                        )

                        if (tsg.showVariation) {
                            Spacer(Modifier.height(12.dp))
                            Text("White noise variation", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(Tinnitus.VARIATION_LABELS.indices.toList()) { i ->
                                    FilterChip(
                                        selected = tsg.variation == i,
                                        enabled = !sound.busy && !readOnly,
                                        onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.Variation(i), targetAddress)) },
                                        label = { Text(Tinnitus.VARIATION_LABELS[i]) },
                                    )
                                }
                            }
                        }

                        if (tsg.showRange) {
                            Spacer(Modifier.height(12.dp))
                            Text("Low-frequency cut (high-pass)", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(Tinnitus.HIGH_PASS_LABELS.indices.toList()) { i ->
                                    FilterChip(
                                        selected = tsg.highPass == i,
                                        enabled = !sound.busy && !readOnly,
                                        onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.HighPass(i), targetAddress)) },
                                        label = { Text(Tinnitus.HIGH_PASS_LABELS[i]) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("High-frequency cut (low-pass)", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(Tinnitus.LOW_PASS_LABELS.indices.toList()) { i ->
                                    FilterChip(
                                        selected = tsg.lowPass == i,
                                        enabled = !sound.busy && !readOnly,
                                        onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.LowPass(i), targetAddress)) },
                                        label = { Text(Tinnitus.LOW_PASS_LABELS[i]) },
                                    )
                                }
                            }
                        }

                        if (tsg.showNature) {
                            Spacer(Modifier.height(12.dp))
                            Text("Nature soundscapes", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = tsg.nature == null,
                                    enabled = !sound.busy && !readOnly,
                                    onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.Nature(-1), targetAddress)) },
                                    label = { Text("Off (Noise)") },
                                )
                                Tinnitus.NATURE_LABELS.forEachIndexed { i, label ->
                                    FilterChip(
                                        selected = tsg.nature == i,
                                        enabled = !sound.busy && !readOnly,
                                        onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.Nature(i), targetAddress)) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Ambient dB SPL Meter & Live Listen (Phone-as-Remote-Mic)
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (liveListen) Icons.Rounded.Mic else Icons.Rounded.MicOff, null, tint = if (liveListen) OpenHearColors.Mint else MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Ambient dB & Live Listen", style = MaterialTheme.typography.titleMedium)
                            Text("Remote mic + room loudness advisor", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        text = db?.let { "${it.roundToInt()} dB" } ?: "— dB",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            db == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            db!! >= 82f -> OpenHearColors.Coral
                            db!! >= settings.autoNoiseSuggestDb -> OpenHearColors.Amber
                            else -> OpenHearColors.Mint
                        },
                    )
                }
                Spacer(Modifier.height(10.dp))
                DbMeterBar(db = db, thresholdDb = settings.autoNoiseSuggestDb)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(LiveListenEngine.loudnessCategory(db), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        peakDb?.let { "Peak ${it.roundToInt()} dB · Warn ${settings.autoNoiseSuggestDb} dB" } ?: "Warn at ${settings.autoNoiseSuggestDb} dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (db != null && db!! >= settings.autoNoiseSuggestDb && sound != null) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Loud environment detected", style = MaterialTheme.typography.labelMedium)
                            AssistChip(
                                onClick = {
                                    val pick = if (SoundPresets.Kind.SPEECH_CLARITY in sound.presets) {
                                        SoundPresets.Kind.SPEECH_CLARITY
                                    } else {
                                        SoundPresets.Kind.NOISE_FILTER
                                    }
                                    OpenHearService.send(Cmd.SoundPreset(sound.program, pick))
                                },
                                label = { Text("Boost Speech") },
                            )
                        }
                    }
                }

                audioErr?.let { err ->
                    Spacer(Modifier.height(6.dp))
                    Text(err, style = MaterialTheme.typography.labelSmall, color = OpenHearColors.Coral)
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!LiveListenEngine.hasMicPermission(context)) onRequestMicPermission()
                            else if (metering) LiveListenEngine.stopMeter()
                            else LiveListenEngine.startMeter(context)
                        },
                        enabled = !liveListen,
                    ) {
                        Text(if (metering) "Stop Meter" else "Measure dB")
                    }
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!LiveListenEngine.hasMicPermission(context)) onRequestMicPermission()
                            else LiveListenEngine.toggle(context)
                        },
                        colors = if (liveListen) ButtonDefaults.buttonColors(containerColor = OpenHearColors.Coral) else ButtonDefaults.buttonColors(),
                    ) {
                        Icon(if (liveListen) Icons.Rounded.MicOff else Icons.Rounded.Mic, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (liveListen) "Stop Mic" else "Live Listen")
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Remote mic gain (${"%.1f".format(gain)}×)", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = gain,
                        onValueChange = { LiveListenEngine.gainBoost.value = it },
                        valueRange = 0.5f..4.0f,
                        modifier = Modifier.width(170.dp),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Hardware noise suppressor", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = nsEnabled, onCheckedChange = { LiveListenEngine.noiseSuppression.value = it })
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun EqBandSlider(
    label: String,
    value: Int,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val shown = if (dragging) draft.roundToInt() else value

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(56.dp))
        FilledTonalIconButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCommit((value - 1).coerceIn(Eq.MIN, Eq.MAX))
            },
            enabled = enabled && value > Eq.MIN,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(Icons.Rounded.Remove, "Lower $label", Modifier.size(18.dp))
        }
        Slider(
            value = draft,
            onValueChange = { dragging = true; draft = it },
            onValueChangeFinished = {
                dragging = false
                val v = draft.roundToInt().coerceIn(Eq.MIN, Eq.MAX)
                if (v != value) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCommit(v)
                }
            },
            valueRange = Eq.MIN.toFloat()..Eq.MAX.toFloat(),
            steps = (Eq.MAX - Eq.MIN) - 1,
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        FilledTonalIconButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCommit((value + 1).coerceIn(Eq.MIN, Eq.MAX))
            },
            enabled = enabled && value < Eq.MAX,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(Icons.Rounded.Add, "Raise $label", Modifier.size(18.dp))
        }
        Text(
            text = if (shown > 0) "+$shown" else "$shown",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (shown == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(28.dp),
        )
    }
}
