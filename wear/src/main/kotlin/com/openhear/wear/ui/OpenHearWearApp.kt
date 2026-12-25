package com.openhear.wear.ui

import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Work
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.LevelIndicator
import androidx.wear.compose.material3.LevelIndicatorDefaults
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PagerScaffoldDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices
import androidx.wear.compose.ui.tooling.preview.WearPreviewFontScales
import com.openhear.sync.AidSyncState
import com.openhear.sync.WearCommand
import com.openhear.sync.WearStateSnapshot
import com.openhear.wear.complication.SceneIconRenderer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun OpenHearWearApp(
    snapshot: WearStateSnapshot?,
    phoneReachable: Boolean,
    onCommand: (WearCommand) -> Unit,
    onRefresh: () -> Unit,
    onEnablePreview: () -> Unit,
) {
    val ambientMode = LocalAmbientModeManager.current?.currentAmbientMode
    if (ambientMode is AmbientMode.Ambient) {
        AmbientSummaryView(snapshot)
        return
    }

    AppScaffold {
        if (snapshot == null) {
            DisconnectedWatchScreen(
                phoneReachable = phoneReachable,
                onRefresh = onRefresh,
                onEnablePreview = onEnablePreview,
            )
        } else {
            val pagerState = rememberPagerState(pageCount = { 4 })
            HorizontalPagerScaffold(pagerState = pagerState) {
                HorizontalPager(
                    state = pagerState,
                    flingBehavior = PagerDefaults.snapFlingBehavior(
                        state = pagerState,
                        maxFlingPages = 1,
                        snapPositionalThreshold = PagerScaffoldDefaults.HighSnapPositionalThreshold,
                        snapAnimationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    ),
                    rotaryScrollableBehavior = null,
                ) { page ->
                    AnimatedPage(pageIndex = page, pagerState = pagerState) {
                        when (page) {
                            0 -> VolumeControlPage(snapshot, pagerState.currentPage == 0, onCommand)
                            1 -> ScenesAndProgramsPage(snapshot, onCommand)
                            2 -> SoundAndEqPage(snapshot, onCommand)
                            else -> FindAndStatusPage(
                                snapshot = snapshot,
                                isActivePage = pagerState.currentPage == 3,
                                phoneReachable = phoneReachable,
                                onCommand = onCommand,
                                onRefresh = onRefresh,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AmbientSummaryView(snapshot: WearStateSnapshot?) {
    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "OpenHear",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = when {
                snapshot == null -> "Offline"
                snapshot.allMuted -> "MUTED"
                else -> "Vol ${snapshot.volumeStep}"
            },
            style = MaterialTheme.typography.displayMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (snapshot != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "L ${snapshot.left?.batteryPercent ?: "—"}% · R ${snapshot.right?.batteryPercent ?: "—"}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = snapshot.activeSceneName ?: snapshot.activeProgramName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DisconnectedWatchScreen(
    phoneReachable: Boolean,
    onRefresh: () -> Unit,
    onEnablePreview: () -> Unit,
) {
    val columnState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val hideIndicator = LocalScrollCaptureInProgress.current

    ScreenScaffold(
        scrollState = columnState,
        scrollIndicator = {
            if (!hideIndicator) {
                ScrollIndicator(state = columnState)
            }
        },
        edgeButton = {
            EdgeButton(
                onClick = onRefresh,
                modifier = Modifier.scrollable(
                    columnState,
                    orientation = Orientation.Vertical,
                    reverseDirection = true,
                    overscrollEffect = rememberOverscrollEffect(),
                ),
            ) {
                Text("Sync")
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = columnState,
            contentPadding = contentPadding,
        ) {
            item {
                ListHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text("OpenHear")
                }
            }
            item {
                Card(
                    onClick = onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(
                        text = if (phoneReachable) "Phone connected" else "Waiting for phone",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (phoneReachable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Open OpenHear on your phone to sync hearing aids.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = onEnablePreview,
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    label = { Text("Try Watch Demo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

/**
 * Page 0: Zero-overlap volume dial with rotary-crown input, left-edge LevelIndicator arc,
 * active scene badge, horizontal − / + buttons, Mute, and Both/L/R/Stream target toggle.
 * Uses padded inset layout inside AppScaffold TimeText and HorizontalPagerScaffold page dots.
 */
@Composable
private fun VolumeControlPage(
    snapshot: WearStateSnapshot,
    isActivePage: Boolean,
    onCommand: (WearCommand) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val scrollThreshold = remember(context) {
        (ViewConfiguration.get(context).scaledVerticalScrollFactor * 0.65f).coerceAtLeast(24f)
    }

    // 0 = Both, 1 = Left, 2 = Right, 3 = Stream (when visible)
    var target by remember(snapshot.showStreamVolume) { mutableIntStateOf(0) }
    val modes = if (snapshot.showStreamVolume) listOf("Both", "L", "R", "Stream") else listOf("Both", "L", "R")
    val safeTarget = target.coerceIn(0, modes.lastIndex)

    val remoteStep = when (safeTarget) {
        1 -> snapshot.left?.volumeStep ?: snapshot.volumeStep
        2 -> snapshot.right?.volumeStep ?: snapshot.volumeStep
        3 -> snapshot.streamStep ?: 9
        else -> snapshot.volumeStep
    }.coerceIn(1, 13)

    val isMuted = when (safeTarget) {
        1 -> snapshot.left?.muted == true
        2 -> snapshot.right?.muted == true
        3 -> snapshot.streamMuted
        else -> snapshot.allMuted
    }
    val sideArg = when (safeTarget) {
        1 -> "LEFT"
        2 -> "RIGHT"
        else -> null
    }

    // Optimistic display step for silky rotary-crown & button feedback without waiting on BLE round-trip
    var displayStep by remember(safeTarget) { mutableIntStateOf(remoteStep) }
    var pendingCrownStep by remember(safeTarget) { mutableStateOf<Int?>(null) }
    var rotaryAccum by remember(safeTarget) { mutableFloatStateOf(0f) }

    LaunchedEffect(remoteStep, safeTarget) {
        if (pendingCrownStep == null) displayStep = remoteStep
    }

    LaunchedEffect(pendingCrownStep, safeTarget) {
        val want = pendingCrownStep ?: return@LaunchedEffect
        delay(140L)
        if (safeTarget == 3) {
            onCommand(WearCommand(type = WearCommand.SET_STREAM_STEP, intArg = want))
        } else {
            onCommand(WearCommand(type = WearCommand.SET_VOLUME_STEP, side = sideArg, intArg = want))
        }
        delay(350L)
        pendingCrownStep = null
    }

    LaunchedEffect(isActivePage) {
        if (isActivePage) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    fun stepImmediate(delta: Int) {
        val next = (if (isMuted && delta > 0) displayStep else displayStep + delta).coerceIn(1, 13)
        if (next == displayStep && !isMuted) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            return
        }
        displayStep = next
        pendingCrownStep = null
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (safeTarget == 3) {
            onCommand(WearCommand(type = WearCommand.SET_STREAM_STEP, intArg = next))
        } else {
            onCommand(WearCommand(type = WearCommand.SET_VOLUME_STEP, side = sideArg, intArg = next))
        }
    }

    val activeScene = snapshot.activeScene()
    val subtitleText = snapshot.streamLabel
        ?: activeScene?.name
        ?: snapshot.activeSceneName
        ?: snapshot.activeProgramName
    val subtitleDotColor: Color? = if (snapshot.streamLabel == null && (activeScene != null || snapshot.activeSceneColorArgb != null)) {
        Color(
            SceneIconRenderer.resolveColor(
                activeScene?.colorArgb ?: snapshot.activeSceneColorArgb,
                activeScene?.colorIndex ?: snapshot.activeSceneColorIndex,
            ),
        )
    } else null

    ScreenScaffold { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .requestFocusOnHierarchyActive()
                .onRotaryScrollEvent { ev ->
                    val px = ev.verticalScrollPixels
                    if (px == 0f) return@onRotaryScrollEvent false
                    // Reset accumulator immediately on direction reversal for crisp feel
                    if ((rotaryAccum > 0f && px < 0f) || (rotaryAccum < 0f && px > 0f)) {
                        rotaryAccum = 0f
                    }
                    rotaryAccum += px
                    var steps = 0
                    while (rotaryAccum >= scrollThreshold) {
                        steps++
                        rotaryAccum -= scrollThreshold
                    }
                    while (rotaryAccum <= -scrollThreshold) {
                        steps--
                        rotaryAccum += scrollThreshold
                    }
                    if (steps != 0) {
                        val next = (displayStep + steps).coerceIn(1, 13)
                        if (next != displayStep || (isMuted && steps > 0)) {
                            displayStep = next
                            pendingCrownStep = next
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        } else {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    }
                    true
                }
                .focusRequester(focusRequester)
                .focusable(),
        ) {
            // Left bezel volume arc — cleanly clear of TimeText & page indicator dots
            LevelIndicator(
                value = { if (isMuted) 0f else displayStep / 13f },
                modifier = Modifier.align(Alignment.CenterStart),
                colors = LevelIndicatorDefaults.colors(
                    indicatorColor = if (isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                ),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 30.dp, bottom = 22.dp, start = 18.dp, end = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // L & R Battery row (sits cleanly beneath curved TimeText)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BatteryMiniLabel("L", snapshot.left, MaterialTheme.colorScheme.tertiary)
                    BatteryMiniLabel("R", snapshot.right, MaterialTheme.colorScheme.secondary)
                }

                // Center volume dial: [ − ]   9   [ + ]  +  scene/program label
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = { stepImmediate(-1) },
                            enabled = isMuted || displayStep > 1,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
                                contentDescription = "Decrease volume",
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Column(
                            modifier = Modifier.widthIn(min = 52.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = if (isMuted) "MUTE" else "$displayStep",
                                style = if (isMuted) MaterialTheme.typography.titleMedium else MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                            Text(
                                text = modes[safeTarget],
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { stepImmediate(+1) },
                            enabled = isMuted || displayStep < 13,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Increase volume",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (subtitleDotColor != null) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(subtitleDotColor),
                            )
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelMedium,
                            color = subtitleDotColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Bottom quick actions (sits cleanly above HorizontalPagerScaffold page dots)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (safeTarget == 3) {
                                onCommand(WearCommand(type = WearCommand.TOGGLE_STREAM_MUTE))
                            } else {
                                onCommand(WearCommand(type = WearCommand.TOGGLE_MUTE, side = sideArg))
                            }
                        },
                        colors = if (isMuted) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        icon = {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (isMuted) "Unmute" else "Mute",
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text(if (isMuted) "Unmute" else "Mute", maxLines = 1) },
                    )
                    CompactButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            target = (safeTarget + 1) % modes.size
                        },
                        colors = ButtonDefaults.outlinedButtonColors(),
                        label = { Text(modes[(safeTarget + 1) % modes.size], maxLines = 1) },
                    )
                }
            }
        }
    }
}

private fun wearSceneIcon(key: String?): ImageVector = when (key) {
    "restaurant" -> Icons.Rounded.Restaurant
    "music" -> Icons.Rounded.MusicNote
    "outdoor" -> Icons.Rounded.Park
    "noise" -> Icons.Rounded.GraphicEq
    "car" -> Icons.Rounded.DirectionsCar
    "lecture" -> Icons.Rounded.School
    "tv" -> Icons.Rounded.Tv
    "phone" -> Icons.Rounded.PhoneInTalk
    "waves" -> Icons.Rounded.Waves
    "telecoil" -> Icons.Rounded.SurroundSound
    "work" -> Icons.Rounded.Work
    "home" -> Icons.Rounded.Home
    "auto" -> Icons.Rounded.AutoAwesome
    "star" -> Icons.Rounded.Star
    else -> Icons.Rounded.Hearing
}

@Composable
private fun BatteryMiniLabel(side: String, aid: AidSyncState?, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (aid?.charging == true) {
            Icon(Icons.Rounded.Bolt, contentDescription = "Charging", tint = color, modifier = Modifier.size(12.dp))
        }
        Text(
            text = "$side ${aid?.batteryPercent?.let { "$it%" } ?: "—"}",
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}

/** Page 1: Saved Scenes (first) & Hearing Aid Programs using TransformingLazyColumn. */
@Composable
private fun ScenesAndProgramsPage(
    snapshot: WearStateSnapshot,
    onCommand: (WearCommand) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val columnState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val hideIndicator = LocalScrollCaptureInProgress.current
    val hasScenes = snapshot.favorites.isNotEmpty()

    ScreenScaffold(
        scrollState = columnState,
        scrollIndicator = { if (!hideIndicator) ScrollIndicator(state = columnState) },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = columnState,
            contentPadding = contentPadding,
        ) {
            item {
                ListHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(if (hasScenes) "Scenes" else "Programs")
                }
            }
            if (snapshot.takenOver) {
                item {
                    Button(
                        onClick = { onCommand(WearCommand(type = WearCommand.TAKE_BACK)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        label = { Text("Take Back Control", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            if (hasScenes) {
                items(snapshot.favorites, key = { "f-${it.id}" }) { fav ->
                    val isActive = snapshot.activeSceneId == fav.id
                    val accent = Color(SceneIconRenderer.resolveColor(fav.colorArgb, fav.colorIndex))
                    FilledTonalButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCommand(WearCommand(type = WearCommand.APPLY_FAVORITE, strArg = fav.id))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                        colors = if (isActive) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = accent.copy(alpha = 0.28f),
                                iconColor = accent,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors(iconColor = accent)
                        },
                        icon = {
                            Icon(
                                imageVector = if (isActive) Icons.Rounded.Check else wearSceneIcon(fav.iconKey),
                                contentDescription = null,
                            )
                        },
                        label = { Text(fav.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = (if (isActive) "Active" else fav.programName)?.let { sub ->
                            { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        },
                    )
                }
            }
            if (snapshot.programs.isNotEmpty()) {
                if (hasScenes) {
                    item {
                        ListSubHeader(
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                        ) {
                            Text("Programs")
                        }
                    }
                }
                items(snapshot.programs, key = { "p-${it.index}" }) { prog ->
                    val selected = snapshot.activeProgramIndex == prog.index
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCommand(WearCommand(type = WearCommand.SELECT_PROGRAM, intArg = prog.index))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                        colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                        icon = {
                            Icon(
                                imageVector = if (selected) Icons.Rounded.Check else Icons.Rounded.Hearing,
                                contentDescription = null,
                            )
                        },
                        label = { Text(prog.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

/** Page 2: Phone Audio Routing (Media & Calls), Quick Focus Presets, 3-band EQ, Sound Enhancer & Tinnitus. */
@Composable
private fun SoundAndEqPage(
    snapshot: WearStateSnapshot,
    onCommand: (WearCommand) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val columnState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val hideIndicator = LocalScrollCaptureInProgress.current
    val sound = snapshot.sound

    ScreenScaffold(
        scrollState = columnState,
        scrollIndicator = { if (!hideIndicator) ScrollIndicator(state = columnState) },
        edgeButton = {
            if (sound != null && sound.canReset) {
                EdgeButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onCommand(WearCommand(type = WearCommand.RESET_SOUND))
                    },
                    modifier = Modifier.scrollable(
                        columnState,
                        orientation = Orientation.Vertical,
                        reverseDirection = true,
                        overscrollEffect = rememberOverscrollEffect(),
                    ),
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset sound")
                }
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = columnState,
            contentPadding = contentPadding,
        ) {
            item {
                ListHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text("Audio & Sound")
                }
            }
            item {
                val mediaOn = snapshot.mediaRoutingToAids
                SwitchButton(
                    checked = mediaOn,
                    enabled = snapshot.routingControlAvailable,
                    onCheckedChange = { on ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCommand(WearCommand(type = WearCommand.SET_MEDIA_ROUTING, boolArg = on))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    icon = {
                        Icon(
                            imageVector = if (mediaOn) Icons.Rounded.MusicNote else Icons.Rounded.MusicOff,
                            contentDescription = null,
                        )
                    },
                    label = { Text("Media audio", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = when {
                                !snapshot.routingControlAvailable -> "Needs Shizuku"
                                mediaOn -> "Hearing aids"
                                else -> "Phone speaker"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                val callsOn = snapshot.callRoutingToAids
                SwitchButton(
                    checked = callsOn,
                    enabled = snapshot.routingControlAvailable,
                    onCheckedChange = { on ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCommand(WearCommand(type = WearCommand.SET_CALL_ROUTING, boolArg = on))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    icon = {
                        Icon(
                            imageVector = if (callsOn) Icons.Rounded.PhoneInTalk else Icons.Rounded.PhoneDisabled,
                            contentDescription = null,
                        )
                    },
                    label = { Text("Phone calls", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = when {
                                !snapshot.routingControlAvailable -> "Needs Shizuku"
                                callsOn -> "Hearing aids"
                                else -> "Phone"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            if (sound == null) {
                item {
                    Card(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text("EQ unavailable for current state.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                item {
                    ListSubHeader(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text("Sound & EQ")
                    }
                }
                // Stream mix-in buttons (Stream Focus / Hear Surroundings)
                items(sound.mixInButtons, key = { "mix-$it" }) { kind ->
                    val on = sound.activeMixIn == kind
                    SwitchButton(
                        checked = on,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCommand(WearCommand(type = WearCommand.TOGGLE_MIX_IN, strArg = kind))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                        label = {
                            Text(
                                if (kind == "FOCUS") "Stream focus" else "Hear all",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }

                // Quick focus presets
                items(sound.presets, key = { "pre-$it" }) { kind ->
                    val on = sound.activePreset == kind
                    val label = kind.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                    SwitchButton(
                        checked = on,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCommand(WearCommand(type = WearCommand.TOGGLE_PRESET, strArg = kind))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                        icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }

                // 3-band EQ steppers
                item {
                    ListSubHeader(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text("Equalizer")
                    }
                }
                item {
                    EqWatchCard("Bass", sound.bass, this, transformationSpec) { next ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCommand(WearCommand(WearCommand.SET_EQ, intArg = next, intArg2 = sound.middle, intArg3 = sound.treble))
                    }
                }
                item {
                    EqWatchCard("Middle", sound.middle, this, transformationSpec) { next ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCommand(WearCommand(WearCommand.SET_EQ, intArg = sound.bass, intArg2 = next, intArg3 = sound.treble))
                    }
                }
                item {
                    EqWatchCard("Treble", sound.treble, this, transformationSpec) { next ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCommand(WearCommand(WearCommand.SET_EQ, intArg = sound.bass, intArg2 = sound.middle, intArg3 = next))
                    }
                }

                // Sound Enhancer cycle buttons
                if (sound.enhancer.isNotEmpty()) {
                    item {
                        ListSubHeader(
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                        ) {
                            Text("Enhancer")
                        }
                    }
                    items(sound.enhancer, key = { "enh-${it.control}" }) { ctrl ->
                        FilledTonalButton(
                            onClick = {
                                if (ctrl.positions.isEmpty()) return@FilledTonalButton
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val idx = ctrl.positions.indexOfFirst { it.name == ctrl.selectedPosition }.coerceAtLeast(0)
                                val next = ctrl.positions[(idx + 1) % ctrl.positions.size]
                                onCommand(WearCommand(WearCommand.SET_ENHANCER, strArg = next.name))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                            label = { Text(ctrl.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            secondaryLabel = { Text(ctrl.selectedLabel ?: "Off", maxLines = 1) },
                        )
                    }
                }

                // Tinnitus quick mute
                sound.tinnitus?.let { tsg ->
                    item {
                        SwitchButton(
                            checked = !tsg.muted,
                            onCheckedChange = { on ->
                                onCommand(WearCommand(WearCommand.SET_TINNITUS, strArg = "mute", intArg = if (on) 0 else 1))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                            icon = { Icon(Icons.Rounded.Waves, contentDescription = null) },
                            label = { Text("Tinnitus relief", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            secondaryLabel = { Text(if (tsg.muted) "Muted" else "Level ${tsg.levelStep ?: "—"}", maxLines = 1) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EqWatchCard(
    label: String,
    value: Int,
    scope: androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope,
    spec: androidx.wear.compose.material3.lazy.TransformationSpec,
    onChange: (Int) -> Unit,
) {
    with(scope) {
        Card(
            onClick = {},
            enabled = false,
            modifier = Modifier
                .fillMaxWidth()
                .transformedHeight(this, spec)
                .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
            transformation = SurfaceTransformation(spec),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FilledTonalIconButton(
                    onClick = { onChange((value - 1).coerceIn(-6, 6)) },
                    enabled = value > -6,
                    modifier = Modifier.size(IconButtonDefaults.ExtraSmallButtonSize),
                ) {
                    Icon(Icons.Rounded.Remove, "Decrease $label", Modifier.size(16.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = if (value > 0) "+$value dB" else "$value dB",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (value == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                    )
                }
                FilledTonalIconButton(
                    onClick = { onChange((value + 1).coerceIn(-6, 6)) },
                    enabled = value < 6,
                    modifier = Modifier.size(IconButtonDefaults.ExtraSmallButtonSize),
                ) {
                    Icon(Icons.Rounded.Add, "Increase $label", Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Page 3: Find My Hearing Aids (live RSSI proximity + haptic pulse) & device status. */
@Composable
private fun FindAndStatusPage(
    snapshot: WearStateSnapshot,
    isActivePage: Boolean,
    phoneReachable: Boolean,
    onCommand: (WearCommand) -> Unit,
    onRefresh: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val columnState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val hideIndicator = LocalScrollCaptureInProgress.current

    DisposableEffect(isActivePage) {
        if (isActivePage) onCommand(WearCommand(type = WearCommand.RSSI_PULSE, boolArg = true))
        onDispose {
            if (isActivePage) onCommand(WearCommand(type = WearCommand.RSSI_PULSE, boolArg = false))
        }
    }

    val strongest = listOfNotNull(snapshot.left?.rssi, snapshot.right?.rssi).maxOrNull()
    LaunchedEffect(isActivePage, strongest) {
        if (!isActivePage || strongest == null) return@LaunchedEffect
        val score = ((strongest + 100f) / 65f).coerceIn(0f, 1f)
        val gap = (1_600L - (score * 1_250f).toLong()).coerceIn(320L, 1_600L)
        while (true) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            delay(gap)
        }
    }

    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    ScreenScaffold(
        scrollState = columnState,
        scrollIndicator = { if (!hideIndicator) ScrollIndicator(state = columnState) },
        edgeButton = {
            EdgeButton(
                onClick = onRefresh,
                modifier = Modifier.scrollable(
                    columnState,
                    orientation = Orientation.Vertical,
                    reverseDirection = true,
                    overscrollEffect = rememberOverscrollEffect(),
                ),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Sync now")
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = columnState,
            contentPadding = contentPadding,
        ) {
            item {
                ListHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Radar, null, Modifier.size(16.dp))
                        Text("Find Aids")
                    }
                }
            }
            item {
                RssiAidCard("Left Aid", snapshot.left, fmt, this, transformationSpec)
            }
            item {
                RssiAidCard("Right Aid", snapshot.right, fmt, this, transformationSpec)
            }
            item {
                FilledTonalButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onCommand(WearCommand(type = WearCommand.CHIRP, intArg = 2))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    icon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
                    label = { Text("Chirp Aids", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                Card(
                    onClick = { onCommand(WearCommand(WearCommand.RECONNECT)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(
                        text = snapshot.left?.model ?: snapshot.right?.model ?: "GN Hearing Aids",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(if (phoneReachable) "Phone OK" else "Cached")
                            if (snapshot.demoMode) append(" · Demo")
                            snapshot.left?.firmware?.let { append(" · FW $it") }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Tap to reconnect BLE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun RssiAidCard(
    title: String,
    aid: AidSyncState?,
    fmt: SimpleDateFormat,
    scope: androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope,
    spec: androidx.wear.compose.material3.lazy.TransformationSpec,
) {
    val rssi = aid?.rssi
    val frac = if (rssi == null) 0f else ((rssi + 100f) / 65f).coerceIn(0.05f, 1f)
    with(scope) {
        Card(
            onClick = {},
            enabled = false,
            modifier = Modifier
                .fillMaxWidth()
                .transformedHeight(this, spec)
                .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
            transformation = SurfaceTransformation(spec),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = rssi?.let { "$it dBm" } ?: "Offline",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (rssi != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            val hint = when {
                rssi == null -> aid?.lastSeenMs?.let { "Last seen ${fmt.format(Date(it))}" } ?: "Out of range"
                rssi >= -55 -> "Very close"
                rssi >= -72 -> "Same room"
                rssi >= -85 -> "Nearby"
                else -> "Weak signal"
            }
            Text(
                text = "$hint · Bat ${aid?.batteryPercent?.let { "$it%" } ?: "—"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start,
            )
        }
    }
}

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun OpenHearWearPreview() {
    OpenHearWearTheme {
        OpenHearWearApp(
            snapshot = WearStateSnapshot.sampleDemo(),
            phoneReachable = true,
            onCommand = {},
            onRefresh = {},
            onEnablePreview = {},
        )
    }
}
