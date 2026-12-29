package com.openhear.app.ui.screens

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.openhear.app.BuildConfig
import com.openhear.app.ble.PairStep
import com.openhear.app.ble.PairingManager
import com.openhear.app.data.ButtonMappingStore
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.LiveChipMode
import com.openhear.app.data.LivePrimaryAction
import com.openhear.app.data.PreferencesStore
import com.openhear.app.data.RestoreOptions
import com.openhear.app.data.SettingsBackup
import com.openhear.app.data.SettingsBackupCodec
import com.openhear.app.data.SettingsBackupStore
import com.openhear.app.ble.HandleDiffKind
import com.openhear.app.ble.HandleInspector
import com.openhear.app.ble.HandleReadStatus
import com.openhear.app.ble.HandleSnapshot
import com.openhear.app.data.SurfaceStyle
import com.openhear.app.data.ThemeMode
import com.openhear.app.data.ThemePalette
import com.openhear.app.extras.ControlReceiver
import com.openhear.app.extras.HomeAssistantPublisher
import com.openhear.app.extras.MediaBridgeService
import com.openhear.app.service.AidCapabilities
import com.openhear.app.service.AudioRoutingController
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.RoutingChannel
import com.openhear.app.service.ShizukuBridgeStatus
import com.openhear.app.service.WearSyncBridge
import com.openhear.app.ui.components.HairlineDivider
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.components.SectionLabel
import com.openhear.app.ui.theme.LocalBottomBarInset
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Frames
import com.openhear.protocol.Handles
import com.openhear.protocol.Side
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
    val infoMap by OpenHearService.info.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()
    val logs by OpenHearService.log.collectAsState()
    val rawReads by OpenHearService.rawHandleReads.collectAsState()
    val scanProgress by OpenHearService.handleScanProgress.collectAsState()
    val scanAddr by OpenHearService.handleScanAddress.collectAsState()
    val livePromoted by OpenHearService.liveUpdatePromoted.collectAsState()
    val allScenes by remember { FavoriteStore.get(context) }.favorites.collectAsState()
    val buttonStore = remember { ButtonMappingStore.get(context) }
    val buttonVersion by buttonStore.version.collectAsState()
    val customButtonCount = remember(buttonVersion) { buttonStore.customCount() }
    val watches by WearSyncBridge.connectedWatches.collectAsState()
    val lastSynced by WearSyncBridge.lastSyncedAtMs.collectAsState()
    val lastPong by WearSyncBridge.lastPongAtMs.collectAsState()
    val routingState by AudioRoutingController.state.collectAsState()

    val caps = remember(uiMap, infoMap, sidesMap, settings.demoMode) {
        AidCapabilities.resolve(uiMap, infoMap, sidesMap, prefs::sideOf, settings.demoMode)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var canPostLiveUpdates by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                (context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true),
        )
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                AudioRoutingController.refresh(context)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    canPostLiveUpdates = context.getSystemService(NotificationManager::class.java)
                        ?.canPostPromotedNotifications() == true
                    OpenHearService.requestSyncNow.tryEmit(Unit)
                }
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
    var showDiagnostics by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var handleInput by remember { mutableStateOf("30") }
    var selectedInspectAddr by remember { mutableStateOf<String?>(null) }
    var handleBaseline by remember { mutableStateOf<HandleSnapshot?>(null) }
    var showDiffOnly by remember { mutableStateOf(false) }
    var showHandleErrors by remember { mutableStateOf(false) }
    var copiedHint by remember { mutableStateOf<String?>(null) }
    var showIntentDocs by remember { mutableStateOf(false) }
    var includeBackupSecrets by remember { mutableStateOf(true) }
    var backupStatus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var pendingRestore by remember { mutableStateOf<SettingsBackup?>(null) }
    var restoreReplaceScenes by remember { mutableStateOf(true) }
    var restoreSecrets by remember { mutableStateOf(true) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                SettingsBackupStore.exportToUri(context, uri, includeBackupSecrets)
            }
            backupStatus = res.fold(
                onSuccess = { s ->
                    "Exported ${s.sceneCount} scene(s) & ${s.customButtonCount} custom button(s)" +
                        (if (s.includesSecrets) " (with webhooks & codes)." else " (without secrets).") to false
                },
                onFailure = { e -> (e.message ?: "Export failed.") to true },
            )
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) { SettingsBackupStore.readFromUri(context, uri) }
            res.fold(
                onSuccess = { parsed ->
                    backupStatus = null
                    restoreReplaceScenes = true
                    restoreSecrets = parsed.includesSecrets
                    pendingRestore = parsed
                },
                onFailure = { e ->
                    backupStatus = (e.message ?: "Could not read backup file.") to true
                },
            )
        }
    }

    LaunchedEffect(Unit) { WearSyncBridge.refreshNodes(context) }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val dateTimeFmt = remember { SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault()) }
    val darkPreview = when (settings.theme()) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK, ThemeMode.OLED -> true
        ThemeMode.LIGHT -> false
    }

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
            Text(
                "Setup",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        // Appearance & Theming
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Appearance")
                SectionCard {
                    Text("Theme", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = settings.theme() == mode,
                                onClick = { prefs.update { it.copy(themeMode = mode.name) } },
                                shape = SegmentedButtonDefaults.itemShape(idx, ThemeMode.entries.size),
                                icon = {},
                                label = { Text(mode.label, maxLines = 1) },
                            )
                        }
                    }

                    HairlineDivider(Modifier.padding(vertical = 12.dp))

                    Text("Color Palette", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            item(key = "dynamic") {
                                val selected = settings.dynamicColor
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.clickable {
                                        prefs.update { it.copy(dynamicColor = true) }
                                    },
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer)
                                            .then(
                                                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                                else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (selected) Icons.Rounded.Check else Icons.Rounded.Wallpaper,
                                            contentDescription = "Wallpaper color",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Wallpaper",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                        items(ThemePalette.entries, key = { it.name }) { pal ->
                            val selected = !settings.dynamicColor && settings.palette() == pal
                            val (primarySwatch, secondarySwatch) = OpenHearColors.swatchFor(pal, darkPreview)
                            PaletteSwatchItem(
                                label = pal.label,
                                primaryColor = primarySwatch,
                                secondaryColor = secondarySwatch,
                                selected = selected,
                                onClick = {
                                    prefs.update { it.copy(dynamicColor = false, themePalette = pal.name) }
                                },
                            )
                        }
                    }

                    HairlineDivider(Modifier.padding(vertical = 12.dp))

                    Text("Surface Style", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SurfaceStyle.entries.forEachIndexed { idx, style ->
                            SegmentedButton(
                                selected = settings.surfaceStyle() == style,
                                onClick = { prefs.update { it.copy(surfaceStyle = style.name) } },
                                shape = SegmentedButtonDefaults.itemShape(idx, SurfaceStyle.entries.size),
                                icon = {},
                                label = { Text(style.label, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }

        // Hearing Aid Pairing
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel(
                    title = "Hearing Aids",
                    trailing = {
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:dk.resound.smart3d"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.height(26.dp),
                        ) { Text("Smart 3D Info", style = MaterialTheme.typography.labelSmall) }
                    },
                )
                SectionCard {
                    Text(
                        "One-time trusted bond per ear. Force-stop Smart 3D first so it doesn't compete for BLE.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (pairState.step != PairStep.IDLE && pairState.step != PairStep.SCANNING) {
                        Spacer(Modifier.height(10.dp))
                        val color = when (pairState.step) {
                            PairStep.DONE -> OpenHearColors.Mint
                            PairStep.FAILED -> OpenHearColors.Coral
                            PairStep.WAIT_FOR_RESTART -> OpenHearColors.Amber
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (pairState.step == PairStep.DONE) Icon(Icons.Rounded.CheckCircle, null, tint = color, modifier = Modifier.size(16.dp))
                                    if (pairState.step == PairStep.FAILED) Icon(Icons.Rounded.ErrorOutline, null, tint = color, modifier = Modifier.size(16.dp))
                                    Text(pairState.step.name.replace('_', ' '), style = MaterialTheme.typography.titleSmall, color = color)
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
                        Button(onClick = onRequestPermissions) { Text("Allow Bluetooth") }
                    } else {
                        if (bondedList.isNotEmpty()) {
                            bondedList.forEachIndexed { idx, hit ->
                                if (idx > 0) HairlineDivider(Modifier.padding(vertical = 8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                        val savedSide = (sidesMap[hit.address] ?: prefs.sideOf(hit.address))?.label
                                        Text(
                                            buildString {
                                                append(hit.name ?: "Hearing Aid")
                                                if (savedSide != null) append(" · $savedSide")
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            "${hit.address} · ${if (hit.gnBonded) "Bonded" else "Needs bond"}",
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
                        } else {
                            Text(
                                "No Bluetooth-paired hearing aids found. Pair in Android Bluetooth Settings or scan below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                if (pairState.step == PairStep.SCANNING) pm.stopScan() else pm.startScan()
                            }) {
                                Text(if (pairState.step == PairStep.SCANNING) "Stop Scan" else "BLE Scan")
                            }
                            TextButton(onClick = { refreshCandidates++ }) { Text("Refresh") }
                        }

                        if (scanHits.isNotEmpty()) {
                            HairlineDivider(Modifier.padding(vertical = 8.dp))
                            scanHits.forEach { hit ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(hit.name ?: "Hearing Aid", style = MaterialTheme.typography.bodyMedium)
                                        Text("${hit.address} · ${hit.rssi ?: "?"} dBm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Button(onClick = { pm.pair(hit.address) }) { Text("Pair") }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Accelerometer Tap Controls — ONLY shown when at least one aid exposes controllable tap options
        val tapAids = uiMap.entries.filter { (_, st) ->
            st.tap?.let { v -> Frames.tapAllowCalls(v) || Frames.tapAllowProgram(v) } == true
        }
        if (tapAids.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Ear Tap Controls")
                    SectionCard {
                        tapAids.forEachIndexed { idx, (addr, st) ->
                            val v = st.tap ?: return@forEachIndexed
                            if (idx > 0) HairlineDivider(Modifier.padding(vertical = 8.dp))
                            val side = (sidesMap[addr] ?: prefs.sideOf(addr))?.label ?: addr.takeLast(5)
                            Text(side, style = MaterialTheme.typography.titleSmall)
                            if (Frames.tapAllowCalls(v)) {
                                ToggleRow("Double-tap for calls", "Answer or end phone calls", Frames.tapCallsEnabled(v)) { on ->
                                    OpenHearService.send(Cmd.Tap(addr, calls = on))
                                }
                            }
                            if (Frames.tapAllowProgram(v)) {
                                ToggleRow("Double-tap for program", "Switch to next program", Frames.tapProgramEnabled(v)) { on ->
                                    OpenHearService.send(Cmd.Tap(addr, program = on))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Wear OS Companion
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Wear OS")
                SectionCard {
                    if (watches.isEmpty()) {
                        Text(
                            "No connected watch detected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        watches.forEach { w ->
                            Text(
                                "${w.name} · ${if (w.nearby) "Bluetooth" else "Cloud relay"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = OpenHearColors.Mint,
                            )
                        }
                    }
                    if (lastSynced > 0L) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Synced ${timeFmt.format(Date(lastSynced))}" +
                                if (lastPong > 0L) " · Pong ${timeFmt.format(Date(lastPong))}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    watchStatus?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        scope.launch {
                            val n = WearSyncBridge.sendPing(context)
                            watchStatus = if (n > 0) "Synced $n watch(es)." else "No reachable watch."
                        }
                    }) { Text("Sync & Ping Watch") }
                }
            }
        }

        // Audio Routing (Media & Phone Calls via optional Shizuku bridge)
        item {
            val shizuku = routingState.shizuku
            val statusColor = when (shizuku) {
                ShizukuBridgeStatus.Active -> OpenHearColors.Mint
                ShizukuBridgeStatus.PermissionRequired, ShizukuBridgeStatus.PermissionDenied, ShizukuBridgeStatus.NotRunning -> OpenHearColors.Amber
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel(
                    title = "Audio Routing",
                    trailing = {
                        Text(
                            text = if (settings.demoMode) "Demo" else shizuku.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (settings.demoMode) MaterialTheme.colorScheme.primary else statusColor,
                        )
                    },
                )
                SectionCard {
                    Text(
                        "Media: ${routingState.destinationLabel(RoutingChannel.MEDIA)} · Calls: ${routingState.destinationLabel(RoutingChannel.CALLS)}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        shizuku.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    routingState.lastError?.let { err ->
                        Spacer(Modifier.height(4.dp))
                        Text(err, style = MaterialTheme.typography.labelSmall, color = OpenHearColors.Coral)
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        when (shizuku) {
                            ShizukuBridgeStatus.PermissionRequired -> {
                                Button(onClick = { AudioRoutingController.requestShizukuPermission(context) }) {
                                    Text("Grant Shizuku")
                                }
                            }
                            ShizukuBridgeStatus.PermissionDenied, ShizukuBridgeStatus.NotRunning -> {
                                Button(onClick = { AudioRoutingController.openShizukuApp(context) }) {
                                    Text("Open Shizuku")
                                }
                                OutlinedButton(onClick = { AudioRoutingController.refresh(context) }) {
                                    Text("Refresh")
                                }
                            }
                            else -> Unit
                        }
                        OutlinedButton(onClick = { AudioRoutingController.openSystemHearingSettings(context) }) {
                            Text("Android Audio Settings")
                        }
                    }
                }
            }
        }

        // Live Update Pill (Android 16/17)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            item {
                val hasNotifAccess = MediaBridgeService.instance != null
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(
                        title = "Live Update Pill",
                        trailing = {
                            Text(
                                text = when {
                                    !settings.liveUpdatePillEnabled -> "Off"
                                    !canPostLiveUpdates -> "Permission needed"
                                    livePromoted -> "Active"
                                    else -> "Ready"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    !settings.liveUpdatePillEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                    !canPostLiveUpdates -> OpenHearColors.Amber
                                    livePromoted -> OpenHearColors.Mint
                                    else -> MaterialTheme.colorScheme.primary
                                },
                            )
                        },
                    )
                    SectionCard {
                        ToggleRow("Live Update pill", "Status-bar capsule and lock-screen controls", settings.liveUpdatePillEnabled) { on ->
                            prefs.update { it.copy(liveUpdatePillEnabled = on) }
                        }
                        if (!canPostLiveUpdates) {
                            Spacer(Modifier.height(8.dp))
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
                            }) { Text("Allow Live Updates") }
                        }
                        if (settings.liveUpdatePillEnabled) {
                            HairlineDivider(Modifier.padding(vertical = 8.dp))
                            Text("Pill readout", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                LiveChipMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = settings.liveChipMode() == mode,
                                        onClick = { prefs.update { it.copy(liveUpdateChipMode = mode.name) } },
                                        label = { Text(mode.label) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("Expanded layout", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            if (allScenes.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "Favorite scenes (pill & watch)",
                                        style = MaterialTheme.typography.labelMedium,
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
                                            label = { Text(if (picked) "${order + 1} · ${sc.name}" else sc.name) },
                                        )
                                    }
                                }
                            }
                            HairlineDivider(Modifier.padding(vertical = 8.dp))
                            ToggleRow(
                                "Replace system hearing pill",
                                "Snooze Android's duplicate capsule while active",
                                settings.hideSystemHearingPill,
                            ) { on ->
                                prefs.update { it.copy(hideSystemHearingPill = on) }
                                if (on) MediaBridgeService.syncSystemHearingPill(context)
                            }
                            if (settings.hideSystemHearingPill && !hasNotifAccess) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }) { Text("Enable Notification Access") }
                            }
                        }
                    }
                }
            }
        }

        // Alerts & Feedback (capability-filtered)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Alerts & Feedback")
                SectionCard {
                    var needsDivider = false
                    if (caps.supportsChirp) {
                        ToggleRow("Confirmation chime", "Short beep in aids after EQ or filter changes", settings.confirmationTone) { on ->
                            prefs.update { it.copy(confirmationTone = on) }
                        }
                        needsDivider = true
                    }
                    if (needsDivider) HairlineDivider(Modifier.padding(vertical = 4.dp))
                    ToggleRow("Low battery alert (${settings.lowBatteryAlertPercent}%)", "Notify when either aid runs low", settings.lowBatteryAlertEnabled) { on ->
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
                    HairlineDivider(Modifier.padding(vertical = 4.dp))
                    ToggleRow("Frequent drop alert (${settings.frequentDropAlertThreshold}/hr)", "Notify on repeated disconnects", settings.disconnectAlertEnabled) { on ->
                        prefs.update { it.copy(disconnectAlertEnabled = on) }
                    }
                    if (caps.supportsReceiverCheck) {
                        HairlineDivider(Modifier.padding(vertical = 4.dp))
                        ToggleRow("Receiver health alert", "Notify if speaker wire detaches or mismatches", settings.receiverErrorAlertEnabled) { on ->
                            prefs.update { it.copy(receiverErrorAlertEnabled = on) }
                        }
                    }
                }
            }
        }

        // Home Assistant & Tasker Integrations
        item {
            var url by remember(settings.haWebhookUrl) { mutableStateOf(settings.haWebhookUrl) }
            var token by remember(settings.haBearerToken) { mutableStateOf(settings.haBearerToken) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Home Assistant & Tasker")
                SectionCard {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it; prefs.update { s -> s.copy(haWebhookUrl = it) } },
                        label = { Text("Webhook URL") },
                        placeholder = { Text("https://ha.example.com/api/webhook/openhear") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it; prefs.update { s -> s.copy(haBearerToken = it) } },
                        label = { Text("Bearer token (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    ToggleRow("Auto-publish telemetry", "POST state updates to Home Assistant", settings.haAutoPublish) { on ->
                        prefs.update { it.copy(haAutoPublish = on) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                val snap = WearSyncBridge.buildSnapshot(context)
                                val res = withContext(Dispatchers.IO) { HomeAssistantPublisher.publishSnapshot(context, snap) }
                                haStatus = res.fold({ "Published ($it)" }, { "Failed: ${it.message}" })
                            }
                        }) { Text("Test Publish") }
                        haStatus?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                    }

                    HairlineDivider(Modifier.padding(vertical = 10.dp))
                    ToggleRow("External Intent API", "Accept broadcast intents from Tasker / Automate", settings.externalIntentsEnabled) { on ->
                        prefs.update { it.copy(externalIntentsEnabled = on) }
                    }
                    TextButton(
                        onClick = { showIntentDocs = !showIntentDocs },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        Text(if (showIntentDocs) "Hide intent actions" else "Show intent actions", style = MaterialTheme.typography.labelMedium)
                    }
                    if (showIntentDocs) {
                        val doc = remember {
                            """
                            Package: com.openhear.app
                            • ${ControlReceiver.ACTION_TOGGLE_MUTE}
                            • ${ControlReceiver.ACTION_MUTE} / ACTION_UNMUTE
                            • ${ControlReceiver.ACTION_VOLUME_UP} / ACTION_VOLUME_DOWN
                            • ${ControlReceiver.ACTION_SET_VOLUME} (step=1..13)
                            • ${ControlReceiver.ACTION_SET_PROGRAM} (index=0..3)
                            • ${ControlReceiver.ACTION_NEXT_PROGRAM}
                            • ${ControlReceiver.ACTION_APPLY_SCENE} (name)
                            • ${ControlReceiver.ACTION_CYCLE_SCENE}
                            • ${ControlReceiver.ACTION_RESET_SOUND}
                            • ${ControlReceiver.ACTION_CHIRP} (side, repeat)
                            """.trimIndent()
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                            Text(doc, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            }
        }

        // Settings Backup & Restore
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Backup & Restore")
                SectionCard {
                    Text(
                        "Preferences · ${allScenes.size} scene(s) · $customButtonCount custom button(s)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Export or restore app preferences, themes, scenes, button mappings, and integrations as a portable JSON file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HairlineDivider(Modifier.padding(vertical = 8.dp))
                    ToggleRow(
                        "Include webhooks & broadcast codes",
                        "Home Assistant URL/token, button webhook & saved Auracast passwords. Turn off before sharing.",
                        includeBackupSecrets,
                    ) { on -> includeBackupSecrets = on }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                exportBackupLauncher.launch(SettingsBackupCodec.suggestedFileName())
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = {
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore")
                        }
                    }
                    backupStatus?.let { (msg, isError) ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isError) OpenHearColors.Coral else OpenHearColors.Mint,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Hearing aid BLE bonds stay sealed in Android Keystore and are never exported — re-pair aids once after a clean install.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Collapsible Diagnostics & Demo
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Diagnostics")
                SectionCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDiagnostics = !showDiagnostics },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Developer & BLE Diagnostics", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Demo mode, handle inspector & live log",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            if (showDiagnostics) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (showDiagnostics) {
                        HairlineDivider(Modifier.padding(vertical = 10.dp))
                        ToggleRow("Demo mode", "Simulate a connected hearing aid pair", settings.demoMode) { on ->
                            prefs.update { it.copy(demoMode = on) }
                            OpenHearService.send(Cmd.SetDemoMode(on))
                        }
                        if (settings.demoMode) {
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = { OpenHearService.send(Cmd.ToggleDemoStream) }) {
                                Text("Cycle Simulated Stream")
                            }
                        }

                        val connectedRealAddrs = uiMap.keys
                            .filter { !it.startsWith("DEMO:") }
                            .sortedWith(
                                compareBy(
                                    {
                                        when (sidesMap[it] ?: prefs.sideOf(it)) {
                                            Side.LEFT -> 0
                                            Side.RIGHT -> 1
                                            null -> 2
                                        }
                                    },
                                    { it },
                                ),
                            )
                        val inspectAddr = selectedInspectAddr?.takeIf { it in connectedRealAddrs }
                            ?: connectedRealAddrs.firstOrNull()
                        if (inspectAddr != null) {
                            fun earDisplayLabel(addr: String): String {
                                val side = sidesMap[addr] ?: prefs.sideOf(addr)
                                val short = addr.takeLast(5)
                                return if (side != null) "${side.label} ($short)" else short
                            }
                            val earLabel = earDisplayLabel(inspectAddr)
                            val earInfo = infoMap[inspectAddr]
                            val earReads = rawReads[inspectAddr].orEmpty()
                            val readableCount = earReads.values.count { it.isReadable }
                            val nonReadableCount = earReads.size - readableCount
                            val activeBaseline = handleBaseline
                            val diffs = remember(activeBaseline, earReads) {
                                if (activeBaseline != null) HandleInspector.diff(activeBaseline.entries, earReads)
                                else emptyList()
                            }
                            val showingDiff = showDiffOnly && activeBaseline != null

                            HairlineDivider(Modifier.padding(vertical = 10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Read-only Handle Inspector", style = MaterialTheme.typography.titleSmall)
                                if (earReads.isNotEmpty() || showingDiff) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (earReads.isNotEmpty()) {
                                            TextButton(
                                                onClick = {
                                                    OpenHearService.clearHandleReads(inspectAddr)
                                                    copiedHint = null
                                                },
                                            ) { Text("Clear") }
                                        }
                                        IconButton(onClick = {
                                            val text = if (showingDiff) {
                                                HandleInspector.formatDiff(
                                                    baselineLabel = activeBaseline.label,
                                                    currentLabel = earLabel,
                                                    diffs = diffs,
                                                )
                                            } else {
                                                val meta = listOfNotNull(
                                                    earLabel,
                                                    earInfo?.model,
                                                    earInfo?.firmware?.let { "FW $it" },
                                                ).joinToString(" · ")
                                                HandleInspector.formatDump(
                                                    header = meta,
                                                    entries = earReads,
                                                    includeNonValues = showHandleErrors,
                                                )
                                            }
                                            val cm = context.getSystemService(ClipboardManager::class.java)
                                            cm?.setPrimaryClip(ClipData.newPlainText("OpenHear Handle Dump", text))
                                            copiedHint = if (showingDiff) "Diff copied" else "Dump copied"
                                        }) {
                                            Icon(Icons.Rounded.ContentCopy, "Copy handle dump", Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                            if (copiedHint != null) {
                                Text(
                                    copiedHint!!,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpenHearColors.Mint,
                                )
                            }

                            // Ear selector (Left / Right)
                            Spacer(Modifier.height(4.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                connectedRealAddrs.forEach { addr ->
                                    val count = rawReads[addr]?.values?.count { it.isReadable } ?: 0
                                    val suffix = if (count > 0) " · $count" else ""
                                    FilterChip(
                                        selected = addr == inspectAddr,
                                        onClick = {
                                            selectedInspectAddr = addr
                                            copiedHint = null
                                        },
                                        label = { Text("${earDisplayLabel(addr)}$suffix") },
                                    )
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = handleInput,
                                    onValueChange = { handleInput = it.filter(Char::isDigit).take(3) },
                                    label = { Text("Handle") },
                                    singleLine = true,
                                    modifier = Modifier.width(96.dp),
                                )
                                OutlinedButton(
                                    enabled = scanProgress == null,
                                    onClick = {
                                        val h = handleInput.toIntOrNull() ?: return@OutlinedButton
                                        if (h in 1..127) {
                                            copiedHint = null
                                            OpenHearService.send(Cmd.ReadRawHandle(inspectAddr, h))
                                        }
                                    },
                                ) { Text("Read") }
                                if (scanProgress != null) {
                                    OutlinedButton(onClick = { OpenHearService.send(Cmd.CancelScanHandles) }) { Text("Stop") }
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
                                        copiedHint = null
                                        OpenHearService.send(
                                            Cmd.ScanHandles(
                                                address = inspectAddr,
                                                handles = HandleInspector.KNOWN_MID_HANDLES,
                                            ),
                                        )
                                    },
                                ) { Text("Known 35..72") }
                                OutlinedButton(
                                    enabled = scanProgress == null,
                                    onClick = {
                                        copiedHint = null
                                        OpenHearService.send(Cmd.ScanHandles(inspectAddr, 1, 33))
                                    },
                                ) { Text("1..33") }
                                OutlinedButton(
                                    enabled = scanProgress == null,
                                    onClick = {
                                        copiedHint = null
                                        OpenHearService.send(Cmd.ScanHandles(inspectAddr, 35, 74))
                                    },
                                ) { Text("35..74") }
                                OutlinedButton(
                                    enabled = scanProgress == null,
                                    onClick = {
                                        copiedHint = null
                                        OpenHearService.send(Cmd.ScanHandles(inspectAddr, 75, 127))
                                    },
                                ) { Text("75..127") }
                                OutlinedButton(
                                    enabled = scanProgress == null,
                                    onClick = {
                                        copiedHint = null
                                        OpenHearService.send(Cmd.ScanHandles(inspectAddr, 1, 127))
                                    },
                                ) { Text("1..127") }
                            }

                            // Snapshot & Diff controls
                            if (readableCount > 0 || activeBaseline != null || nonReadableCount > 0) {
                                Spacer(Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (readableCount > 0) {
                                        OutlinedButton(
                                            onClick = {
                                                val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                                                handleBaseline = HandleSnapshot(
                                                    label = "$earLabel · $stamp",
                                                    address = inspectAddr,
                                                    capturedAtLabel = stamp,
                                                    entries = earReads.toMap(),
                                                )
                                                copiedHint = null
                                            },
                                        ) { Text(if (activeBaseline == null) "Save Baseline" else "Update Baseline") }
                                    }
                                    if (activeBaseline != null) {
                                        FilterChip(
                                            selected = showDiffOnly,
                                            onClick = {
                                                showDiffOnly = !showDiffOnly
                                                copiedHint = null
                                            },
                                            label = { Text("Diff (${diffs.size})") },
                                        )
                                        TextButton(
                                            onClick = {
                                                handleBaseline = null
                                                showDiffOnly = false
                                                copiedHint = null
                                            },
                                        ) { Text("Drop baseline") }
                                    }
                                    if (nonReadableCount > 0 && !showingDiff) {
                                        FilterChip(
                                            selected = showHandleErrors,
                                            onClick = { showHandleErrors = !showHandleErrors },
                                            label = { Text("Errors ($nonReadableCount)") },
                                        )
                                    }
                                }
                            }

                            if (activeBaseline != null) {
                                Text(
                                    "Baseline: ${activeBaseline.label} (${activeBaseline.entries.values.count { it.isReadable }} readable)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            scanProgress?.let { progress ->
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                val scanSuffix = scanAddr?.takeIf { it != inspectAddr }?.let { " (on ${earDisplayLabel(it)})" }.orEmpty()
                                Text(
                                    "$progress$scanSuffix",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            if (showingDiff) {
                                val baseline = activeBaseline
                                Spacer(Modifier.height(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        if (diffs.isEmpty()) {
                                            Text(
                                                "No differences vs ${baseline.label}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else {
                                            diffs.forEach { d ->
                                                when (d.kind) {
                                                    HandleDiffKind.CHANGED -> {
                                                        val byteTag = HandleInspector.formatByteRanges(d.changedByteIndices)
                                                            .takeIf { it.isNotEmpty() }
                                                            ?.let { " @[bytes $it]" }
                                                            .orEmpty()
                                                        Text(
                                                            "${HandleInspector.handleLabel(d.handle)}$byteTag",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = FontFamily.Monospace,
                                                            color = OpenHearColors.Amber,
                                                        )
                                                        Text(
                                                            "  - ${d.before?.displayValue()}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = FontFamily.Monospace,
                                                            color = OpenHearColors.Coral,
                                                        )
                                                        Text(
                                                            "  + ${d.after?.displayValue()}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = FontFamily.Monospace,
                                                            color = OpenHearColors.Mint,
                                                        )
                                                    }
                                                    HandleDiffKind.ADDED -> {
                                                        Text(
                                                            "+ ${HandleInspector.handleLabel(d.handle)}: ${d.after?.displayValue()}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = FontFamily.Monospace,
                                                            color = OpenHearColors.Mint,
                                                        )
                                                    }
                                                    HandleDiffKind.REMOVED -> {
                                                        Text(
                                                            "- ${HandleInspector.handleLabel(d.handle)}: ${d.before?.displayValue()}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = FontFamily.Monospace,
                                                            color = OpenHearColors.Coral,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (earReads.isNotEmpty()) {
                                val visibleEntries = earReads.entries
                                    .sortedBy { it.key }
                                    .filter { showHandleErrors || it.value.isReadable }
                                Spacer(Modifier.height(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        if (visibleEntries.isEmpty()) {
                                            Text(
                                                "No readable handles yet ($nonReadableCount error/timeout — toggle Errors to inspect)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else {
                                            visibleEntries.forEach { (h, entry) ->
                                                val tint = when (entry.status) {
                                                    HandleReadStatus.VALUE -> MaterialTheme.colorScheme.onSurface
                                                    HandleReadStatus.BLOCKED -> OpenHearColors.Amber
                                                    HandleReadStatus.TIMEOUT, HandleReadStatus.ERROR ->
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                                Text(
                                                    "${HandleInspector.handleLabel(h)}: ${entry.displayValue()}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = tint,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HairlineDivider(Modifier.padding(vertical = 8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { showLogs = !showLogs }) {
                                Icon(Icons.Rounded.Terminal, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (showLogs) "Hide Log (${logs.size})" else "Show Log (${logs.size})")
                            }
                            IconButton(onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("OpenHear Log", logs.joinToString("\n")))
                            }) {
                                Icon(Icons.Rounded.ContentCopy, "Copy logs", Modifier.size(18.dp))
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
                    }
                }
            }
        }

        // Minimal version stamp (no license or attribution boilerplate in-app)
        item {
            Text(
                text = "OpenHear ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            )
        }
    }

    pendingRestore?.let { backup ->
        val summary = remember(backup) { SettingsBackupCodec.summarize(backup) }
        val hasAnySecret = summary.hasWebhooks || summary.broadcastCodeCount > 0
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore Backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val stamp = if (summary.exportedAtMs > 0L) dateTimeFmt.format(Date(summary.exportedAtMs)) else "Unknown date"
                    Text(
                        "OpenHear v${summary.appVersion} · $stamp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text("Appearance: ${summary.themeSummary}", style = MaterialTheme.typography.bodySmall)
                            Text("Scenes: ${summary.sceneCount}", style = MaterialTheme.typography.bodySmall)
                            Text("Custom button mappings: ${summary.customButtonCount}", style = MaterialTheme.typography.bodySmall)
                            if (summary.customProgramCount > 0) {
                                Text("Custom program names: ${summary.customProgramCount}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = when {
                                    !summary.includesSecrets -> "Webhooks & codes: excluded (current device values kept)"
                                    hasAnySecret -> buildString {
                                        append("Webhooks & codes: included")
                                        if (summary.broadcastCodeCount > 0) append(" (${summary.broadcastCodeCount} Auracast)")
                                    }
                                    else -> "Webhooks & codes: none saved in backup"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Text("Scenes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = restoreReplaceScenes,
                            onClick = { restoreReplaceScenes = true },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            icon = {},
                            label = { Text("Replace") },
                        )
                        SegmentedButton(
                            selected = !restoreReplaceScenes,
                            onClick = { restoreReplaceScenes = false },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            icon = {},
                            label = { Text("Merge") },
                        )
                    }

                    if (summary.includesSecrets && hasAnySecret) {
                        ToggleRow(
                            "Restore webhooks & codes",
                            "Turn off to keep your current device's webhooks & passwords",
                            restoreSecrets,
                        ) { on -> restoreSecrets = on }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val result = SettingsBackupStore.applyRestore(
                        context = context,
                        backup = backup,
                        options = RestoreOptions(
                            replaceScenes = restoreReplaceScenes,
                            restoreSecrets = restoreSecrets,
                        ),
                    )
                    pendingRestore = null
                    backupStatus = "Restored settings, ${result.sceneCount} scene(s) & ${result.customButtonCount} custom button(s)." to false
                }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PaletteSwatchItem(
    label: String,
    primaryColor: Color,
    secondaryColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .then(
                    if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(if (selected) 3.dp else 1.dp).clip(CircleShape)) {
                drawArc(
                    color = primaryColor,
                    startAngle = 135f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset.Zero,
                    size = Size(size.width, size.height),
                )
                drawArc(
                    color = secondaryColor,
                    startAngle = 315f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset.Zero,
                    size = Size(size.width, size.height),
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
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
