package com.openhear.app.ui.screens

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openhear.app.BuildConfig
import com.openhear.app.ble.PairStep
import com.openhear.app.ble.PairingManager
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.LiveChipMode
import com.openhear.app.data.LivePrimaryAction
import com.openhear.app.data.PreferencesStore
import com.openhear.app.data.ThemeMode
import com.openhear.app.extras.ControlReceiver
import com.openhear.app.extras.HomeAssistantPublisher
import com.openhear.app.extras.MediaBridgeService
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.WearSyncBridge
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Frames
import com.openhear.protocol.Handles
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(
    hasBluetoothPermission: Boolean,
    onRequestPermissions: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val pm = remember { PairingManager.get(context) }
    val pairState by pm.state.collectAsState()
    val scanHits by pm.scanHits.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()
    val logs by OpenHearService.log.collectAsState()
    val rawReads by OpenHearService.rawHandleReads.collectAsState()
    val scanProgress by OpenHearService.handleScanProgress.collectAsState()
    val livePromoted by OpenHearService.liveUpdatePromoted.collectAsState()
    val allScenes by remember { FavoriteStore.get(context) }.favorites.collectAsState()
    val watches by WearSyncBridge.connectedWatches.collectAsState()
    val lastSynced by WearSyncBridge.lastSyncedAtMs.collectAsState()
    val lastPong by WearSyncBridge.lastPongAtMs.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    var canPostLiveUpdates by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                (context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true),
        )
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                canPostLiveUpdates = context.getSystemService(NotificationManager::class.java)
                    ?.canPostPromotedNotifications() == true
                OpenHearService.requestSyncNow.tryEmit(Unit)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var refreshCandidates by remember { mutableIntStateOf(0) }
    val bondedList = remember(hasBluetoothPermission, refreshCandidates, pairState.step) {
        if (hasBluetoothPermission) pm.bondedCandidates() else emptyList()
    }
    var haStatus by remember { mutableStateOf<String?>(null) }
    var watchStatus by remember { mutableStateOf<String?>(null) }
    var showLogs by remember { mutableStateOf(false) }
    var handleInput by remember { mutableStateOf("73") }
    var showIntentDocs by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { WearSyncBridge.refreshNodes(context) }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Text("Setup", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Pairing, Wear OS sync, alerts, automations & diagnostics",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Pairing Wizard Card
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.BluetoothSearching, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Hearing Aid Pairing", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:dk.resound.smart3d"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }) { Text("Smart 3D Info") }
                }
                Text(
                    "One-time GN trusted bond per ear (ECDH P-256). Force-stop Smart 3D first so it doesn't compete for the 0xFEFE link. Keys stay hardware-sealed in Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Active pairing state card
                if (pairState.step != PairStep.IDLE && pairState.step != PairStep.SCANNING) {
                    Spacer(Modifier.height(10.dp))
                    val color = when (pairState.step) {
                        PairStep.DONE -> OpenHearColors.Mint
                        PairStep.FAILED -> OpenHearColors.Coral
                        PairStep.WAIT_FOR_RESTART -> OpenHearColors.Amber
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (pairState.step == PairStep.DONE) Icon(Icons.Rounded.CheckCircle, null, tint = color, modifier = Modifier.size(18.dp))
                                if (pairState.step == PairStep.FAILED) Icon(Icons.Rounded.ErrorOutline, null, tint = color, modifier = Modifier.size(18.dp))
                                Text(
                                    pairState.step.name.replace('_', ' '),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = color,
                                )
                            }
                            Text(pairState.message, style = MaterialTheme.typography.bodySmall)
                            pairState.protocolInfo?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (pairState.step !in setOf(PairStep.DONE, PairStep.FAILED)) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                TextButton(onClick = { pm.cancel() }) { Text("Cancel") }
                            } else {
                                TextButton(onClick = { pm.clearResult(); refreshCandidates++ }) { Text("Dismiss") }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                if (!hasBluetoothPermission) {
                    Button(onClick = onRequestPermissions) { Text("Grant Bluetooth Permission") }
                } else {
                    if (bondedList.isNotEmpty()) {
                        Text("Paired in Android Bluetooth", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        bondedList.forEach { hit ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        val savedSide = (sidesMap[hit.address] ?: prefs.sideOf(hit.address))?.label
                                        Text(
                                            buildString {
                                                append(hit.name ?: "Hearing Aid")
                                                if (savedSide != null) append(" · $savedSide")
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            "${hit.address} · ${if (hit.gnBonded) "Bonded ✓" else "Needs boot bond"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (hit.gnBonded) OpenHearColors.Mint else OpenHearColors.Amber,
                                        )
                                    }
                                    if (hit.gnBonded) {
                                        OutlinedButton(onClick = { pm.pair(hit.address) }) { Text("Re-pair") }
                                    } else {
                                        Button(onClick = {
                                            if (settings.demoMode) OpenHearService.send(Cmd.SetDemoMode(false))
                                            pm.pair(hit.address)
                                        }) { Text("Pair") }
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            "No Android-bonded hearing aids detected. Pair in Android Bluetooth Settings or scan below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            if (pairState.step == PairStep.SCANNING) pm.stopScan() else pm.startScan()
                        }) {
                            Text(if (pairState.step == PairStep.SCANNING) "Stop Scan" else "BLE Scan")
                        }
                        TextButton(onClick = { refreshCandidates++ }) { Text("Refresh List") }
                    }

                    if (scanHits.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        scanHits.forEach { hit ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(hit.name ?: "GN Aid", style = MaterialTheme.typography.bodyMedium)
                                    Text("${hit.address} · ${hit.rssi ?: "?"} dBm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Button(onClick = { pm.pair(hit.address) }) { Text("Pair") }
                            }
                        }
                    }
                }
            }
        }

        // Accelerometer Tap Controls (Handle 66)
        val tapAids = uiMap.entries.filter { it.value.tap != null }
        if (tapAids.isNotEmpty()) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.TouchApp, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Ear Tap Controls", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(6.dp))
                    tapAids.forEach { (addr, st) ->
                        val v = st.tap ?: return@forEach
                        val side = (sidesMap[addr] ?: prefs.sideOf(addr))?.label ?: addr.takeLast(5)
                        Text(side, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (Frames.tapAllowCalls(v)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Double-tap to answer / end calls", style = MaterialTheme.typography.bodySmall)
                                Switch(
                                    checked = Frames.tapCallsEnabled(v),
                                    onCheckedChange = { on -> OpenHearService.send(Cmd.Tap(addr, calls = on)) },
                                )
                            }
                        }
                        if (Frames.tapAllowProgram(v)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Double-tap to switch program", style = MaterialTheme.typography.bodySmall)
                                Switch(
                                    checked = Frames.tapProgramEnabled(v),
                                    onCheckedChange = { on -> OpenHearService.send(Cmd.Tap(addr, program = on)) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Wear OS Companion Card
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Watch, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Wear OS Companion", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(4.dp))
                if (watches.isEmpty()) {
                    Text(
                        "No Wear OS watch reported connected via Data Layer yet. Install the OpenHear Wear APK on your Pixel Watch 5 (same app ID) for instant wrist control.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    watches.forEach { w ->
                        Text(
                            "• ${w.name} (${if (w.nearby) "nearby Bluetooth" else "cloud relay"})",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpenHearColors.Mint,
                        )
                    }
                }
                if (lastSynced > 0L) {
                    Text(
                        "Last state push: ${timeFmt.format(Date(lastSynced))}" +
                            if (lastPong > 0L) " · Watch pong: ${timeFmt.format(Date(lastPong))}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                watchStatus?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            val n = WearSyncBridge.sendPing(context)
                            watchStatus = if (n > 0) "Synced & pinged $n watch(es)." else "No reachable watch node."
                        }
                    }) { Text("Sync & Ping Watch") }
                }
            }
        }

        // Live Update Pill (Android 16/17 camera-cutout capsule)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            item {
                val hasNotifAccess = MediaBridgeService.instance != null
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Bolt, null, tint = MaterialTheme.colorScheme.primary)
                            Text("Live Update Pill", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = when {
                                !settings.liveUpdatePillEnabled -> "Off"
                                !canPostLiveUpdates -> "Permission needed"
                                livePromoted -> "Active ✓"
                                else -> "Ready"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                !settings.liveUpdatePillEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                !canPostLiveUpdates -> OpenHearColors.Amber
                                livePromoted -> OpenHearColors.Mint
                                else -> MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Shows battery, live volume bar, and quick pill buttons around your front camera and on the lock screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    ToggleRow("Show Live Update pill", "Use OpenHear's promoted capsule when aids connect", settings.liveUpdatePillEnabled) { on ->
                        prefs.update { it.copy(liveUpdatePillEnabled = on) }
                    }
                    if (!canPostLiveUpdates) {
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }.onFailure {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                        }) { Text("Allow \"Show live updates\"") }
                    }
                    if (settings.liveUpdatePillEnabled) {
                        Spacer(Modifier.height(8.dp))
                        Text("Camera pill readout (shows MUTE when muted)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiveChipMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.liveChipMode() == mode,
                                    onClick = { prefs.update { it.copy(liveUpdateChipMode = mode.name) } },
                                    label = { Text(mode.label) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Pop-out controls layout", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            LivePrimaryAction.entries.forEach { act ->
                                FilterChip(
                                    selected = settings.livePrimaryAction() == act,
                                    onClick = { prefs.update { it.copy(liveUpdatePrimaryAction = act.name) } },
                                    label = { Text(act.label) },
                                )
                            }
                        }
                        Text(
                            text = when (settings.livePrimaryAction()) {
                                LivePrimaryAction.SCENE_PICKER -> "Buttons: [Scenes popup] [−] [+]. Tap [Scenes] for a floating overlay right under the camera."
                                LivePrimaryAction.DIRECT_SCENES -> "Buttons: up to 3 favorite scenes right inside the pill for 1-tap switching (active highlighted)."
                                LivePrimaryAction.CYCLE_SCENE -> "Buttons: [★ Next favorite] [−] [+]. Rotates through your chosen favorite scenes."
                                LivePrimaryAction.NEXT_PROGRAM -> "Buttons: [Next program] [−] [+]."
                                LivePrimaryAction.MUTE -> "Buttons: [Mute / Unmute] [−] [+]."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        if (allScenes.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Favorite scenes (pill & watch complication)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (settings.liveUpdateSceneIds.isNotEmpty()) {
                                    TextButton(
                                        onClick = { prefs.update { it.copy(liveUpdateSceneIds = emptyList()) } },
                                        modifier = Modifier.height(26.dp),
                                    ) { Text("Use pinned", style = MaterialTheme.typography.labelSmall) }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                allScenes.forEach { sc ->
                                    val order = settings.liveUpdateSceneIds.indexOf(sc.id)
                                    val picked = order >= 0
                                    FilterChip(
                                        selected = picked,
                                        onClick = {
                                            prefs.update { cur ->
                                                val next = cur.liveUpdateSceneIds.toMutableList()
                                                if (picked) next.remove(sc.id) else next.add(sc.id)
                                                cur.copy(liveUpdateSceneIds = next)
                                            }
                                        },
                                        label = {
                                            Text(if (picked) "${order + 1} · ${sc.name}" else sc.name)
                                        },
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    settings.liveUpdateSceneIds.isEmpty() ->
                                        "Defaulting to your pinned scenes. Tap any scene above to choose custom pill favorites."
                                    settings.livePrimaryAction() == LivePrimaryAction.DIRECT_SCENES && settings.liveUpdateSceneIds.size > 3 ->
                                        "First 3 appear directly inside the pill; all ${settings.liveUpdateSceneIds.size} appear in the popup picker."
                                    else ->
                                        "${settings.liveUpdateSceneIds.size} favorite(s) selected in numbered order."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        ToggleRow(
                            "Replace system hearing-aid pill",
                            "Auto-snooze Android's duplicate capsule while OpenHear's pill is active",
                            settings.hideSystemHearingPill,
                        ) { on ->
                            prefs.update { it.copy(hideSystemHearingPill = on) }
                            if (on) MediaBridgeService.syncSystemHearingPill(context)
                        }
                        if (settings.hideSystemHearingPill && !hasNotifAccess) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }) { Text("Enable Notification Access") }
                        }
                        if (canPostLiveUpdates) {
                            TextButton(onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }) { Text("Android Live Update settings") }
                        }
                    }
                }
            }
        }

        // Alerts & Feedback
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Notifications, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Alerts & Feedback", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                ToggleRow("Confirmation chime in aids", "Short beep after EQ / filter changes", settings.confirmationTone) { on ->
                    prefs.update { it.copy(confirmationTone = on) }
                }
                ToggleRow("Low battery alert (${settings.lowBatteryAlertPercent}%)", "Notify when either aid drops low", settings.lowBatteryAlertEnabled) { on ->
                    prefs.update { it.copy(lowBatteryAlertEnabled = on) }
                }
                if (settings.lowBatteryAlertEnabled) {
                    Slider(
                        value = settings.lowBatteryAlertPercent.toFloat(),
                        onValueChange = { v -> prefs.update { it.copy(lowBatteryAlertPercent = v.roundToInt()) } },
                        valueRange = 10f..40f,
                        steps = 5,
                    )
                }
                ToggleRow("Frequent BLE drop alert (${settings.frequentDropAlertThreshold}/hr)", "Warn when an aid disconnects repeatedly", settings.disconnectAlertEnabled) { on ->
                    prefs.update { it.copy(disconnectAlertEnabled = on) }
                }
                ToggleRow("Receiver health warning", "Alert if RIE speaker wire detaches or mismatches", settings.receiverErrorAlertEnabled) { on ->
                    prefs.update { it.copy(receiverErrorAlertEnabled = on) }
                }
            }
        }

        // Appearance
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Palette, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.theme() == mode,
                            onClick = { prefs.update { it.copy(themeMode = mode.name) } },
                            label = { Text(mode.label) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                ToggleRow("Material You dynamic color", "Derive accent colors from wallpaper", settings.dynamicColor) { on ->
                    prefs.update { it.copy(dynamicColor = on) }
                }
            }
        }

        // Home Assistant & Tasker Integrations
        item {
            var url by remember(settings.haWebhookUrl) { mutableStateOf(settings.haWebhookUrl) }
            var token by remember(settings.haBearerToken) { mutableStateOf(settings.haBearerToken) }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Home, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Home Assistant & Tasker", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; prefs.update { s -> s.copy(haWebhookUrl = it) } },
                    label = { Text("Webhook URL") },
                    placeholder = { Text("https://ha.example.com/api/webhook/openhear") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it; prefs.update { s -> s.copy(haBearerToken = it) } },
                    label = { Text("Bearer token (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                ToggleRow("Auto-publish telemetry", "POST battery, program, mute & RSSI on changes (max 1/2 min)", settings.haAutoPublish) { on ->
                    prefs.update { it.copy(haAutoPublish = on) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            val snap = WearSyncBridge.buildSnapshot(context)
                            val res = withContext(Dispatchers.IO) { HomeAssistantPublisher.publishSnapshot(context, snap) }
                            haStatus = res.fold({ "Published: $it" }, { "Failed: ${it.message}" })
                        }
                    }) { Text("Test Publish") }
                    haStatus?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                }

                Spacer(Modifier.height(10.dp))
                ToggleRow("External Tasker / Intent API", "Allow broadcast intents from Tasker / Automate / ADB", settings.externalIntentsEnabled) { on ->
                    prefs.update { it.copy(externalIntentsEnabled = on) }
                }
                TextButton(onClick = { showIntentDocs = !showIntentDocs }) {
                    Text(if (showIntentDocs) "Hide intent actions" else "Show Tasker intent actions")
                }
                if (showIntentDocs) {
                    val doc = remember {
                        """
                        Package: com.openhear.app
                        • ${ControlReceiver.ACTION_TOGGLE_MUTE}
                        • ${ControlReceiver.ACTION_MUTE} / ACTION_UNMUTE
                        • ${ControlReceiver.ACTION_VOLUME_UP} / ACTION_VOLUME_DOWN
                        • ${ControlReceiver.ACTION_SET_VOLUME} (int extra: step=1..13)
                        • ${ControlReceiver.ACTION_SET_PROGRAM} (int extra: index=0..3)
                        • ${ControlReceiver.ACTION_NEXT_PROGRAM}
                        • ${ControlReceiver.ACTION_APPLY_SCENE} (string extra: name)
                        • ${ControlReceiver.ACTION_CYCLE_SCENE}
                        • ${ControlReceiver.ACTION_RESET_SOUND}
                        • ${ControlReceiver.ACTION_CHIRP} (extras: side=left|right|both, repeat=1..5)
                        """.trimIndent()
                    }
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Text(doc, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        }

        // Demo Mode & Diagnostics
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Science, null, tint = OpenHearColors.Amber)
                    Text("Demo Mode & Diagnostics", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                ToggleRow("Interactive Demo Mode", "Simulate a connected ReSound Vivia 9 pair", settings.demoMode) { on ->
                    prefs.update { it.copy(demoMode = on) }
                    OpenHearService.send(Cmd.SetDemoMode(on))
                }
                if (settings.demoMode) {
                    OutlinedButton(onClick = { OpenHearService.send(Cmd.ToggleDemoStream) }) {
                        Text("Cycle Simulated Stream (Off / LE Audio / TV / Auracast)")
                    }
                }

                val connectedAddr = uiMap.keys.firstOrNull { !it.startsWith("DEMO:") }
                if (connectedAddr != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Read-only GN Handle Inspector", style = MaterialTheme.typography.titleSmall)
                        if (rawReads.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { OpenHearService.rawHandleReads.value = emptyMap() }) {
                                    Text("Clear")
                                }
                                IconButton(onClick = {
                                    val dump = rawReads.entries
                                        .sortedBy { it.key }
                                        .joinToString("\n") { (h, hex) -> "H$h (${Handles.names[h] ?: "unknown"}): $hex" }
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    cm?.setPrimaryClip(ClipData.newPlainText("OpenHear Handle Dump", dump))
                                }) {
                                    Icon(Icons.Rounded.ContentCopy, "Copy handle dump")
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = handleInput,
                            onValueChange = { handleInput = it.filter(Char::isDigit).take(3) },
                            label = { Text("Handle #") },
                            singleLine = true,
                            modifier = Modifier.width(104.dp),
                        )
                        OutlinedButton(onClick = {
                            val h = handleInput.toIntOrNull() ?: return@OutlinedButton
                            if (h in 1..127) OpenHearService.send(Cmd.ReadRawHandle(connectedAddr, h))
                        }) { Text("Read") }
                        if (scanProgress != null) {
                            OutlinedButton(onClick = { OpenHearService.send(Cmd.CancelScanHandles) }) {
                                Text("Stop")
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(
                            enabled = scanProgress == null,
                            onClick = {
                                OpenHearService.send(
                                    Cmd.ScanHandles(
                                        address = connectedAddr,
                                        handles = listOf(36, 37, 38, 42, 50, 51, 60, 66, 67, 70, 72),
                                    ),
                                )
                            },
                        ) { Text("Read Known 36..72") }
                        OutlinedButton(
                            enabled = scanProgress == null,
                            onClick = { OpenHearService.send(Cmd.ScanHandles(connectedAddr, 1, 33)) },
                        ) { Text("1..33") }
                        OutlinedButton(
                            enabled = scanProgress == null,
                            onClick = { OpenHearService.send(Cmd.ScanHandles(connectedAddr, 35, 74)) },
                        ) { Text("35..74") }
                    }
                    Text(
                        "Auto-resumes if a handle drops BLE. Skips DFU (49), button (53), Auracast CP (73), and fitting lock (74). Strictly read-only.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    scanProgress?.let { progress ->
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            progress,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (rawReads.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                rawReads.entries.sortedBy { it.key }.forEach { (h, hex) ->
                                    Text(
                                        "H$h (${Handles.names[h] ?: "unknown"}): $hex",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showLogs = !showLogs }) {
                        Icon(Icons.Rounded.Terminal, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (showLogs) "Hide Live Log (${logs.size})" else "Show Live Log (${logs.size})")
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("OpenHear Log", logs.joinToString("\n")))
                    }) {
                        Icon(Icons.Rounded.ContentCopy, "Copy logs")
                    }
                }
                if (showLogs) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            logs.takeLast(35).asReversed().forEach { line ->
                                Text(
                                    line,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    "OpenHear v${BuildConfig.VERSION_NAME} · MIT License · Local-only BLE (no cloud, no ads). GN protocol interoperability adapted from jooray/i-hear-you (MIT).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item { Spacer(Modifier.height(14.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
