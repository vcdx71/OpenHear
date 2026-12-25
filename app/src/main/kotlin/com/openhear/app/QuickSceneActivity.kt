package com.openhear.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import com.openhear.app.service.AudioRoutingController
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.RoutingChannel
import com.openhear.app.service.RoutingToggleOutcome
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.app.ui.theme.OpenHearTheme
import com.openhear.app.ui.theme.iconForKey
import com.openhear.protocol.Side
import com.openhear.protocol.StreamVolume

/**
 * Lightweight translucent floating card launched from the Android 16/17 Live Update pill
 * so you can switch favorite scenes, hardware programs, or volume without leaving your app.
 */
class QuickSceneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AudioRoutingController.ensureStarted(this)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { PreferencesStore.get(this) }
            val settings by prefs.settings.collectAsState()
            OpenHearTheme(
                mode = settings.theme(),
                palette = settings.palette(),
                surfaceStyle = settings.surfaceStyle(),
                dynamicColor = settings.dynamicColor,
            ) {
                QuickSceneOverlay(
                    onDismiss = { finish() },
                    onOpenApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            },
                        )
                        finish()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickSceneOverlay(
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prefs = remember { PreferencesStore.get(context) }
    val settings by prefs.settings.collectAsState()
    val allScenes by remember { FavoriteStore.get(context) }.favorites.collectAsState()
    val uiMap by OpenHearService.ui.collectAsState()
    val infoMap by OpenHearService.info.collectAsState()
    val sidesMap by OpenHearService.sides.collectAsState()
    val activeSceneId by OpenHearService.activeSceneId.collectAsState()
    val routingState by AudioRoutingController.state.collectAsState()

    var showAllScenes by remember { mutableStateOf(false) }

    val favoriteScenes = remember(allScenes, settings.liveUpdateSceneIds) {
        settings.pillScenes(allScenes)
    }
    val displayedScenes = if (showAllScenes) allScenes else favoriteScenes
    val hasExtraScenes = allScenes.size > favoriteScenes.size

    val leftAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.LEFT }
    val rightAddr = uiMap.keys.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == Side.RIGHT }
    val leftPct = leftAddr?.let { uiMap[it]?.displayBatteryPercent }
    val rightPct = rightAddr?.let { uiMap[it]?.displayBatteryPercent }
    val lead = uiMap.entries.firstOrNull { infoMap[it.key]?.cros != true }?.value ?: uiMap.values.firstOrNull()
    val programs = lead?.programs.orEmpty()
    val activeProg = lead?.program
    val activeSceneName = activeSceneId?.let { id -> allScenes.firstOrNull { it.id == id }?.name }
    val vols = uiMap.values.mapNotNull { it.volume }
    val muted = vols.isNotEmpty() && vols.all { it == 0 }
    val avgVol = if (vols.isEmpty()) 0 else vols.average().toInt().coerceIn(0, 255)
    val volStep = StreamVolume.step(avgVol)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (activeSceneName != null) "OpenHear · $activeSceneName" else "OpenHear",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = buildList {
                            leftPct?.let { add("L $it%") }
                            rightPct?.let { add("R $it%") }
                            activeProg?.let { add(prefs.displayProgramName(it, lead.programName)) }
                        }
                        Text(
                            text = meta.joinToString(" • ").ifBlank { "No hearing aids connected" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onOpenApp) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open OpenHear", Modifier.size(20.dp))
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, "Close", Modifier.size(20.dp))
                        }
                    }
                }

                // Favorite scenes
                if (displayedScenes.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (showAllScenes) "All Scenes" else "Favorite Scenes",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (hasExtraScenes) {
                            TextButton(
                                onClick = { showAllScenes = !showAllScenes },
                                modifier = Modifier.height(28.dp),
                            ) {
                                Text(
                                    if (showAllScenes) "Favorites only" else "Show all (${allScenes.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        displayedScenes.forEach { scene ->
                            val selected = activeSceneId == scene.id
                            val accent = OpenHearColors.ScenePalette[scene.colorIndex % OpenHearColors.ScenePalette.size]
                            Surface(
                                onClick = {
                                    OpenHearService.send(Cmd.ApplyScene(scene))
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) accent.copy(alpha = 0.26f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(accent.copy(alpha = 0.22f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (selected) Icons.Rounded.Check else iconForKey(scene.iconKey),
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    Text(
                                        text = scene.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Programs row
                if (programs.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Text(
                        "Programs",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        programs.forEach { (idx, rawName) ->
                            val selected = activeProg == idx
                            val label = prefs.displayProgramName(idx, rawName)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    OpenHearService.send(Cmd.SelectProgramAll(idx))
                                },
                                leadingIcon = {
                                    Icon(
                                        if (selected) Icons.Rounded.Check else Icons.Rounded.Hearing,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text("P${idx + 1} · $label", maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(),
                            )
                        }
                    }
                }

                // Quick Audio Routing toggles (Media & Phone calls)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(RoutingChannel.MEDIA, RoutingChannel.CALLS).forEach { channel ->
                        val stateKnown = routingState.stateKnown || routingState.canToggleDirectly
                        val enabled = routingState.isEnabled(channel)
                        val active = stateKnown && enabled
                        val busy = routingState.busyChannel == channel
                        val icon = when (channel) {
                            RoutingChannel.MEDIA -> if (!stateKnown || enabled) Icons.Rounded.MusicNote else Icons.Rounded.MusicOff
                            RoutingChannel.CALLS -> if (!stateKnown || enabled) Icons.Rounded.PhoneInTalk else Icons.Rounded.PhoneDisabled
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                AudioRoutingController.toggleChannelAsync(context, channel) { outcome ->
                                    when (outcome) {
                                        RoutingToggleOutcome.NeedsShizukuPermission ->
                                            AudioRoutingController.requestShizukuPermission(context)
                                        RoutingToggleOutcome.OpenSystemSettings -> {
                                            AudioRoutingController.openSystemHearingSettings(context)
                                            onDismiss()
                                        }
                                        else -> Unit
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (active) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = channel.shortLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = when {
                                            !stateKnown -> "Settings"
                                            enabled -> "Aids"
                                            else -> "Phone"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick volume & mute bar
                if (vols.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = { OpenHearService.send(Cmd.Mute()) },
                            colors = if (muted) {
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = OpenHearColors.Coral.copy(alpha = 0.25f),
                                    contentColor = OpenHearColors.Coral,
                                )
                            } else IconButtonDefaults.filledTonalIconButtonColors(),
                        ) {
                            Icon(
                                if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (muted) "Unmute" else "Mute",
                            )
                        }
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = { OpenHearService.send(Cmd.VolumeAll(-1)) },
                        ) {
                            Icon(Icons.Rounded.Remove, "Volume down", Modifier.size(18.dp))
                        }
                        Text(
                            text = if (muted) "MUTED" else if (settings.fineVolumeMode) "$avgVol" else "$volStep / 13",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (muted) OpenHearColors.Coral else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        Spacer(Modifier.width(0.dp))
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = { OpenHearService.send(Cmd.VolumeAll(+1)) },
                        ) {
                            Icon(Icons.Rounded.Add, "Volume up", Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
