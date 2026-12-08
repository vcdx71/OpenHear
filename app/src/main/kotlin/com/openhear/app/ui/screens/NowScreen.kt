package com.openhear.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.PreferencesStore
import com.openhear.app.data.ScenePartStatus
import com.openhear.app.extras.LiveListenEngine
import com.openhear.app.service.AidDeviceInfo
import com.openhear.app.service.AidUiState
import com.openhear.app.service.Cmd
import com.openhear.app.service.LinkPhase
import com.openhear.app.service.LinkState
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.StreamControl
import com.openhear.app.ui.components.BatteryArcRing
import com.openhear.app.ui.components.FineVolumeRow
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.components.StepVolumeRow
import com.openhear.app.ui.theme.AvailableIconKeys
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.app.ui.theme.iconForKey
import com.openhear.protocol.BatteryEstimator
import com.openhear.protocol.Frames
import com.openhear.protocol.ProgramNames
import com.openhear.protocol.Side
import com.openhear.protocol.StreamRules
import com.openhear.protocol.StreamVolume

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowScreen(
    hasBluetoothPermission: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenSoundStudio: () -> Unit,
    onOpenSetup: () -> Unit,
    onInspectAid: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val favorites by remember { FavoriteStore.get(context) }.favorites.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val linksMap by OpenHearService.links.collectAsState()
    val infoMap by OpenHearService.info.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()
    val sceneProgress by OpenHearService.sceneProgress.collectAsState()
    val liveListen by LiveListenEngine.running.collectAsState()

    var renameProgramTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }

    val allAddresses = (linksMap.keys + uiMap.keys).distinct()
    val leftAddr = allAddresses.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.LEFT }
        ?: allAddresses.getOrNull(0)?.takeIf { (sidesMap[it] ?: prefs.sideOf(it)) == null }
    val rightAddr = allAddresses.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.RIGHT }
        ?: allAddresses.getOrNull(1)?.takeIf { it != leftAddr && (sidesMap[it] ?: prefs.sideOf(it)) == null }

    val leadEntry = uiMap.entries.firstOrNull { infoMap[it.key]?.cros != true } ?: uiMap.entries.firstOrNull()
    val lead = leadEntry?.value
    val linkedCount = linksMap.values.count { it.phase == LinkPhase.LINKED }
    val anyTakenOver = linksMap.values.any { it.phase == LinkPhase.TAKEN_OVER }
    val anyNeedsPair = linksMap.values.any { it.phase == LinkPhase.NEEDS_PAIRING }
    val anyReadOnly = infoMap.values.any { it.readOnly }
    val receiverErrorAid = uiMap.entries.firstOrNull { (a, s) -> s.receiver?.error == true && infoMap[a]?.cros != true }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("OpenHear", style = MaterialTheme.typography.headlineMedium)
                        if (settings.demoMode) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    "DEMO",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    val statusText = when {
                        !hasBluetoothPermission && !settings.demoMode -> "Bluetooth permission needed"
                        settings.demoMode -> "Simulated Vivia 9 pair · all controls active"
                        linkedCount == 2 -> "Both hearing aids connected"
                        linkedCount == 1 -> "1 hearing aid connected"
                        anyTakenOver -> "Paused — another app took control"
                        anyNeedsPair -> "Ready for one-time boot bond"
                        allAddresses.isNotEmpty() -> "Reconnecting…"
                        else -> "No hearing aids linked yet"
                    }
                    Text(
                        statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (linkedCount > 0) OpenHearColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (settings.demoMode) {
                        IconButton(onClick = { OpenHearService.send(Cmd.ToggleDemoStream) }) {
                            Icon(Icons.Rounded.CastConnected, contentDescription = "Simulate audio stream")
                        }
                    }
                    IconButton(
                        onClick = {
                            // Open Android Bluetooth / Auracast Audio Sharing settings
                            val opened = runCatching {
                                context.startActivity(Intent("android.settings.LE_AUDIO_BROADCAST_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                true
                            }.getOrDefault(false)
                            if (!opened) {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.Podcasts, contentDescription = "Auracast & Bluetooth audio")
                    }
                    IconButton(onClick = {
                        OpenHearService.kickReconnect(force = true)
                        OpenHearService.send(Cmd.RefreshRssi())
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reconnect / Refresh")
                    }
                }
            }
        }

        // Permission banner
        if (!hasBluetoothPermission && !settings.demoMode) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                ) {
                    Text("Grant Nearby Devices access", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "OpenHear connects directly to your paired hearing aids over local BLE — zero cloud accounts or tracking.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestPermissions) { Text("Allow Bluetooth") }
                        OutlinedButton(onClick = { OpenHearService.send(Cmd.SetDemoMode(true)) }) {
                            Icon(Icons.Rounded.Science, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Try Demo")
                        }
                    }
                }
            }
        }

        // Taken over by Smart 3D banner
        if (anyTakenOver) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    borderColor = OpenHearColors.Amber,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = OpenHearColors.Amber)
                        Column(Modifier.weight(1f)) {
                            Text("Another app took control", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "GN aids allow one active control app. Force-stop Smart 3D, then tap Take Back.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(onClick = { OpenHearService.takeBack.tryEmit(Unit) }) { Text("Take Back") }
                    }
                }
            }
        }

        // Receiver check warning
        if (receiverErrorAid != null) {
            item {
                val side = sidesMap[receiverErrorAid.key]?.label ?: "Hearing aid"
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    borderColor = OpenHearColors.Coral,
                    onClick = { onInspectAid(receiverErrorAid.key) },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = OpenHearColors.Coral)
                        Column {
                            Text("$side receiver issue", style = MaterialTheme.typography.titleMedium, color = OpenHearColors.Coral)
                            Text(receiverErrorAid.value.receiver?.summary() ?: "Check in-ear speaker wire", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // Read-only protocol safety notice
        if (anyReadOnly && linkedCount > 0) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    borderColor = MaterialTheme.colorScheme.tertiary,
                ) {
                    Text("Read-only safety mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Your hearing aids report a GN protocol newer than 5.1. Telemetry is active, and writes are blocked until handles are verified in Setup -> Diagnostics.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Needs first-time boot bond or no aids
        if ((anyNeedsPair || allAddresses.isEmpty()) && !settings.demoMode && hasBluetoothPermission) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Bluetooth, null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (anyNeedsPair) "Complete one-time boot bond" else "Pair your hearing aids",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "Open Setup to authorize OpenHear (quick ~3 s charger restart per ear), or explore in Demo Mode first.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenSetup) { Text("Open Pairing Wizard") }
                        OutlinedButton(onClick = {
                            prefs.update { it.copy(demoMode = true) }
                            OpenHearService.send(Cmd.SetDemoMode(true))
                        }) { Text("Preview Demo") }
                    }
                }
            }
        }

        // Dual-Ear Status Cards (L & R)
        if (leftAddr != null || rightAddr != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    EarCard(
                        modifier = Modifier.weight(1f),
                        sideTitle = "Left",
                        shortLabel = "L",
                        accentColor = OpenHearColors.LeftEar,
                        address = leftAddr,
                        ui = leftAddr?.let { uiMap[it] },
                        link = leftAddr?.let { linksMap[it] },
                        info = leftAddr?.let { infoMap[it] },
                        onClick = { leftAddr?.let(onInspectAid) },
                    )
                    EarCard(
                        modifier = Modifier.weight(1f),
                        sideTitle = "Right",
                        shortLabel = "R",
                        accentColor = OpenHearColors.RightEar,
                        address = rightAddr,
                        ui = rightAddr?.let { uiMap[it] },
                        link = rightAddr?.let { linksMap[it] },
                        info = rightAddr?.let { infoMap[it] },
                        onClick = { rightAddr?.let(onInspectAid) },
                    )
                }
            }
        }

        // Active Stream / Surroundings banner card
        val streamLabel = StreamRules.label(lead?.streamType, lead?.streamStatus)
        val showStreamVol = lead != null && StreamControl.streamShownFor(lead)
        val mixButtons = lead?.sound?.mixIn.orEmpty()
        if (streamLabel != null || showStreamVol || liveListen) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                if (liveListen) Icons.Rounded.Mic else Icons.Rounded.CastConnected,
                                null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                if (liveListen) "Live Listen Active (Phone Mic)" else (streamLabel ?: "Audio Stream"),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (liveListen) {
                            TextButton(onClick = { LiveListenEngine.stopLiveListen() }) { Text("Stop") }
                        }
                    }

                    if (mixButtons.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            mixButtons.forEach { kind ->
                                val active = lead?.sound?.activeMixIn == kind
                                FilterChip(
                                    selected = active,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        OpenHearService.send(Cmd.MixIn(kind))
                                    },
                                    label = { Text(kind.label) },
                                )
                            }
                        }
                    }

                    if (showStreamVol) {
                        Spacer(Modifier.height(10.dp))
                        val sAtt = lead.streamAttenuation ?: 170
                        val sMuted = sAtt == 0
                        val sStep = StreamVolume.step(sAtt)
                        StepVolumeRow(
                            label = "Stream level",
                            badgeColor = MaterialTheme.colorScheme.primary,
                            currentStep = sStep,
                            startStep = lead.streamDefault?.let { StreamVolume.step(it) },
                            muted = sMuted,
                            enabled = !anyReadOnly,
                            onStepDelta = { d ->
                                OpenHearService.send(Cmd.StreamLevel(StreamVolume.stepped(sAtt, d, lead.streamDefault)))
                            },
                            onCommitStep = { st ->
                                OpenHearService.send(Cmd.StreamLevel(StreamVolume.attenuationOf(st)))
                            },
                            onToggleMute = {
                                OpenHearService.send(Cmd.StreamMute(!sMuted))
                            },
                        )
                    }
                }
            }
        }

        // Programs Strip
        if (lead != null && lead.programs.isNotEmpty()) {
            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Programs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Hold to rename", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(lead.programs, key = { it.first }) { (idx, rawName) ->
                            val selected = lead.program == idx
                            val env = lead.environments.getOrNull(idx)
                            val cat = lead.programCategories[idx]
                            val isTsg = lead.tinnitusPrograms?.contains(idx) == true
                            val iconKey = settings.customProgramIcons[idx] ?: ProgramNames.iconKeyFor(env, cat, isTsg)
                            val label = prefs.displayProgramName(idx, rawName)
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.combinedClickable(
                                    onClick = {
                                        if (!anyReadOnly) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            OpenHearService.send(Cmd.SelectProgramAll(idx))
                                        }
                                    },
                                    onLongClick = { renameProgramTarget = idx to rawName },
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Icon(
                                        imageVector = iconForKey(iconKey),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Volume Deck (Linked vs Split L/R)
        if (uiMap.isNotEmpty()) {
            item {
                val leftUi = leftAddr?.let { uiMap[it] }
                val rightUi = rightAddr?.let { uiMap[it] }
                val surroundings = lead != null && StreamControl.surroundingsFor(lead)
                val deckTitle = if (surroundings) "Surroundings" else "Volume"
                val anyCharging = uiMap.values.any { Frames.isChargingOrInCase(it.hiState) }
                val confirmedMs = uiMap.values.maxOfOrNull { it.confirmedAt } ?: 0L

                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(deckTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (confirmedMs > 0L) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = OpenHearColors.Mint, modifier = Modifier.size(12.dp))
                                    Text(
                                        if (anyCharging) "Aid in charger" else "Read-back verified",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (anyCharging) OpenHearColors.Amber else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        SingleChoiceSegmentedButtonRow {
                            SegmentedButton(
                                selected = settings.linkedVolume,
                                onClick = { prefs.update { it.copy(linkedVolume = true) } },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                icon = { Icon(Icons.Rounded.Link, null, Modifier.size(15.dp)) },
                                label = { Text("Linked") },
                            )
                            SegmentedButton(
                                selected = !settings.linkedVolume,
                                onClick = { prefs.update { it.copy(linkedVolume = false) } },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                icon = { Icon(Icons.Rounded.LinkOff, null, Modifier.size(15.dp)) },
                                label = { Text("Split") },
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    val controlsEnabled = !anyReadOnly && !anyCharging
                    if (settings.fineVolumeMode) {
                        if (settings.linkedVolume || (leftUi == null || rightUi == null)) {
                            val vols = uiMap.values.mapNotNull { it.volume }
                            val allMuted = vols.isNotEmpty() && vols.all { it == 0 }
                            val avgRaw = vols.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                                ?: lead?.micDefault ?: 170
                            FineVolumeRow(
                                label = if (surroundings) "Both ears (fine)" else "Both ears (fine)",
                                badgeColor = MaterialTheme.colorScheme.primary,
                                currentRaw = avgRaw,
                                defaultRaw = lead?.micDefault,
                                muted = allMuted,
                                enabled = controlsEnabled,
                                onCommitRaw = { raw -> uiMap.keys.forEach { a -> OpenHearService.send(Cmd.SetVolume(a, raw)) } },
                                onToggleMute = { OpenHearService.send(Cmd.Mute()) },
                            )
                        } else {
                            FineVolumeRow(
                                label = "Left ear (fine)",
                                badgeColor = OpenHearColors.LeftEar,
                                currentRaw = leftUi.volume ?: 170,
                                defaultRaw = leftUi.micDefault,
                                muted = (leftUi.volume ?: 170) == 0,
                                enabled = controlsEnabled,
                                onCommitRaw = { raw -> OpenHearService.send(Cmd.SetVolume(leftAddr, raw)) },
                                onToggleMute = { OpenHearService.send(Cmd.Mute(address = leftAddr)) },
                            )
                            Spacer(Modifier.height(12.dp))
                            FineVolumeRow(
                                label = "Right ear (fine)",
                                badgeColor = OpenHearColors.RightEar,
                                currentRaw = rightUi.volume ?: 170,
                                defaultRaw = rightUi.micDefault,
                                muted = (rightUi.volume ?: 170) == 0,
                                enabled = controlsEnabled,
                                onCommitRaw = { raw -> OpenHearService.send(Cmd.SetVolume(rightAddr, raw)) },
                                onToggleMute = { OpenHearService.send(Cmd.Mute(address = rightAddr)) },
                            )
                        }
                    } else if (settings.linkedVolume || (leftUi == null || rightUi == null)) {
                        val vols = uiMap.values.mapNotNull { it.volume }
                        val allMuted = vols.isNotEmpty() && vols.all { it == 0 }
                        val avgStep = vols.filter { it > 0 }.takeIf { it.isNotEmpty() }
                            ?.map { StreamVolume.step(it) }?.average()?.toInt()
                            ?: lead?.micDefault?.let { StreamVolume.step(it) } ?: 9
                        StepVolumeRow(
                            label = if (surroundings) "Both ears (mic)" else "Both ears",
                            badgeColor = MaterialTheme.colorScheme.primary,
                            currentStep = avgStep,
                            startStep = lead?.micDefault?.let { StreamVolume.step(it) },
                            muted = allMuted,
                            enabled = controlsEnabled,
                            onStepDelta = { d -> OpenHearService.send(Cmd.VolumeAll(d)) },
                            onCommitStep = { st -> OpenHearService.send(Cmd.SetVolumeStepAll(st)) },
                            onToggleMute = { OpenHearService.send(Cmd.Mute()) },
                        )
                    } else {
                        val lVol = leftUi.volume ?: 170
                        val rVol = rightUi.volume ?: 170
                        StepVolumeRow(
                            label = "Left ear",
                            badgeColor = OpenHearColors.LeftEar,
                            currentStep = StreamVolume.step(lVol),
                            startStep = leftUi.micDefault?.let { StreamVolume.step(it) },
                            muted = lVol == 0,
                            enabled = controlsEnabled,
                            onStepDelta = { d ->
                                OpenHearService.send(Cmd.SetVolume(leftAddr, StreamVolume.stepped(lVol, d, leftUi.micDefault)))
                            },
                            onCommitStep = { st ->
                                val d = leftUi.micDefault
                                val att = if (d != null && StreamVolume.step(d) == st) d else StreamVolume.attenuationOf(st)
                                OpenHearService.send(Cmd.SetVolume(leftAddr, att))
                            },
                            onToggleMute = { OpenHearService.send(Cmd.Mute(address = leftAddr)) },
                        )
                        Spacer(Modifier.height(14.dp))
                        StepVolumeRow(
                            label = "Right ear",
                            badgeColor = OpenHearColors.RightEar,
                            currentStep = StreamVolume.step(rVol),
                            startStep = rightUi.micDefault?.let { StreamVolume.step(it) },
                            muted = rVol == 0,
                            enabled = controlsEnabled,
                            onStepDelta = { d ->
                                OpenHearService.send(Cmd.SetVolume(rightAddr, StreamVolume.stepped(rVol, d, rightUi.micDefault)))
                            },
                            onCommitStep = { st ->
                                val d = rightUi.micDefault
                                val att = if (d != null && StreamVolume.step(d) == st) d else StreamVolume.attenuationOf(st)
                                OpenHearService.send(Cmd.SetVolume(rightAddr, att))
                            },
                            onToggleMute = { OpenHearService.send(Cmd.Mute(address = rightAddr)) },
                        )
                    }

                    // Quick Mute All button when split + 13-step vs 255-step fine toggle
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = settings.fineVolumeMode,
                            onClick = { prefs.update { it.copy(fineVolumeMode = !it.fineVolumeMode) } },
                            label = { Text(if (settings.fineVolumeMode) "255-step fine" else "13-step standard") },
                        )
                        if (!settings.linkedVolume && leftUi != null && rightUi != null) {
                            val bothMuted = (leftUi.volume ?: 0) == 0 && (rightUi.volume ?: 0) == 0
                            FilledTonalButton(
                                onClick = { OpenHearService.send(Cmd.Mute()) },
                                enabled = controlsEnabled,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (bothMuted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                            ) {
                                Text(if (bothMuted) "Unmute Both" else "Mute Both")
                            }
                        }
                    }
                }
            }
        }

        // Quick Sound Presets + EQ jump
        val sound = lead?.sound
        if (sound != null) {
            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text("Quick Sound", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = onOpenSoundStudio) {
                            Icon(Icons.Rounded.Tune, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("EQ ${sound.eq.bass}/${sound.eq.middle}/${sound.eq.treble}")
                        }
                    }
                    if (sound.presets.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(sound.presets, key = { it.name }) { kind ->
                                val active = sound.active == kind
                                FilterChip(
                                    selected = active,
                                    enabled = !sound.busy && !anyReadOnly,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        OpenHearService.send(Cmd.SoundPreset(sound.program, kind))
                                    },
                                    label = { Text(kind.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Pinned Favorites / Scenes strip
        val pinned = favorites.filter { it.pinned }
        if (pinned.isNotEmpty()) {
            item {
                SectionCard {
                    Text("Pinned Scenes", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pinned, key = { it.id }) { scene ->
                            val tint = OpenHearColors.ScenePalette[scene.colorIndex % OpenHearColors.ScenePalette.size]
                            AssistChip(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    OpenHearService.send(Cmd.ApplyScene(scene))
                                },
                                label = { Text(scene.name) },
                                leadingIcon = { Icon(iconForKey(scene.iconKey), null, tint = tint, modifier = Modifier.size(17.dp)) },
                            )
                        }
                    }
                    sceneProgress?.takeIf { it.running || System.currentTimeMillis() - it.finishedAtMs < 8_000L }?.let { prog ->
                        Spacer(Modifier.height(8.dp))
                        val summary = if (prog.running) {
                            "Applying ${prog.sceneName}: ${prog.current?.label ?: "…"}…"
                        } else {
                            val ok = prog.results.values.count { it == ScenePartStatus.DONE }
                            val fail = prog.results.values.count { it == ScenePartStatus.FAILED }
                            if (fail == 0) "Applied \"${prog.sceneName}\" ($ok verified)"
                            else "\"${prog.sceneName}\": $ok verified, $fail failed"
                        }
                        Text(
                            summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (prog.results.values.any { it == ScenePartStatus.FAILED }) OpenHearColors.Coral else OpenHearColors.Mint,
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    // Local Program Rename + Icon Picker dialog (never alters audiologist fitting)
    renameProgramTarget?.let { (idx, rawName) ->
        var text by remember(idx) { mutableStateOf(settings.customProgramNames[idx] ?: rawName) }
        var pickedIcon by remember(idx) { mutableStateOf(settings.customProgramIcons[idx] ?: "all_around") }
        AlertDialog(
            onDismissRequest = { renameProgramTarget = null },
            title = { Text("Customize Program ${idx + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Stored locally on your phone and synced to your watch. Your aid's fitted name (\"$rawName\") stays untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Display name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(AvailableIconKeys) { (key, lbl) ->
                            FilterChip(
                                selected = pickedIcon == key,
                                onClick = { pickedIcon = key },
                                label = { Text(lbl) },
                                leadingIcon = { Icon(iconForKey(key), null, Modifier.size(16.dp)) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    prefs.update { s ->
                        val names = s.customProgramNames.toMutableMap()
                        val icons = s.customProgramIcons.toMutableMap()
                        val cleaned = text.trim()
                        if (cleaned.isBlank() || cleaned == rawName) names.remove(idx) else names[idx] = cleaned
                        icons[idx] = pickedIcon
                        s.copy(customProgramNames = names, customProgramIcons = icons)
                    }
                    renameProgramTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    prefs.update { s ->
                        s.copy(
                            customProgramNames = s.customProgramNames - idx,
                            customProgramIcons = s.customProgramIcons - idx,
                        )
                    }
                    renameProgramTarget = null
                }) { Text("Reset") }
            },
        )
    }
}

@Composable
private fun EarCard(
    modifier: Modifier,
    sideTitle: String,
    shortLabel: String,
    accentColor: Color,
    address: String?,
    ui: AidUiState?,
    link: LinkState?,
    info: AidDeviceInfo?,
    onClick: () -> Unit,
) {
    val pct = ui?.displayBatteryPercent
    val charging = Frames.isCharging(ui?.hiState)
    val inCase = Frames.isInCharger(ui?.hiState)
    val linked = link?.phase == LinkPhase.LINKED

    Surface(
        onClick = onClick,
        enabled = address != null,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (linked) accentColor.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BatteryArcRing(
                    percent = pct,
                    charging = charging || inCase,
                    sideLabel = shortLabel,
                    accentColor = accentColor,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(sideTitle, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = when {
                            pct != null && ui.batteryExact != null -> "$pct%"
                            pct != null -> "~$pct%"
                            else -> link?.phase?.label ?: "Not paired"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (pct != null) OpenHearColors.battery(pct, charging || inCase) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = when {
                            Frames.isBatteryFull(ui?.hiState) -> "Full"
                            charging -> "Charging"
                            inCase -> "In charger"
                            ui?.estimatedHoursLeft != null -> "~${BatteryEstimator.formatDuration(ui.estimatedHoursLeft)} left"
                            info?.cros == true -> "CROS tx"
                            linked -> "Connected"
                            else -> link?.phase?.label ?: "—"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = info?.model?.removePrefix("ReSound ") ?: address?.takeLast(5) ?: "—",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (ui?.rssi != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(
                            Icons.Rounded.SignalCellularAlt,
                            contentDescription = "Signal strength",
                            tint = OpenHearColors.rssi(ui.rssi),
                            modifier = Modifier.size(13.dp),
                        )
                        Text("${ui.rssi}", style = MaterialTheme.typography.labelSmall, color = OpenHearColors.rssi(ui.rssi))
                    }
                }
            }
        }
    }
}
