package com.openhear.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.ui.components.HairlineDivider
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Frames

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AidDetailSheet(
    address: String,
    onDismiss: () -> Unit,
) {
    val uiMap by OpenHearService.ui.collectAsState()
    val infoMap by OpenHearService.info.collectAsState()
    val linkMap by OpenHearService.links.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()

    val ui = uiMap[address]
    val info = infoMap[address]
    val link = linkMap[address]
    val side = sidesMap[address]?.label ?: "Hearing Aid"
    var confirmForget by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("$side Hearing Aid", style = MaterialTheme.typography.headlineSmall)
            Text(
                "${info?.model ?: "Hearing Aid"} · ${link?.phase?.label ?: "Offline"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HairlineDivider(Modifier.padding(vertical = 4.dp))

            SpecRow("Bluetooth Address", address, mono = true)
            info?.manufacturer?.let { SpecRow("Manufacturer", it) }
            info?.model?.let { SpecRow("Model", it) }
            info?.firmware?.let { SpecRow("Firmware", it, mono = true) }
            info?.hardware?.let { SpecRow("Hardware", it, mono = true) }
            info?.serial?.let { SpecRow("Serial", it, mono = true) }
            info?.protocolLabel?.let { SpecRow("Protocol", it) }
            info?.tier?.let { SpecRow("Feature Tier", it) }
            info?.productString?.let { SpecRow("Product", it, mono = true) }
            if (info?.cros == true) SpecRow("Role", "CROS Transmitter")
            if (info?.readOnly == true) SpecRow("Write Safety", "Read-Only")

            ui?.let { s ->
                HairlineDivider(Modifier.padding(vertical = 4.dp))
                SpecRow("Battery", s.batteryExact?.let { "$it%" } ?: s.displayBatteryPercent?.let { "~$it%" } ?: "—")
                SpecRow(
                    "Charger",
                    when {
                        Frames.isBatteryFull(s.hiState) -> "Full"
                        Frames.isCharging(s.hiState) -> "Charging"
                        Frames.isInCharger(s.hiState) -> "In charger"
                        s.hiState != null -> "Active"
                        else -> "—"
                    },
                )
                SpecRow("Signal", s.rssi?.let { "$it dBm" } ?: "—")
                SpecRow("Mic Attenuation", s.volume?.let { "$it / 255" } ?: "—", mono = true)
                s.receiver?.let { r ->
                    SpecRow("Receiver", r.summary())
                    r.current?.let { rec ->
                        SpecRow("Speaker Wire", "${rec.powerLabel} · tube ${rec.tube}")
                    }
                }
                if (s.programs.isNotEmpty() && info?.cros != true) {
                    HairlineDivider(Modifier.padding(vertical = 4.dp))
                    Text("Per-Ear Program", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        s.programs.forEach { (idx, name) ->
                            FilterChip(
                                selected = s.program == idx,
                                onClick = { OpenHearService.send(Cmd.SelectProgram(address, idx)) },
                                label = { Text("P${idx + 1} · $name") },
                            )
                        }
                    }
                }
                val tsgOn = s.program != null && s.tinnitusPrograms?.contains(s.program) == true
                val visibleFeatures = if (tsgOn) s.features else s.features.filterNot { it.name.startsWith("Tinnitus") }
                if (visibleFeatures.isNotEmpty()) {
                    HairlineDivider(Modifier.padding(vertical = 4.dp))
                    Text("Active DSP Features", style = MaterialTheme.typography.titleSmall)
                    visibleFeatures.forEach { f -> SpecRow(f.name, f.value) }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (info?.supportsChirp != false && info?.readOnly != true) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { OpenHearService.send(Cmd.Chirp(sidesMap[address], repeat = 1)) },
                    ) { Text("Chirp") }
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { OpenHearService.send(Cmd.RefreshRssi(address)) },
                ) { Text("RSSI") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { OpenHearService.kickReconnect(address, force = true) },
                ) { Text("Reconnect") }
            }
            if (!address.startsWith("DEMO:")) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = OpenHearColors.Coral),
                    onClick = { confirmForget = true },
                ) { Text("Forget Pairing") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget $side aid?") },
            text = { Text("Deletes OpenHear's local Keystore bond for $address. You can pair again anytime with a brief charger cycle.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = OpenHearColors.Coral),
                    onClick = {
                        OpenHearService.send(Cmd.Forget(address))
                        confirmForget = false
                        onDismiss()
                    },
                ) { Text("Forget") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SpecRow(label: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
        )
    }
}
