package com.openhear.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openhear.app.ble.AuracastScanner
import com.openhear.app.ble.ScannedBroadcast
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.ui.components.SectionCard
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Auracast
import com.openhear.protocol.Side
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuracastTab() {
    val context = LocalContext.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()
    val scanning by AuracastScanner.scanning.collectAsState()
    val extendedOk by AuracastScanner.extendedSupported.collectAsState()
    val broadcasts by AuracastScanner.broadcasts.collectAsState()
    val scanError by AuracastScanner.error.collectAsState()

    var statusNote by remember { mutableStateOf<String?>(null) }
    var codePromptFor by remember { mutableStateOf<ScannedBroadcast?>(null) }
    var showPasteUri by remember { mutableStateOf(false) }

    // Start BLE Extended Advertising scan while this tab is open; stop immediately on leave.
    DisposableEffect(settings.demoMode) {
        AuracastScanner.start(context, settings.demoMode)
        onDispose { AuracastScanner.stop() }
    }

    // Read-only poll of 0x184F / 0x2BC8 BASS Broadcast Receive State while viewing this tab.
    LaunchedEffect(settings.demoMode) {
        if (settings.demoMode) return@LaunchedEffect
        while (true) {
            OpenHearService.send(Cmd.RefreshBass())
            delay(4_500L)
        }
    }

    val leftAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.LEFT }
    val rightAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.RIGHT }
    val leftBass = leftAddr?.let { uiMap[it] }
    val rightBass = rightAddr?.let { uiMap[it] }
    val anyBassReady = listOfNotNull(leftBass, rightBass).any { it.hasBass } || settings.demoMode
    val activeStates = uiMap.values.flatMap { it.bassStates }
    val activeIds = activeStates.filter { it.isReceivingAudio }.map { it.broadcastId }.toSet()

    fun joinBroadcast(b: ScannedBroadcast, code: String?) {
        if (b.isDemo) {
            statusNote = "Demo preview: built ${b.toUri(code).take(48)}…"
            return
        }
        val uri = b.toUri(code)
        val ok = AuracastScanner.launchBroadcastUri(context, uri)
        statusNote = if (ok) {
            "Sent \"${b.displayName}\" to Android Auracast join dialog."
        } else {
            AuracastScanner.openSystemStreamsPicker(context)
            "Opened Android Auracast picker (direct URI unsupported on this ROM)."
        }
    }

    fun copyUri(label: String, uri: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, uri))
        statusNote = "Copied $label URI to clipboard."
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header / native Android 17 quick actions
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CellTower, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Auracast Broadcasts", style = MaterialTheme.typography.titleMedium)
                    }
                    BadgePill(
                        text = when {
                            activeIds.isNotEmpty() -> "Receiving"
                            anyBassReady -> "BASS Ready"
                            else -> "Standby"
                        },
                        color = when {
                            activeIds.isNotEmpty() -> OpenHearColors.Mint
                            anyBassReady -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Scan nearby LE Audio Auracast transmitters (0x1852 / 0x1856) and join on both aids via Android's native BassClientService — no Shizuku or root required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        modifier = Modifier.weight(1f),
                        onClick = { AuracastScanner.openSystemStreamsPicker(context) },
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Picker & QR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { AuracastScanner.openAudioSharing(context) },
                    ) {
                        Icon(Icons.Rounded.Podcasts, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share Audio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showPasteUri = true },
                ) {
                    Icon(Icons.Rounded.Link, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Join via BLUETOOTH: URI / QR Text")
                }
                statusNote?.let { note ->
                    Spacer(Modifier.height(6.dp))
                    Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Live hearing aid BASS (0x184F / 0x2BC8) receive status
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Hearing Aid Receiver (BASS 0x184F)", style = MaterialTheme.typography.titleSmall)
                    if (!settings.demoMode && uiMap.isNotEmpty()) {
                        IconButton(
                            onClick = { OpenHearService.send(Cmd.RefreshBass()) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, "Refresh receiver state", Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (uiMap.isEmpty()) {
                    Text(
                        "Connect your hearing aids to monitor live Auracast sync status.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    EarBassRow("Left", OpenHearColors.LeftEar, leftBass?.hasBass == true, leftBass?.bassStates.orEmpty())
                    Spacer(Modifier.height(6.dp))
                    EarBassRow("Right", OpenHearColors.RightEar, rightBass?.hasBass == true, rightBass?.bassStates.orEmpty())
                    if (activeStates.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { AuracastScanner.openSystemStreamsPicker(context) }) {
                            Text("Manage / Leave Active Broadcast")
                        }
                    }
                }
            }
        }

        // Live Extended Advertising scanner header
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Nearby Broadcasts (${broadcasts.size})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            when {
                                settings.demoMode -> "Simulated Auracast transmitters (Demo Mode)"
                                !extendedOk -> "Legacy BLE scan only (Extended Advertising unsupported)"
                                scanning -> "Listening on BLE Extended Advertising (LE 1M / 2M / Coded)…"
                                else -> "Scanner paused"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = {
                        if (scanning) AuracastScanner.stop() else AuracastScanner.start(context, settings.demoMode)
                    }) {
                        Icon(
                            if (scanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (scanning) "Stop" else "Scan")
                    }
                }
                if (scanning && !settings.demoMode) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                scanError?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(err, style = MaterialTheme.typography.bodySmall, color = OpenHearColors.Coral)
                }
                if (broadcasts.isEmpty() && scanError == null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "No Auracast broadcasts detected right now. Public transmitters appear at compatible airports, gyms, sports bars, theaters, TVs, and Auracast dongles. Turn on Demo Mode in Setup to preview sample cards.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Discovered broadcasts
        items(broadcasts, key = { it.key }) { b ->
            val savedCode = settings.savedBroadcastCodes[b.broadcastIdHex]
                ?: settings.savedBroadcastCodes[b.displayName.lowercase()]
            val isReceiving = b.broadcastId in activeIds
            SectionCard(
                borderColor = if (isReceiving) OpenHearColors.Mint else MaterialTheme.colorScheme.outlineVariant,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            b.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        b.announcement.metadata.programInfo?.takeIf { it != b.displayName }?.let { info ->
                            Text(
                                info,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { copyUri(b.displayName, b.toUri(savedCode)) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, "Copy Auracast URI", Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Button(onClick = {
                            if (b.encrypted) codePromptFor = b else joinBroadcast(b, null)
                        }) {
                            Text(if (isReceiving) "Synced" else "Join")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isReceiving) {
                        BadgePill("Listening ✓", OpenHearColors.Mint)
                    }
                    BadgePill(
                        text = if (b.encrypted) "Encrypted" else "Open",
                        color = if (b.encrypted) OpenHearColors.Amber else OpenHearColors.Mint,
                        icon = if (b.encrypted) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    )
                    if (b.encrypted && savedCode != null) {
                        BadgePill("Code saved", MaterialTheme.colorScheme.primary, Icons.Rounded.Key)
                    }
                    b.announcement.qualityLabel?.let { q ->
                        BadgePill(q, MaterialTheme.colorScheme.secondary)
                    }
                    b.announcement.metadata.language?.let { lang ->
                        BadgePill(lang.uppercase(), MaterialTheme.colorScheme.tertiary)
                    }
                    b.announcement.metadata.contextLabels.take(2).forEach { ctx ->
                        BadgePill(ctx, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        append("ID ${b.broadcastIdHex}")
                        b.advertisingSid?.let { append(" · SID $it") }
                        append(" · ${b.rssi} dBm · ${b.phyLabel}")
                        if (b.isDemo) append(" · Demo")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Remembered venue broadcast codes
        if (settings.savedBroadcastCodes.isNotEmpty()) {
            item {
                SectionCard {
                    Text("Saved Broadcast Codes", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    settings.savedBroadcastCodes.keys.sorted().forEach { key ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Key, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(key, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                            IconButton(
                                onClick = {
                                    prefs.update { it.copy(savedBroadcastCodes = it.savedBroadcastCodes - key) }
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Rounded.Delete, "Remove saved code", Modifier.size(16.dp), tint = OpenHearColors.Coral)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    // Password prompt for encrypted broadcasts
    codePromptFor?.let { target ->
        val existing = settings.savedBroadcastCodes[target.broadcastIdHex]
            ?: settings.savedBroadcastCodes[target.displayName.lowercase()]
            ?: ""
        var code by remember(target.key) { mutableStateOf(existing) }
        var showCode by remember { mutableStateOf(false) }
        var rememberCode by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { codePromptFor = null },
            title = { Text("Join ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This Auracast stream is encrypted. Enter the broadcast code (up to 16 UTF-8 bytes) provided by the venue or TV.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { next ->
                            if (next.toByteArray(Charsets.UTF_8).size <= 16) code = next
                        },
                        label = { Text("Broadcast code") },
                        singleLine = true,
                        visualTransformation = if (showCode) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showCode = !showCode }) {
                                Text(if (showCode) "Hide" else "Show", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = rememberCode, onCheckedChange = { rememberCode = it })
                        Text("Remember code locally on this phone", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = code.isNotEmpty(),
                    onClick = {
                        if (rememberCode) {
                            prefs.update {
                                it.copy(savedBroadcastCodes = it.savedBroadcastCodes + (target.broadcastIdHex to code))
                            }
                        }
                        codePromptFor = null
                        joinBroadcast(target, code)
                    },
                ) { Text("Join") }
            },
            dismissButton = {
                TextButton(onClick = { codePromptFor = null }) { Text("Cancel") }
            },
        )
    }

    // Manual BLUETOOTH:UUID:184F URI dialog
    if (showPasteUri) {
        var rawUri by remember { mutableStateOf("") }
        val parsed = remember(rawUri) { Auracast.parseBroadcastUri(rawUri) }
        AlertDialog(
            onDismissRequest = { showPasteUri = false },
            title = { Text("Join via Auracast URI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Paste a Bluetooth SIG Auracast URI (starts with BLUETOOTH:UUID:184F;…;;).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = rawUri,
                        onValueChange = { rawUri = it },
                        label = { Text("Auracast URI") },
                        placeholder = { Text("BLUETOOTH:UUID:184F;BN:...;BI:...;;") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (rawUri.isNotBlank()) {
                        if (parsed != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(parsed.displayName, style = MaterialTheme.typography.titleSmall, color = OpenHearColors.Mint)
                                    Text(
                                        buildList {
                                            parsed.broadcastId?.let { add("ID ${Auracast.formatBroadcastId(it)}") }
                                            parsed.address?.let { add(it) }
                                            parsed.advertisingSid?.let { add("SID $it") }
                                            if (parsed.broadcastCode != null) add("Code included")
                                        }.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        } else {
                            Text(
                                "Unrecognized format — needs BLUETOOTH:UUID:184F; with BI: or AD:.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpenHearColors.Coral,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = parsed != null,
                    onClick = {
                        val target = parsed ?: return@Button
                        showPasteUri = false
                        val ok = AuracastScanner.launchBroadcastUri(context, target.raw)
                        statusNote = if (ok) {
                            "Sent \"${target.displayName}\" to Android Auracast join dialog."
                        } else {
                            "No system handler accepted that URI — try Picker & QR."
                        }
                    },
                ) { Text("Join") }
            },
            dismissButton = {
                TextButton(onClick = { showPasteUri = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EarBassRow(
    label: String,
    accent: Color,
    hasBass: Boolean,
    states: List<Auracast.ReceiveState>,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = accent, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            if (!hasBass) {
                Text("Offline / no BASS", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (states.isEmpty()) {
                Text("Idle · Ready for Auracast", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                states.forEach { st ->
                    val summary = buildList {
                        add(st.programInfo ?: "ID ${st.broadcastIdHex}")
                        add(st.paSync.label)
                        if (st.encryption != Auracast.BigEncryption.NOT_ENCRYPTED) add(st.encryption.label)
                        if (st.totalActiveChannels > 0) add("${st.totalActiveChannels} ch")
                        st.language?.let { add(it.uppercase()) }
                    }.joinToString(" · ")
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            st.encryption == Auracast.BigEncryption.BAD_CODE -> OpenHearColors.Coral
                            st.isReceivingAudio -> OpenHearColors.Mint
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BadgePill(
    text: String,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.16f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(12.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
        }
    }
}
