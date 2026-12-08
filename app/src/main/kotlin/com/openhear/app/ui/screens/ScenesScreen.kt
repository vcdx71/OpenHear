package com.openhear.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openhear.app.data.FavoriteScene
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.PreferencesStore
import com.openhear.app.data.ScenePartStatus
import com.openhear.app.extras.LocationHelper
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.theme.AvailableIconKeys
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.app.ui.theme.iconForKey
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.StreamVolume
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScenesScreen(
    onRequestLocationPermission: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val store = remember { FavoriteStore.get(context) }
    val scenes by store.favorites.collectAsState()
    val progress by OpenHearService.sceneProgress.collectAsState()
    val activeSceneId by OpenHearService.activeSceneId.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()

    var editingScene by remember { mutableStateOf<FavoriteScene?>(null) }
    var isNewScene by remember { mutableStateOf(false) }

    fun captureCurrentAsDraft(): FavoriteScene {
        val lead = uiMap.values.firstOrNull()
        val leftAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.LEFT }
        val rightAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.RIGHT }
        val s = lead?.sound
        val pIdx = lead?.program
        val hasCustomCrossover = s != null && (s.crossoverLow != 3 || s.crossoverHigh != 6)
        val hasCustomBands = s != null && s.bands.size == 10 && s.bands.any { it != 0 }
        return FavoriteScene(
            name = "",
            iconKey = "star",
            colorIndex = scenes.size % OpenHearColors.ScenePalette.size,
            pinned = true,
            program = pIdx,
            programLabel = pIdx?.let { prefs.displayProgramName(it, lead.programName) },
            leftVolumeRaw = leftAddr?.let { uiMap[it]?.volume },
            rightVolumeRaw = rightAddr?.let { uiMap[it]?.volume },
            streamVolumeRaw = lead?.streamAttenuation,
            presetName = s?.active?.name,
            eqBass = s?.eq?.bass,
            eqMiddle = s?.eq?.middle,
            eqTreble = s?.eq?.treble,
            crossoverLow = if (hasCustomCrossover) s.crossoverLow else null,
            crossoverHigh = if (hasCustomCrossover) s.crossoverHigh else null,
            eqBands = if (hasCustomBands) s.bands else null,
            enhancerPositions = s?.enhancer?.mapNotNull { it.selected?.name }.orEmpty(),
            tinnitusVariation = s?.tinnitus?.variation,
            tinnitusNature = s?.tinnitus?.nature,
            tinnitusHighPass = s?.tinnitus?.highPass,
            tinnitusLowPass = s?.tinnitus?.lowPass,
        )
    }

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
                Column(Modifier.weight(1f)) {
                    Text("Scenes", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Saved snapshots with GPS, Wi-Fi & schedule triggers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = {
                    isNewScene = true
                    editingScene = captureCurrentAsDraft()
                }) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save Current")
                }
            }
        }

        // Startup scene (auto-apply on connect / charger exit)
        item {
            val startupScene = settings.startupSceneId?.let { id -> scenes.firstOrNull { it.id == id } }
            SectionCard(
                borderColor = if (settings.startupSceneEnabled && startupScene != null) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else MaterialTheme.colorScheme.outlineVariant,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Rounded.BluetoothConnected,
                                contentDescription = null,
                                tint = if (settings.startupSceneEnabled && startupScene != null) {
                                    MaterialTheme.colorScheme.primary
                                } else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Text("Auto-apply on connect", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Reapplies your default scene silently after aids power on or leave the charger (ReSound resets live EQ & Impulse NR on reboot).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.startupSceneEnabled,
                        enabled = scenes.isNotEmpty(),
                        onCheckedChange = { on ->
                            prefs.update { cur ->
                                val validId = cur.startupSceneId?.takeIf { id -> scenes.any { it.id == id } }
                                    ?: scenes.firstOrNull()?.id
                                cur.copy(
                                    startupSceneEnabled = on && validId != null,
                                    startupSceneId = validId,
                                )
                            }
                        },
                    )
                }
                if (scenes.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Startup scene",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        scenes.forEach { sc ->
                            val picked = settings.startupSceneId == sc.id
                            FilterChip(
                                selected = picked && settings.startupSceneEnabled,
                                onClick = {
                                    prefs.update { cur ->
                                        cur.copy(startupSceneId = sc.id, startupSceneEnabled = true)
                                    }
                                },
                                label = { Text(sc.name) },
                            )
                        }
                    }
                }
                if (settings.startupSceneEnabled && startupScene != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Only after charger / reboot", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text(
                                if (settings.startupSceneOnlyAfterReboot) {
                                    "Skips brief BLE drops so manual volume & program tweaks stay put."
                                } else {
                                    "Enforces \"${startupScene.name}\" on every BLE reconnect."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.startupSceneOnlyAfterReboot,
                            onCheckedChange = { on -> prefs.update { it.copy(startupSceneOnlyAfterReboot = on) } },
                        )
                    }
                }
            }
        }

        // Master automation toggle
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Automatic scene switching", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Evaluates geofences, Wi-Fi networks, and schedules every minute (10 min cooldown).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.automationEnabled,
                        onCheckedChange = { on -> prefs.update { it.copy(automationEnabled = on) } },
                    )
                }
            }
        }

        // Active apply progress banner
        progress?.takeIf { it.running || System.currentTimeMillis() - it.finishedAtMs < 15_000L }?.let { p ->
            item {
                SectionCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    borderColor = MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        if (p.running) "Applying \"${p.sceneName}\"…" else "Last applied: \"${p.sceneName}\"",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        p.results.forEach { (part, st) ->
                            val symbol = when (st) {
                                ScenePartStatus.DONE -> "✓"
                                ScenePartStatus.SKIPPED -> "–"
                                ScenePartStatus.FAILED -> "✕"
                            }
                            val color = when (st) {
                                ScenePartStatus.DONE -> OpenHearColors.Mint
                                ScenePartStatus.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant
                                ScenePartStatus.FAILED -> OpenHearColors.Coral
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    "$symbol ${part.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = color,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        items(scenes, key = { it.id }) { scene ->
            val accent = OpenHearColors.ScenePalette[scene.colorIndex % OpenHearColors.ScenePalette.size]
            val isStartup = settings.startupSceneId == scene.id
            val isActive = activeSceneId == scene.id
            SectionCard(
                borderColor = if (isActive) accent.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(iconForKey(scene.iconKey), null, tint = accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(scene.name, style = MaterialTheme.typography.titleMedium)
                            if (isActive) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = accent.copy(alpha = 0.22f),
                                ) {
                                    Text(
                                        "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accent,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        val enh = scene.enhancerOrEmpty()
                        val bits = buildList {
                            scene.programLabel?.let { add(it) }
                            scene.leftVolumeRaw?.let { add("L ${StreamVolume.step(it)}") }
                            scene.rightVolumeRaw?.let { add("R ${StreamVolume.step(it)}") }
                            scene.eqOrNull()?.let { add("EQ ${it.bass}/${it.middle}/${it.treble}") }
                            if (scene.hasProGain()) add("Pro EQ")
                            scene.presetOrNull()?.let { add(it.shortLabel) }
                            enh.firstOrNull { it.control == SoundEnhancer.Control.IMPULSE }?.let { add("INR ${it.label}") }
                            if (enh.size > 1 || (enh.size == 1 && enh[0].control != SoundEnhancer.Control.IMPULSE)) {
                                add("${enh.size} filter${if (enh.size == 1) "" else "s"}")
                            }
                        }
                        Text(
                            bits.joinToString(" · ").ifBlank { "Custom scene" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = { OpenHearService.send(Cmd.ApplyScene(scene)) }) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("Apply")
                    }
                }

                // Trigger pills
                if (scene.hasTrigger() || isStartup) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isStartup) {
                            TriggerBadge(
                                Icons.Rounded.BluetoothConnected,
                                if (settings.startupSceneOnlyAfterReboot) "On boot / charger exit" else "On every connect",
                                settings.startupSceneEnabled,
                            )
                        }
                        if (scene.geofenceLat != null && scene.geofenceLng != null) {
                            TriggerBadge(Icons.Rounded.LocationOn, "${scene.locationLabel.ifBlank { "Pinned spot" }} · ${scene.geofenceRadiusM} m", scene.autoApply)
                        }
                        scene.wifiSsids.forEach { ssid ->
                            TriggerBadge(Icons.Rounded.Wifi, ssid, scene.autoApply)
                        }
                        if (scene.scheduleEnabled) {
                            TriggerBadge(
                                Icons.Rounded.Schedule,
                                "${fmtMin(scene.scheduleStartMin)}–${fmtMin(scene.scheduleEndMin)}",
                                scene.autoApply,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (scene.hasTrigger()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Switch(
                                checked = scene.autoApply,
                                onCheckedChange = { store.upsert(scene.copy(autoApply = it)) },
                            )
                            Text("Auto-switch", style = MaterialTheme.typography.labelMedium)
                        }
                    } else if (isStartup && settings.startupSceneEnabled) {
                        Text("Startup default", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    } else {
                        Text("Manual trigger", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row {
                        IconButton(onClick = { store.upsert(scene.copy(pinned = !scene.pinned)) }) {
                            Icon(
                                Icons.Rounded.PushPin,
                                contentDescription = "Pin to Home",
                                tint = if (scene.pinned) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { isNewScene = false; editingScene = scene }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit scene")
                        }
                        IconButton(onClick = {
                            if (settings.startupSceneId == scene.id || scene.id in settings.liveUpdateSceneIds) {
                                prefs.update { cur ->
                                    cur.copy(
                                        startupSceneId = if (cur.startupSceneId == scene.id) null else cur.startupSceneId,
                                        startupSceneEnabled = if (cur.startupSceneId == scene.id) false else cur.startupSceneEnabled,
                                        liveUpdateSceneIds = cur.liveUpdateSceneIds.filterNot { it == scene.id },
                                    )
                                }
                            }
                            store.delete(scene.id)
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete scene", tint = OpenHearColors.Coral)
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    editingScene?.let { draft ->
        SceneEditorDialog(
            initial = draft,
            isNew = isNewScene,
            initialIsStartup = settings.startupSceneEnabled && settings.startupSceneId == draft.id,
            onRequestLocationPermission = onRequestLocationPermission,
            onDismiss = { editingScene = null },
            onSave = { updated, useAsStartup ->
                store.upsert(updated)
                if (useAsStartup) {
                    prefs.update { it.copy(startupSceneEnabled = true, startupSceneId = updated.id) }
                } else if (settings.startupSceneId == updated.id) {
                    prefs.update { it.copy(startupSceneEnabled = false) }
                }
                editingScene = null
            },
        )
    }
}

@Composable
private fun TriggerBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, null, Modifier.size(13.dp), tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneEditorDialog(
    initial: FavoriteScene,
    isNew: Boolean,
    initialIsStartup: Boolean,
    onRequestLocationPermission: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (FavoriteScene, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial.name) }
    var iconKey by remember { mutableStateOf(initial.iconKey) }
    var colorIndex by remember { mutableIntStateOf(initial.colorIndex) }
    var includeProgram by remember { mutableStateOf(initial.program != null) }
    var includeVolume by remember { mutableStateOf(initial.leftVolumeRaw != null || initial.rightVolumeRaw != null) }
    var includeEq by remember { mutableStateOf(initial.eqOrNull() != null || initial.presetName != null || initial.hasProGain()) }
    var includeEnhancer by remember { mutableStateOf(initial.enhancerPositions.isNotEmpty()) }
    var useAsStartup by remember { mutableStateOf(initialIsStartup) }

    var lat by remember { mutableStateOf(initial.geofenceLat) }
    var lng by remember { mutableStateOf(initial.geofenceLng) }
    var radius by remember { mutableFloatStateOf(initial.geofenceRadiusM.toFloat()) }
    var locLabel by remember { mutableStateOf(initial.locationLabel) }
    var wifiText by remember { mutableStateOf(initial.wifiSsids.joinToString(", ")) }
    var scheduleEnabled by remember { mutableStateOf(initial.scheduleEnabled) }
    var startHour by remember { mutableFloatStateOf((initial.scheduleStartMin / 60).toFloat()) }
    var endHour by remember { mutableFloatStateOf((initial.scheduleEndMin / 60).toFloat()) }
    var daysMask by remember { mutableIntStateOf(initial.scheduleDaysMask) }
    var autoApply by remember { mutableStateOf(initial.autoApply) }
    var locNote by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Save Scene" else "Edit Scene") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Scene name") },
                    placeholder = { Text("e.g. Favorite Coffee Shop") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("Color & Icon", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OpenHearColors.ScenePalette.forEachIndexed { idx, c ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(c)
                                .then(
                                    if (colorIndex == idx) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier,
                                )
                                .clickable { colorIndex = idx },
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AvailableIconKeys) { (k, lbl) ->
                        FilterChip(
                            selected = iconKey == k,
                            onClick = { iconKey = k },
                            label = { Text(lbl) },
                            leadingIcon = { Icon(iconForKey(k), null, Modifier.size(15.dp)) },
                        )
                    }
                }

                Text("Settings included", style = MaterialTheme.typography.labelMedium)
                CheckRow("Program (${initial.programLabel ?: "none"})", includeProgram, initial.program != null) { includeProgram = it }
                CheckRow("Left/Right volume levels", includeVolume, initial.leftVolumeRaw != null || initial.rightVolumeRaw != null) { includeVolume = it }
                CheckRow(
                    if (initial.hasProGain()) "EQ, Pro 10-band / crossover & preset" else "EQ & active preset",
                    includeEq,
                    initial.eqOrNull() != null || initial.presetName != null || initial.hasProGain(),
                ) { includeEq = it }
                CheckRow("Sound Enhancer filters", includeEnhancer, initial.enhancerPositions.isNotEmpty()) { includeEnhancer = it }
                val capturedEnh = remember(initial.enhancerPositions) { initial.enhancerOrEmpty() }
                if (capturedEnh.isNotEmpty() && includeEnhancer) {
                    Text(
                        capturedEnh.joinToString(" · ") { "${it.control.label.substringBefore(" (")}: ${it.label}" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }

                Text("Smart Automation Triggers", style = MaterialTheme.typography.titleSmall)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Auto-apply on connect", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Set as your startup scene when aids reboot from charger",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = useAsStartup, onCheckedChange = { useAsStartup = it })
                }

                // GPS Geofence
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val loc = LocationHelper.lastKnown(context)
                                if (loc == null) {
                                    locNote = "No location fix — grant Location permission first."
                                    onRequestLocationPermission()
                                } else {
                                    lat = loc.latitude
                                    lng = loc.longitude
                                    autoApply = true
                                    locNote = "Pinned %.4f, %.4f".format(loc.latitude, loc.longitude)
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.MyLocation, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (lat != null) "Update GPS" else "Pin Current GPS")
                    }
                    if (lat != null) {
                        TextButton(onClick = { lat = null; lng = null; locNote = null }) { Text("Clear") }
                    }
                }
                locNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                if (lat != null) {
                    OutlinedTextField(
                        value = locLabel,
                        onValueChange = { locLabel = it },
                        label = { Text("Location label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Radius: ${radius.roundToInt()} m", style = MaterialTheme.typography.labelSmall)
                    Slider(value = radius, onValueChange = { radius = it }, valueRange = 50f..1000f)
                }

                // Wi-Fi SSID
                OutlinedTextField(
                    value = wifiText,
                    onValueChange = { wifiText = it },
                    label = { Text("Wi-Fi SSIDs (comma-separated)") },
                    trailingIcon = {
                        IconButton(onClick = {
                            val ssid = LocationHelper.currentWifiSsid(context)
                            if (ssid != null) {
                                val cur = wifiText.split(',').map { it.trim() }.filter { it.isNotBlank() }
                                if (ssid !in cur) wifiText = (cur + ssid).joinToString(", ")
                                autoApply = true
                            } else {
                                locNote = "Grant Location permission to read current Wi-Fi SSID."
                                onRequestLocationPermission()
                            }
                        }) {
                            Icon(Icons.Rounded.Wifi, "Use current Wi-Fi")
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Schedule
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Time-of-day schedule", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = scheduleEnabled, onCheckedChange = {
                        scheduleEnabled = it
                        if (it) autoApply = true
                    })
                }
                if (scheduleEnabled) {
                    Text("Window: ${fmtMin(startHour.roundToInt() * 60)} – ${fmtMin(endHour.roundToInt() * 60)}", style = MaterialTheme.typography.labelSmall)
                    Slider(value = startHour, onValueChange = { startHour = it }, valueRange = 0f..23f, steps = 22)
                    Slider(value = endHour, onValueChange = { endHour = it }, valueRange = 0f..23f, steps = 22)
                    val labels = listOf("S", "M", "T", "W", "T", "F", "S")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        labels.forEachIndexed { bit, lbl ->
                            val on = (daysMask and (1 shl bit)) != 0
                            FilterChip(
                                selected = on,
                                onClick = { daysMask = daysMask xor (1 shl bit) },
                                label = { Text(lbl) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ssids = wifiText.split(',').map { it.trim() }.filter { it.isNotBlank() }
                    val cleanName = name.trim().ifBlank { "My Scene" }
                    onSave(
                        initial.copy(
                            name = cleanName,
                            iconKey = iconKey,
                            colorIndex = colorIndex,
                            program = if (includeProgram) initial.program else null,
                            programLabel = if (includeProgram) initial.programLabel else null,
                            leftVolumeRaw = if (includeVolume) initial.leftVolumeRaw else null,
                            rightVolumeRaw = if (includeVolume) initial.rightVolumeRaw else null,
                            presetName = if (includeEq) initial.presetName else null,
                            eqBass = if (includeEq) initial.eqBass else null,
                            eqMiddle = if (includeEq) initial.eqMiddle else null,
                            eqTreble = if (includeEq) initial.eqTreble else null,
                            crossoverLow = if (includeEq) initial.crossoverLow else null,
                            crossoverHigh = if (includeEq) initial.crossoverHigh else null,
                            eqBands = if (includeEq) initial.eqBands else null,
                            enhancerPositions = if (includeEnhancer) initial.enhancerPositions else emptyList(),
                            geofenceLat = lat,
                            geofenceLng = lng,
                            geofenceRadiusM = radius.roundToInt(),
                            locationLabel = locLabel.trim(),
                            wifiSsids = ssids,
                            scheduleEnabled = scheduleEnabled,
                            scheduleStartMin = startHour.roundToInt() * 60,
                            scheduleEndMin = endHour.roundToInt() * 60,
                            scheduleDaysMask = daysMask,
                            autoApply = autoApply && (lat != null || ssids.isNotEmpty() || scheduleEnabled),
                        ),
                        useAsStartup,
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, available: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked && available, onCheckedChange = onChange, enabled = available)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun fmtMin(min: Int): String = "%02d:%02d".format((min / 60) % 24, min % 60)
