package com.openhear.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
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
import com.openhear.app.data.SurfaceStyle
import com.openhear.app.extras.LiveListenEngine
import com.openhear.app.service.AidCapabilities
import com.openhear.app.service.AidDeviceInfo
import com.openhear.app.service.AidUiState
import com.openhear.app.service.AudioRoutingController
import com.openhear.app.service.Cmd
import com.openhear.app.service.LinkPhase
import com.openhear.app.service.LinkState
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.RoutingChannel
import com.openhear.app.service.RoutingToggleOutcome
import com.openhear.app.service.ShizukuBridgeStatus
import com.openhear.app.service.StreamControl
import com.openhear.app.ui.components.BatteryArcRing
import com.openhear.app.ui.components.FineVolumeRow
import com.openhear.app.ui.components.HairlineDivider
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.components.SectionLabel
import com.openhear.app.ui.components.StepVolumeRow
import com.openhear.app.ui.theme.AvailableIconKeys
import com.openhear.app.ui.theme.LocalSurfaceStyle
import com.openhear.app.ui.theme.LocalBottomBarInset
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
    val activeSceneId by OpenHearService.activeSceneId.collectAsState()
    val sceneProgress by OpenHearService.sceneProgress.collectAsState()
    val liveListen by LiveListenEngine.running.collectAsState()
    val routingState by AudioRoutingController.state.collectAsState()

    val caps = remember(uiMap, infoMap, sidesMap, settings.demoMode) {
        AidCapabilities.resolve(uiMap, infoMap, sidesMap, prefs::sideOf, settings.demoMode)
    }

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
    val anyStalledLink = linksMap.values.any { it.phase == LinkPhase.CONNECTING && it.stalledLink }
    val btResetting by OpenHearService.bluetoothLinkResetting.collectAsState()
    val anyReadOnly = caps.readOnly
    val receiverErrorAid = uiMap.entries.firstOrNull { (a, s) -> s.receiver?.error == true && infoMap[a]?.cros != true }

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
        // Minimal top header
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("OpenHear", style = MaterialTheme.typography.headlineMedium)
                    val dotColor = when {
                        linkedCount > 0 -> OpenHearColors.Mint
                        anyTakenOver || anyNeedsPair || anyStalledLink -> OpenHearColors.Amber
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val statusText = when {
                        !hasBluetoothPermission && !settings.demoMode -> "Bluetooth access required"
                        settings.demoMode -> "Demo mode"
                        linkedCount == 2 -> "Both aids connected"
                        linkedCount == 1 -> "1 aid connected"
                        anyTakenOver -> "Paused · another app active"
                        anyNeedsPair -> "Pairing required"
                        btResetting -> "Resetting Bluetooth link…"
                        anyStalledLink -> "Bluetooth link stalled"
                        allAddresses.isNotEmpty() -> "Reconnecting…"
                        else -> "Not connected"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (settings.demoMode) {
                        IconButton(onClick = { OpenHearService.send(Cmd.ToggleDemoStream) }) {
                            Icon(Icons.Rounded.CastConnected, contentDescription = "Simulate stream", modifier = Modifier.size(21.dp))
                        }
                    }
                    if (caps.supportsAuracast) {
                        IconButton(
                            onClick = {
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
                            Icon(Icons.Rounded.Podcasts, contentDescription = "Auracast audio", modifier = Modifier.size(21.dp))
                        }
                    }
                    IconButton(onClick = {
                        OpenHearService.kickReconnect(force = true)
                        OpenHearService.send(Cmd.RefreshRssi())
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", modifier = Modifier.size(21.dp))
                    }
                }
            }
        }

        // Permission prompt
        if (!hasBluetoothPermission && !settings.demoMode) {
            item {
                SectionCard {
                    Text("Bluetooth access", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Allow Nearby Devices so OpenHear can connect directly to your paired hearing aids.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestPermissions) { Text("Allow Bluetooth") }
                        OutlinedButton(onClick = { OpenHearService.send(Cmd.SetDemoMode(true)) }) {
                            Text("Demo Mode")
                        }
                    }
                }
            }
        }

        // Link taken over banner
        if (anyTakenOver) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                    borderColor = OpenHearColors.Amber.copy(alpha = 0.6f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = OpenHearColors.Amber, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Another app took control", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Force-stop the other hearing aid app, then tap Take Back.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(onClick = { OpenHearService.takeBack.tryEmit(Unit) }) { Text("Take Back") }
                    }
                }
            }
        }

        // Stalled Bluetooth link banner (e.g. Android ACL stuck half-encrypted / ATT unresponsive)
        if ((anyStalledLink || btResetting) && !settings.demoMode && hasBluetoothPermission) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                    borderColor = OpenHearColors.Amber.copy(alpha = 0.6f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = OpenHearColors.Amber, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (btResetting) "Resetting Bluetooth link…" else "Bluetooth link stalled",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                if (btResetting) {
                                    "Reconnecting hearing aid profiles without turning Bluetooth off."
                                } else {
                                    "Android's Bluetooth link stopped responding to hearing aid controls."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (routingState.shizuku.canControl) {
                            FilledTonalButton(
                                enabled = !btResetting,
                                onClick = { OpenHearService.send(Cmd.ResetBluetoothLink()) },
                            ) { Text(if (btResetting) "Resetting…" else "Reset Link") }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                            ) { Text("Bluetooth") }
                        }
                    }
                }
            }
        }

        // Receiver hardware alert
        if (receiverErrorAid != null) {
            item {
                val side = sidesMap[receiverErrorAid.key]?.label ?: "Hearing aid"
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    borderColor = OpenHearColors.Coral.copy(alpha = 0.7f),
                    onClick = { onInspectAid(receiverErrorAid.key) },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = OpenHearColors.Coral, modifier = Modifier.size(20.dp))
                        Column {
                            Text("$side receiver issue", style = MaterialTheme.typography.titleSmall, color = OpenHearColors.Coral)
                            Text(
                                receiverErrorAid.value.receiver?.summary() ?: "Check speaker wire connection",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        // Read-only protocol safety banner
        if (anyReadOnly && linkedCount > 0) {
            item {
                SectionCard {
                    Text("Read-only safety mode", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Unrecognized protocol version detected. Telemetry stays active while writes are locked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Pairing banner
        if ((anyNeedsPair || allAddresses.isEmpty()) && !settings.demoMode && hasBluetoothPermission) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Bluetooth, null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (anyNeedsPair) "Finish one-time pairing" else "Connect your hearing aids",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "Authorize each ear in Setup with a quick charger cycle.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenSetup) { Text("Open Pairing") }
                        OutlinedButton(onClick = {
                            prefs.update { it.copy(demoMode = true) }
                            OpenHearService.send(Cmd.SetDemoMode(true))
                        }) { Text("Demo") }
                    }
                }
            }
        }

        // Hardware Status Cards (Left / Right)
        if (leftAddr != null || rightAddr != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (leftAddr != null) {
                        EarCard(
                            modifier = Modifier.weight(1f),
                            sideTitle = "Left",
                            shortLabel = "L",
                            accentColor = OpenHearColors.LeftEar,
                            address = leftAddr,
                            ui = uiMap[leftAddr],
                            link = linksMap[leftAddr],
                            info = infoMap[leftAddr],
                            onClick = { onInspectAid(leftAddr) },
                        )
                    }
                    if (rightAddr != null) {
                        EarCard(
                            modifier = Modifier.weight(1f),
                            sideTitle = "Right",
                            shortLabel = "R",
                            accentColor = OpenHearColors.RightEar,
                            address = rightAddr,
                            ui = uiMap[rightAddr],
                            link = linksMap[rightAddr],
                            info = infoMap[rightAddr],
                            onClick = { onInspectAid(rightAddr) },
                        )
                    }
                }
            }
        }

        // Active Stream / Live Listen card
        val streamLabel = StreamRules.label(lead?.streamType, lead?.streamStatus)
        val showStreamVol = lead != null && StreamControl.streamShownFor(lead)
        val mixButtons = lead?.sound?.mixIn.orEmpty()
        if (streamLabel != null || showStreamVol || liveListen) {
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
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
                                modifier = Modifier.size(19.dp),
                            )
                            Text(
                                if (liveListen) "Live Listen" else (streamLabel ?: "Audio Stream"),
                                style = MaterialTheme.typography.titleMedium,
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
                                PillButton(
                                    label = kind.label,
                                    selected = active,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        OpenHearService.send(Cmd.MixIn(kind))
                                    },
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
                            label = "Stream",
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

        // Quick Audio Routing toggles (Media & Phone calls)
        if (allAddresses.isNotEmpty() || settings.demoMode) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(
                        title = "Audio Routing",
                        trailing = when {
                            settings.demoMode -> null
                            routingState.shizuku == ShizukuBridgeStatus.PermissionRequired -> {
                                {
                                    TextButton(
                                        onClick = { AudioRoutingController.requestShizukuPermission(context) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(26.dp),
                                    ) {
                                        Text("Grant Shizuku", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            !routingState.canToggleDirectly -> {
                                {
                                    Text(
                                        "Android Settings",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            else -> null
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        listOf(RoutingChannel.MEDIA, RoutingChannel.CALLS).forEach { channel ->
                            AudioRoutingTile(
                                modifier = Modifier.weight(1f),
                                channel = channel,
                                enabledToAids = routingState.isEnabled(channel),
                                stateKnown = routingState.stateKnown || routingState.canToggleDirectly,
                                busy = routingState.busyChannel == channel,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    AudioRoutingController.toggleChannelAsync(context, channel) { outcome ->
                                        when (outcome) {
                                            RoutingToggleOutcome.NeedsShizukuPermission ->
                                                AudioRoutingController.requestShizukuPermission(context)
                                            RoutingToggleOutcome.OpenSystemSettings ->
                                                AudioRoutingController.openSystemHearingSettings(context)
                                            else -> Unit
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        // Programs
        if (lead != null && lead.programs.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(
                        title = "Programs",
                        trailing = {
                            Text(
                                "Hold to rename",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(lead.programs, key = { it.first }) { (idx, rawName) ->
                            val selected = lead.program == idx
                            val env = lead.environments.getOrNull(idx)
                            val cat = lead.programCategories[idx]
                            val isTsg = lead.tinnitusPrograms?.contains(idx) == true
                            val iconKey = settings.customProgramIcons[idx] ?: ProgramNames.iconKeyFor(env, cat, isTsg)
                            val label = prefs.displayProgramName(idx, rawName)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                                border = if (!selected && LocalSurfaceStyle.current == SurfaceStyle.OUTLINED) {
                                    BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
                                } else null,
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
                                        modifier = Modifier.size(17.dp),
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Volume Deck
        if (uiMap.isNotEmpty()) {
            item {
                val leftUi = leftAddr?.let { uiMap[it] }
                val rightUi = rightAddr?.let { uiMap[it] }
                val surroundings = lead != null && StreamControl.surroundingsFor(lead)
                val deckTitle = if (surroundings) "Surroundings" else "Volume"
                val anyCharging = uiMap.values.any { Frames.isChargingOrInCase(it.hiState) }
                val dualLinked = caps.hasDualAids && leftUi != null && rightUi != null

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(
                        title = deckTitle,
                        trailing = if (anyCharging) {
                            {
                                Text(
                                    "In charger",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpenHearColors.Amber,
                                )
                            }
                        } else null,
                    )
                    SectionCard {
                        if (dualLinked) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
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
                                TextButton(
                                    onClick = { prefs.update { it.copy(fineVolumeMode = !it.fineVolumeMode) } },
                                ) {
                                    Text(
                                        if (settings.fineVolumeMode) "Fine · 255" else "13-step",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }

                        val controlsEnabled = !anyReadOnly && !anyCharging
                        if (settings.fineVolumeMode) {
                            if (settings.linkedVolume || !dualLinked) {
                                val vols = uiMap.values.mapNotNull { it.volume }
                                val allMuted = vols.isNotEmpty() && vols.all { it == 0 }
                                val avgRaw = vols.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                                    ?: lead?.micDefault ?: 170
                                FineVolumeRow(
                                    label = if (dualLinked) "Both ears" else "Hearing aid",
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
                                    label = "Left",
                                    badgeColor = OpenHearColors.LeftEar,
                                    currentRaw = leftUi.volume ?: 170,
                                    defaultRaw = leftUi.micDefault,
                                    muted = (leftUi.volume ?: 170) == 0,
                                    enabled = controlsEnabled,
                                    onCommitRaw = { raw -> OpenHearService.send(Cmd.SetVolume(leftAddr, raw)) },
                                    onToggleMute = { OpenHearService.send(Cmd.Mute(address = leftAddr)) },
                                )
                                HairlineDivider(Modifier.padding(vertical = 12.dp))
                                FineVolumeRow(
                                    label = "Right",
                                    badgeColor = OpenHearColors.RightEar,
                                    currentRaw = rightUi.volume ?: 170,
                                    defaultRaw = rightUi.micDefault,
                                    muted = (rightUi.volume ?: 170) == 0,
                                    enabled = controlsEnabled,
                                    onCommitRaw = { raw -> OpenHearService.send(Cmd.SetVolume(rightAddr, raw)) },
                                    onToggleMute = { OpenHearService.send(Cmd.Mute(address = rightAddr)) },
                                )
                            }
                        } else if (settings.linkedVolume || !dualLinked) {
                            val vols = uiMap.values.mapNotNull { it.volume }
                            val allMuted = vols.isNotEmpty() && vols.all { it == 0 }
                            val avgStep = vols.filter { it > 0 }.takeIf { it.isNotEmpty() }
                                ?.map { StreamVolume.step(it) }?.average()?.toInt()
                                ?: lead?.micDefault?.let { StreamVolume.step(it) } ?: 9
                            StepVolumeRow(
                                label = if (dualLinked) "Both ears" else "Hearing aid",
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
                                label = "Left",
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
                            HairlineDivider(Modifier.padding(vertical = 12.dp))
                            StepVolumeRow(
                                label = "Right",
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

                        if (!dualLinked) {
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(
                                    onClick = { prefs.update { it.copy(fineVolumeMode = !it.fineVolumeMode) } },
                                ) {
                                    Text(
                                        if (settings.fineVolumeMode) "Fine · 255" else "13-step",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        } else if (!settings.linkedVolume) {
                            Spacer(Modifier.height(10.dp))
                            val bothMuted = (leftUi.volume ?: 0) == 0 && (rightUi.volume ?: 0) == 0
                            FilledTonalButton(
                                modifier = Modifier.fillMaxWidth(),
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

        // Quick Sound Presets
        val sound = lead?.sound
        if (sound != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(
                        title = "Sound",
                        trailing = {
                            TextButton(
                                onClick = onOpenSoundStudio,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp),
                            ) {
                                Icon(Icons.Rounded.Tune, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "EQ ${sound.eq.bass}/${sound.eq.middle}/${sound.eq.treble}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        },
                    )
                    if (sound.presets.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(sound.presets, key = { it.name }) { kind ->
                                PillButton(
                                    label = kind.label,
                                    selected = sound.active == kind,
                                    enabled = !sound.busy && !anyReadOnly,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        OpenHearService.send(Cmd.SoundPreset(sound.program, kind))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Pinned Scenes
        val pinned = favorites.filter { it.pinned }
        if (pinned.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Scenes")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pinned, key = { it.id }) { scene ->
                            val isActive = activeSceneId == scene.id
                            val tint = OpenHearColors.ScenePalette[scene.colorIndex % OpenHearColors.ScenePalette.size]
                            Surface(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    OpenHearService.send(Cmd.ApplyScene(scene))
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isActive) tint.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainer,
                                border = if (isActive) BorderStroke(1.2.dp, tint) else if (LocalSurfaceStyle.current == SurfaceStyle.OUTLINED) {
                                    BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
                                } else null,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Icon(iconForKey(scene.iconKey), null, tint = tint, modifier = Modifier.size(16.dp))
                                    Text(
                                        scene.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                    sceneProgress?.takeIf { it.running || System.currentTimeMillis() - it.finishedAtMs < 6_000L }?.let { prog ->
                        val summary = if (prog.running) {
                            "Applying ${prog.sceneName}…"
                        } else {
                            val fail = prog.results.values.count { it == ScenePartStatus.FAILED }
                            if (fail == 0) "Applied ${prog.sceneName}"
                            else "${prog.sceneName}: $fail failed"
                        }
                        Text(
                            summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (prog.results.values.any { it == ScenePartStatus.FAILED }) OpenHearColors.Coral else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(10.dp)) }
    }

    // Local Program Rename + Icon Picker dialog
    renameProgramTarget?.let { (idx, rawName) ->
        var text by remember(idx) { mutableStateOf(settings.customProgramNames[idx] ?: rawName) }
        var pickedIcon by remember(idx) { mutableStateOf(settings.customProgramIcons[idx] ?: "all_around") }
        AlertDialog(
            onDismissRequest = { renameProgramTarget = null },
            title = { Text("Rename Program ${idx + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Saved locally on your phone and watch. Fitting name: \"$rawName\".",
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
private fun AudioRoutingTile(
    modifier: Modifier,
    channel: RoutingChannel,
    enabledToAids: Boolean,
    stateKnown: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    val surfaceStyle = LocalSurfaceStyle.current
    val active = stateKnown && enabledToAids
    val icon = when (channel) {
        RoutingChannel.MEDIA -> if (!stateKnown || enabledToAids) Icons.Rounded.MusicNote else Icons.Rounded.MusicOff
        RoutingChannel.CALLS -> if (!stateKnown || enabledToAids) Icons.Rounded.PhoneInTalk else Icons.Rounded.PhoneDisabled
    }
    val containerColor = when {
        active -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        surfaceStyle == SurfaceStyle.TONAL -> MaterialTheme.colorScheme.surfaceContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = when {
        active && surfaceStyle == SurfaceStyle.OUTLINED ->
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        !active && surfaceStyle == SurfaceStyle.OUTLINED ->
            BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    val iconBg = if (active) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val iconTint = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        onClick = onClick,
        enabled = !busy,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.shortLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        !stateKnown -> "System settings"
                        enabledToAids -> "Hearing aids"
                        else -> channel.offDestinationLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (active) OpenHearColors.Mint else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

@Composable
private fun PillButton(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val style = LocalSurfaceStyle.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
        border = if (!selected && style == SurfaceStyle.OUTLINED) {
            BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
        } else null,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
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
    val surfaceStyle = LocalSurfaceStyle.current

    Surface(
        onClick = onClick,
        enabled = address != null,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = when (surfaceStyle) {
            SurfaceStyle.TONAL -> MaterialTheme.colorScheme.surfaceContainer
            SurfaceStyle.OUTLINED -> MaterialTheme.colorScheme.surfaceContainerLow
            SurfaceStyle.MINIMAL -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (surfaceStyle == SurfaceStyle.OUTLINED) {
            BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
        } else null,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BatteryArcRing(
                    percent = pct,
                    charging = charging || inCase,
                    sideLabel = shortLabel,
                    accentColor = accentColor,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        sideTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = when {
                            pct != null && ui.batteryExact != null -> "$pct%"
                            pct != null -> "~$pct%"
                            else -> "—"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = when {
                            Frames.isBatteryFull(ui?.hiState) -> "Full"
                            charging -> "Charging"
                            inCase -> "In charger"
                            ui?.estimatedHoursLeft != null -> "~${BatteryEstimator.formatDuration(ui.estimatedHoursLeft)}"
                            info?.cros == true -> "CROS"
                            linked -> "Linked"
                            link?.stalledLink == true -> "Link stalled"
                            else -> link?.phase?.label ?: "Offline"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (charging || inCase || link?.stalledLink == true) {
                            OpenHearColors.Amber
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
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
                            contentDescription = "Signal",
                            tint = OpenHearColors.rssi(ui.rssi),
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            "${ui.rssi}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
