package com.openhear.app.ui.screens

import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openhear.app.data.ButtonMappingStore
import com.openhear.app.data.PreferencesStore
import com.openhear.app.data.TelemetryDb
import com.openhear.app.extras.MediaBridgeService
import com.openhear.app.service.AidCapabilities
import com.openhear.app.service.Cmd
import com.openhear.app.service.DemoController
import com.openhear.app.service.OpenHearService
import com.openhear.app.ui.components.BatteryHistoryChart
import com.openhear.app.ui.components.HairlineDivider
import com.openhear.app.ui.components.LegendDot
import com.openhear.app.ui.components.RadarProximityGauge
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.components.SectionLabel
import com.openhear.app.ui.theme.LocalBottomBarInset
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.ButtonGesture
import com.openhear.protocol.MappedAction
import com.openhear.protocol.ProximityMath
import com.openhear.protocol.Side
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private enum class ToolSubTab(val label: String) {
    FINDER("Finder"),
    AURACAST("Auracast"),
    INSIGHTS("Insights"),
    BUTTONS("Buttons"),
}

@Composable
fun ToolsScreen() {
    val context = LocalContext.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val infoMap by OpenHearService.info.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()

    val caps = remember(uiMap, infoMap, sidesMap, settings.demoMode) {
        AidCapabilities.resolve(uiMap, infoMap, sidesMap, prefs::sideOf, settings.demoMode)
    }

    val tabs = remember(caps.supportsAuracast, caps.supportsPushButton) {
        buildList {
            add(ToolSubTab.FINDER)
            if (caps.supportsAuracast) add(ToolSubTab.AURACAST)
            add(ToolSubTab.INSIGHTS)
            if (caps.supportsPushButton) add(ToolSubTab.BUTTONS)
        }
    }
    var selectedTab by remember { mutableStateOf(ToolSubTab.FINDER) }
    if (selectedTab !in tabs) selectedTab = ToolSubTab.FINDER

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("Tools", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { idx, t ->
                    SegmentedButton(
                        selected = selectedTab == t,
                        onClick = { selectedTab = t },
                        shape = SegmentedButtonDefaults.itemShape(idx, tabs.size),
                        icon = {},
                        label = { Text(t.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }

        when (selectedTab) {
            ToolSubTab.FINDER -> FinderTab(caps)
            ToolSubTab.AURACAST -> AuracastTab()
            ToolSubTab.INSIGHTS -> InsightsTab()
            ToolSubTab.BUTTONS -> ButtonsTab(caps)
        }
    }
}

@Composable
private fun FinderTab(caps: AidCapabilities) {
    val context = LocalContext.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()
    val history by OpenHearService.rssiHistory.collectAsState()
    val lastSeen = remember(uiMap) { TelemetryDb.get(context).allLastSeen() }

    var activeScan by remember { mutableStateOf(true) }
    var geigerAudio by remember { mutableStateOf(false) }

    val leftAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.LEFT }
    val rightAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.RIGHT }
    val leftRssi = leftAddr?.let { uiMap[it]?.rssi }
    val rightRssi = rightAddr?.let { uiMap[it]?.rssi }
    val showLeft = Side.LEFT in caps.availableSides
    val showRight = Side.RIGHT in caps.availableSides

    LaunchedEffect(activeScan, settings.demoMode) {
        if (!activeScan) return@LaunchedEffect
        while (true) {
            if (settings.demoMode) DemoController.pulseRssi()
            else OpenHearService.send(Cmd.RefreshRssi())
            delay(1_100L)
        }
    }

    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 45) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { runCatching { tone?.release() } } }

    LaunchedEffect(geigerAudio, leftRssi, rightRssi) {
        if (!geigerAudio) return@LaunchedEffect
        while (true) {
            val strongest = listOfNotNull(leftRssi, rightRssi).maxOrNull()
            if (strongest != null) {
                runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 35) }
                delay(ProximityMath.tickIntervalMs(strongest))
            } else {
                delay(1_500L)
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 4.dp,
            end = 16.dp,
            bottom = 10.dp + LocalBottomBarInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Proximity Radar")
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        if (showLeft) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                RadarProximityGauge(leftRssi, "LEFT", OpenHearColors.LeftEar)
                                Spacer(Modifier.height(6.dp))
                                Text(ProximityMath.distanceHint(leftRssi), style = MaterialTheme.typography.labelSmall)
                                val trend = leftAddr?.let { history[it] }?.let(ProximityMath::trend) ?: ProximityMath.Trend.UNKNOWN
                                if (leftRssi != null) TrendChip(trend)
                            }
                        }
                        if (showRight) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                RadarProximityGauge(rightRssi, "RIGHT", OpenHearColors.RightEar)
                                Spacer(Modifier.height(6.dp))
                                Text(ProximityMath.distanceHint(rightRssi), style = MaterialTheme.typography.labelSmall)
                                val trend = rightAddr?.let { history[it] }?.let(ProximityMath::trend) ?: ProximityMath.Trend.UNKNOWN
                                if (rightRssi != null) TrendChip(trend)
                            }
                        }
                    }
                    HairlineDivider(Modifier.padding(vertical = 12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Live RSSI polling", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = activeScan, onCheckedChange = { activeScan = it })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Audio proximity ping", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = geigerAudio, onCheckedChange = { geigerAudio = it })
                    }
                }
            }
        }

        if (caps.supportsChirp) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("In-Ear Chime")
                    SectionCard {
                        Text(
                            "Play a short confirmation tone through the hearing aid speaker.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (showLeft) {
                                OutlinedButton(
                                    modifier = Modifier.weight(1f),
                                    enabled = leftAddr != null,
                                    onClick = { OpenHearService.send(Cmd.Chirp(Side.LEFT, repeat = 2)) },
                                ) { Text("Left") }
                            }
                            if (showLeft && showRight) {
                                FilledTonalButton(
                                    modifier = Modifier.weight(1.2f),
                                    enabled = leftAddr != null || rightAddr != null,
                                    onClick = { OpenHearService.send(Cmd.Chirp(null, repeat = 2)) },
                                ) { Text("Both") }
                            }
                            if (showRight) {
                                OutlinedButton(
                                    modifier = Modifier.weight(1f),
                                    enabled = rightAddr != null,
                                    onClick = { OpenHearService.send(Cmd.Chirp(Side.RIGHT, repeat = 2)) },
                                ) { Text("Right") }
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Last Seen")
                SectionCard {
                    if (lastSeen.isEmpty()) {
                        Text(
                            "Disconnect locations and timestamps are saved automatically when an aid goes out of range.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
                        lastSeen.values.forEachIndexed { idx, rec ->
                            if (idx > 0) HairlineDivider(Modifier.padding(vertical = 8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${rec.side.lowercase().replaceFirstChar { it.uppercase() }} · ${rec.model ?: rec.address.takeLast(5)}",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        "${fmt.format(Date(rec.timestampMs))}${rec.batteryPercent?.let { " · $it%" } ?: ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (rec.latitude != null && rec.longitude != null) {
                                    OutlinedButton(onClick = {
                                        val uri = Uri.parse("geo:${rec.latitude},${rec.longitude}?q=${rec.latitude},${rec.longitude}(${rec.side}+Hearing+Aid)")
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    }) {
                                        Icon(Icons.Rounded.Map, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Map")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun TrendChip(trend: ProximityMath.Trend) {
    val color = when (trend) {
        ProximityMath.Trend.CLOSER -> OpenHearColors.Mint
        ProximityMath.Trend.FARTHER -> OpenHearColors.Coral
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (trend == ProximityMath.Trend.CLOSER) Icon(Icons.Rounded.ArrowUpward, null, tint = color, modifier = Modifier.size(12.dp))
        if (trend == ProximityMath.Trend.FARTHER) Icon(Icons.Rounded.ArrowDownward, null, tint = color, modifier = Modifier.size(12.dp))
        Text(trend.label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun InsightsTab() {
    val context = LocalContext.current
    val db = remember { TelemetryDb.get(context) }
    val settings by remember { PreferencesStore.get(context) }.settings.collectAsState()
    var refreshKey by remember { mutableIntStateOf(0) }
    val since24h = System.currentTimeMillis() - 24 * 3_600_000L

    val samples = remember(refreshKey, settings.demoMode) {
        val real = db.batterySamplesSince(since24h)
        if (settings.demoMode && real.isEmpty()) DemoController.demoBatteryHistory() else real
    }
    val usage = remember(refreshKey, settings.demoMode) {
        val real = db.programUsageSince(since24h)
        if (settings.demoMode && real.isEmpty()) DemoController.demoProgramUsage() else real
    }
    val events = remember(refreshKey, settings.demoMode) {
        val real = db.recentConnectionEvents(50)
        if (settings.demoMode && real.isEmpty()) DemoController.demoConnectionEvents() else real
    }
    val leftDrops = events.count { it.event == "DISCONNECTED" && it.side == "LEFT" && it.timestampMs >= since24h }
    val rightDrops = events.count { it.event == "DISCONNECTED" && it.side == "RIGHT" && it.timestampMs >= since24h }
    val wearMin = if (settings.demoMode && db.wearMinutesSince(since24h) == 0L) usage.sumOf { it.totalMinutes } else db.wearMinutesSince(since24h)
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 4.dp,
            end = 16.dp,
            bottom = 10.dp + LocalBottomBarInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionCard(modifier = Modifier.weight(1f)) {
                    Text("Wear time · 24h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Text("${wearMin / 60}h ${wearMin % 60}m", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                }
                SectionCard(modifier = Modifier.weight(1f)) {
                    Text("Drops · 24h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "L $leftDrops · R $rightDrops",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (leftDrops + rightDrops >= 4) OpenHearColors.Amber else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel(
                    title = "Battery · 24h",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LegendDot(OpenHearColors.LeftEar, "Left")
                            LegendDot(OpenHearColors.RightEar, "Right")
                        }
                    },
                )
                SectionCard {
                    BatteryHistoryChart(samples = samples)
                }
            }
        }

        if (usage.isNotEmpty()) {
            item {
                val maxMin = usage.maxOf { it.totalMinutes }.coerceAtLeast(1L)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Program Usage · 24h")
                    SectionCard {
                        usage.forEachIndexed { idx, row ->
                            if (idx > 0) Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(row.programName, style = MaterialTheme.typography.bodySmall)
                                Text("${row.totalMinutes / 60}h ${row.totalMinutes % 60}m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { row.totalMinutes.toFloat() / maxMin.toFloat() },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel(
                    title = "Connection Log",
                    trailing = if (events.isNotEmpty()) {
                        {
                            TextButton(
                                onClick = { db.clearAll(); refreshKey++ },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.height(26.dp),
                            ) { Text("Clear", style = MaterialTheme.typography.labelSmall) }
                        }
                    } else null,
                )
                SectionCard {
                    if (events.isEmpty()) {
                        Text("No connection events yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        events.take(20).forEachIndexed { idx, ev ->
                            if (idx > 0) HairlineDivider(Modifier.padding(vertical = 6.dp))
                            val color = when (ev.event) {
                                "CONNECTED" -> OpenHearColors.Mint
                                "DISCONNECTED", "AUTH_ERROR" -> OpenHearColors.Coral
                                "TAKEN_OVER" -> OpenHearColors.Amber
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${ev.side.take(1)} · ${ev.event}", style = MaterialTheme.typography.labelLarge, color = color)
                                    Text(ev.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(timeFmt.format(Date(ev.timestampMs)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun ButtonsTab(caps: AidCapabilities) {
    val context = LocalContext.current
    val store = remember { ButtonMappingStore.get(context) }
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val version by store.version.collectAsState()
    var picking by remember { mutableStateOf<Pair<Side, ButtonGesture>?>(null) }
    val hasNotifAccess = MediaBridgeService.instance != null
    val sides = remember(caps.availableSides) {
        listOf(Side.LEFT, Side.RIGHT).filter { it in caps.availableSides }
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 4.dp,
            end = 16.dp,
            bottom = 10.dp + LocalBottomBarInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!hasNotifAccess) {
            item {
                SectionCard {
                    Text(
                        "Notification access enables reliable media play/pause and track skipping from your aid buttons.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) {
                        Text("Enable Notification Access")
                    }
                }
            }
        }

        items(sides, key = { it.name }) { side ->
            val accent = if (side == Side.LEFT) OpenHearColors.LeftEar else OpenHearColors.RightEar
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("${side.label} Aid")
                SectionCard {
                    ButtonGesture.entries.forEachIndexed { idx, gesture ->
                        if (idx > 0) HairlineDivider(Modifier.padding(vertical = 2.dp))
                        val current = remember(version) { store.get(side, gesture) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { picking = side to gesture }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(gesture.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                current.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (current == MappedAction.AID_DEFAULT) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                            )
                        }
                    }
                }
            }
        }

        item {
            var url by remember(settings.buttonWebhookUrl) { mutableStateOf(settings.buttonWebhookUrl) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Webhook")
                SectionCard {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it; prefs.update { s -> s.copy(buttonWebhookUrl = it) } },
                        label = { Text("Button webhook URL (optional)") },
                        placeholder = { Text("Defaults to Home Assistant URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { store.resetAll() }) { Text("Reset mappings to default") }
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }

    picking?.let { (side, gesture) ->
        val selected = store.get(side, gesture)
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text("${side.label} · ${gesture.label}") },
            text = {
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    items(MappedAction.entries) { action ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    store.set(side, gesture, action)
                                    picking = null
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = action == selected,
                                onClick = {
                                    store.set(side, gesture, action)
                                    picking = null
                                },
                            )
                            Column(modifier = Modifier.padding(start = 6.dp)) {
                                Text(action.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(action.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text("Close") } },
        )
    }
}
