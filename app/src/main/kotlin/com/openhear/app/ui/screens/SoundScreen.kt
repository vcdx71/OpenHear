package com.openhear.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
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
import com.openhear.app.data.SurfaceStyle
import com.openhear.app.extras.LiveListenEngine
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.TinnitusChange
import com.openhear.app.ui.components.DbMeterBar
import com.openhear.app.ui.components.EqCurveCanvas
import com.openhear.app.ui.components.HairlineDivider
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.components.SectionLabel
import com.openhear.app.ui.components.StepVolumeRow
import com.openhear.app.ui.theme.LocalSurfaceStyle
import com.openhear.app.ui.theme.LocalBottomBarInset
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Eq
import com.openhear.protocol.Side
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

    val leftAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.LEFT }
    val rightAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.RIGHT }
    var earScope by remember { mutableIntStateOf(0) } // 0 = Both, 1 = Left, 2 = Right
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
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 10.dp,
            end = 16.dp,
            bottom = 10.dp + LocalBottomBarInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Sound", style = MaterialTheme.typography.headlineMedium)
                    val pName = lead?.program?.let { prefs.displayProgramName(it, lead.programName) }
                    Text(
                        pName ?: "Not connected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (sound != null && sound.canReset) {
                    TextButton(
                        onClick = { OpenHearService.send(Cmd.SoundReset(sound.program, targetAddress)) },
                        enabled = !sound.busy && !readOnly,
                    ) {
                        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                }
            }
            if (sound != null) {
                Spacer(Modifier.height(10.dp))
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
                        leadingIcon = { Icon(Icons.Rounded.Tune, null, Modifier.size(15.dp)) },
                        label = { Text("Pro DSP") },
                    )
                }
            }
        }

        if (sound == null) {
            item {
                SectionCard {
                    Text("Equalizer unavailable", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Connect your hearing aids to adjust EQ, presets, and DSP filters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = {
                        prefs.update { it.copy(demoMode = true) }
                        OpenHearService.send(Cmd.SetDemoMode(true))
                    }) {
                        Text("Open Demo Mode")
                    }
                }
            }
        } else {
            // Equalizer
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(
                        title = "Equalizer",
                        trailing = {
                            Text(
                                "−6 to +6 dB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    SectionCard {
                        if (sound.busy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                        }
                        if (sound.failed) {
                            Text(
                                "Write not confirmed — check if an aid is charging.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpenHearColors.Coral,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        EqCurveCanvas(eq = sound.eq)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("250 Hz", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("1.5 kHz", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("4 kHz", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(14.dp))

                        val enabled = !sound.busy && !readOnly
                        EqBandSlider("Bass", sound.eq.bass, enabled) { v ->
                            OpenHearService.send(Cmd.SoundEq(sound.program, sound.eq.copy(bass = v), targetAddress))
                        }
                        Spacer(Modifier.height(6.dp))
                        EqBandSlider("Mid", sound.eq.middle, enabled) { v ->
                            OpenHearService.send(Cmd.SoundEq(sound.program, sound.eq.copy(middle = v), targetAddress))
                        }
                        Spacer(Modifier.height(6.dp))
                        EqBandSlider("Treble", sound.eq.treble, enabled) { v ->
                            OpenHearService.send(Cmd.SoundEq(sound.program, sound.eq.copy(treble = v), targetAddress))
                        }

                        Spacer(Modifier.height(12.dp))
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
                                SoundOptionPill(
                                    label = name,
                                    selected = sound.eq == targetEq && sound.active == null,
                                    enabled = enabled,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        OpenHearService.send(Cmd.SoundEq(sound.program, targetEq, targetAddress))
                                    },
                                )
                            }
                        }

                        if (settings.proDspMode) {
                            HairlineDivider(Modifier.padding(top = 12.dp, bottom = 4.dp))
                            TextButton(
                                onClick = { show10Band = !show10Band },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) {
                                Text("Crossover & 10-Band Offsets", style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    if (show10Band) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (show10Band) {
                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Low XO · ${sound.crossoverLow}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("High XO · ${sound.crossoverHigh}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                Spacer(Modifier.height(10.dp))
                                sound.bands.forEachIndexed { bi, bv ->
                                    EqBandSlider("Band ${bi + 1}", bv, enabled) { nv ->
                                        val next = sound.bands.toMutableList().apply { this[bi] = nv }
                                        OpenHearService.send(Cmd.SoundProGain(sound.program, bands = next, targetAddress = targetAddress))
                                    }
                                }
                                if (sound.rawGainHex.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        sound.rawGainHex,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Focus Presets
            if (sound.presets.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionLabel("Focus Presets")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            sound.presets.forEach { kind ->
                                SoundOptionPill(
                                    label = kind.label,
                                    selected = sound.active == kind,
                                    enabled = !sound.busy && !readOnly,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        OpenHearService.send(Cmd.SoundPreset(sound.program, kind, targetAddress))
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Hardware Sound Enhancer DSP controls (only shows controls supported on active program)
            if (sound.enhancer.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel("Sound Enhancer")
                        SectionCard {
                            sound.enhancer.forEachIndexed { idx, ctrl ->
                                if (idx > 0) HairlineDivider(Modifier.padding(vertical = 12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(ctrl.control.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        ctrl.selected?.label ?: "Off",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(ctrl.positions, key = { it.name }) { pos ->
                                        SoundOptionPill(
                                            label = pos.label,
                                            selected = ctrl.selected == pos,
                                            enabled = !sound.busy && !readOnly,
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                OpenHearService.send(Cmd.SoundFeature(sound.program, pos, targetAddress))
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Tinnitus Sound Generator — only rendered when genuinely fitted & enabled on this program
            val tsg = sound.tinnitus
            if (tsg != null && (tsg.showVariation || tsg.showNature || tsg.showRange)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel("Tinnitus Relief")
                        SectionCard {
                            val tAtt = lead.streamAttenuation ?: 120
                            val tMuted = tAtt == 0
                            StepVolumeRow(
                                label = "Relief level",
                                badgeColor = MaterialTheme.colorScheme.primary,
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
                                HairlineDivider(Modifier.padding(vertical = 12.dp))
                                Text("White noise variation", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(Tinnitus.VARIATION_LABELS.indices.toList()) { i ->
                                        SoundOptionPill(
                                            label = Tinnitus.VARIATION_LABELS[i],
                                            selected = tsg.variation == i,
                                            enabled = !sound.busy && !readOnly,
                                            onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.Variation(i), targetAddress)) },
                                        )
                                    }
                                }
                            }

                            if (tsg.showRange) {
                                HairlineDivider(Modifier.padding(vertical = 12.dp))
                                Text("High-pass cut", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(Tinnitus.HIGH_PASS_LABELS.indices.toList()) { i ->
                                        SoundOptionPill(
                                            label = Tinnitus.HIGH_PASS_LABELS[i],
                                            selected = tsg.highPass == i,
                                            enabled = !sound.busy && !readOnly,
                                            onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.HighPass(i), targetAddress)) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text("Low-pass cut", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(Tinnitus.LOW_PASS_LABELS.indices.toList()) { i ->
                                        SoundOptionPill(
                                            label = Tinnitus.LOW_PASS_LABELS[i],
                                            selected = tsg.lowPass == i,
                                            enabled = !sound.busy && !readOnly,
                                            onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.LowPass(i), targetAddress)) },
                                        )
                                    }
                                }
                            }

                            if (tsg.showNature) {
                                HairlineDivider(Modifier.padding(vertical = 12.dp))
                                Text("Nature sounds", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(8.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SoundOptionPill(
                                        label = "Off",
                                        selected = tsg.nature == null,
                                        enabled = !sound.busy && !readOnly,
                                        onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.Nature(-1), targetAddress)) },
                                    )
                                    Tinnitus.NATURE_LABELS.forEachIndexed { i, label ->
                                        SoundOptionPill(
                                            label = label,
                                            selected = tsg.nature == i,
                                            enabled = !sound.busy && !readOnly,
                                            onClick = { OpenHearService.send(Cmd.TinnitusSet(sound.program, TinnitusChange.Nature(i), targetAddress)) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Ambient Level & Live Listen
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Remote Mic & Ambient")
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Room level", style = MaterialTheme.typography.titleSmall)
                            Text(
                                LiveListenEngine.loudnessCategory(db),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = db?.let { "${it.roundToInt()} dB" } ?: "— dB",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                db == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                db!! >= 82f -> OpenHearColors.Coral
                                db!! >= settings.autoNoiseSuggestDb -> OpenHearColors.Amber
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    DbMeterBar(db = db, thresholdDb = settings.autoNoiseSuggestDb)
                    if (peakDb != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Peak ${peakDb!!.roundToInt()} dB · Alert ${settings.autoNoiseSuggestDb} dB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (db != null && db!! >= settings.autoNoiseSuggestDb && sound != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Loud room detected", style = MaterialTheme.typography.labelMedium, color = OpenHearColors.Amber)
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
                            Text(if (metering) "Stop Meter" else "Measure")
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

                    HairlineDivider(Modifier.padding(vertical = 10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Mic gain (${"%.1f".format(gain)}×)", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = gain,
                            onValueChange = { LiveListenEngine.gainBoost.value = it },
                            valueRange = 0.5f..4.0f,
                            modifier = Modifier.width(168.dp),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Noise suppressor", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = nsEnabled, onCheckedChange = { LiveListenEngine.noiseSuppression.value = it })
                    }
                }
            }
        }

        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun SoundOptionPill(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val style = LocalSurfaceStyle.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (!selected && style == SurfaceStyle.OUTLINED) {
            BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
        } else null,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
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
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(50.dp))
        FilledTonalIconButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCommit((value - 1).coerceIn(Eq.MIN, Eq.MAX))
            },
            enabled = enabled && value > Eq.MIN,
            modifier = Modifier.size(34.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        ) {
            Icon(Icons.Rounded.Remove, "Lower $label", Modifier.size(16.dp))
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
            modifier = Modifier.size(34.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        ) {
            Icon(Icons.Rounded.Add, "Raise $label", Modifier.size(16.dp))
        }
        Text(
            text = if (shown > 0) "+$shown" else "$shown",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (shown == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(26.dp),
        )
    }
}
