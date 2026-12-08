package com.openhear.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openhear.app.data.BatterySampleRow
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Eq
import com.openhear.protocol.ProximityMath
import com.openhear.protocol.StreamVolume
import kotlin.math.roundToInt

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    }
}

@Composable
fun BatteryArcRing(
    percent: Int?,
    charging: Boolean,
    sideLabel: String,
    accentColor: Color,
    size: Dp = 54.dp,
) {
    val target = ((percent ?: 0) / 100f).coerceIn(0f, 1f)
    val sweep by animateFloatAsState(targetValue = target * 300f, animationSpec = tween(450), label = "batArc")
    val ringColor = if (percent != null) OpenHearColors.battery(percent, charging) else MaterialTheme.colorScheme.outline
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = trackColor,
                startAngle = 120f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (percent != null) {
                drawArc(
                    color = ringColor,
                    startAngle = 120f,
                    sweepAngle = sweep.coerceAtLeast(6f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (charging) {
                Icon(Icons.Rounded.Bolt, contentDescription = "Charging", tint = OpenHearColors.Amber, modifier = Modifier.size(16.dp))
            } else {
                Text(
                    text = sideLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = accentColor,
                )
            }
        }
    }
}

/**
 * Tactile 1..13 hearing-aid volume deck row with audiologist START notch,
 * commit-on-release slider, step buttons, and mute toggle.
 */
@Composable
fun StepVolumeRow(
    label: String,
    badgeColor: Color,
    currentStep: Int,
    startStep: Int?,
    muted: Boolean,
    enabled: Boolean,
    onStepDelta: (Int) -> Unit,
    onCommitStep: (Int) -> Unit,
    onToggleMute: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var draft by remember(currentStep) { mutableFloatStateOf(currentStep.toFloat()) }
    val shownStep = if (dragging) draft.roundToInt() else currentStep

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (muted) OpenHearColors.Coral else badgeColor),
                )
                Text(label, style = MaterialTheme.typography.titleMedium)
                if (startStep != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = "Start $startStep",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = if (muted) "MUTED" else "$shownStep / ${StreamVolume.STEPS}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (muted) OpenHearColors.Coral else badgeColor,
            )
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilledTonalIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleMute()
                },
                enabled = enabled,
                modifier = Modifier.size(44.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (muted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (muted) OpenHearColors.Coral else MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(
                    imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (muted) "Unmute $label" else "Mute $label",
                )
            }

            FilledTonalIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onStepDelta(-1)
                },
                enabled = enabled && (muted || currentStep > 1),
                modifier = Modifier.size(44.dp),
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label")
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (startStep != null) {
                    val frac = (startStep - 1f) / (StreamVolume.STEPS - 1f)
                    val notchColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    Canvas(modifier = Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 10.dp)) {
                        val x = size.width * frac
                        drawLine(
                            color = notchColor,
                            start = Offset(x, 2.dp.toPx()),
                            end = Offset(x, size.height - 2.dp.toPx()),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
                Slider(
                    value = if (muted && !dragging) 1f else draft,
                    onValueChange = {
                        dragging = true
                        draft = it
                    },
                    onValueChangeFinished = {
                        dragging = false
                        val target = draft.roundToInt().coerceIn(1, StreamVolume.STEPS)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCommitStep(target)
                    },
                    valueRange = 1f..StreamVolume.STEPS.toFloat(),
                    steps = StreamVolume.STEPS - 2,
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = if (muted) OpenHearColors.Coral else badgeColor,
                        activeTrackColor = if (muted) OpenHearColors.Coral.copy(alpha = 0.35f) else badgeColor,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                )
            }

            FilledTonalIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onStepDelta(+1)
                },
                enabled = enabled && currentStep < StreamVolume.STEPS,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase $label")
            }
        }
    }
}

/** Continuous 1..255 raw attenuation slider for micro-volume tuning. */
@Composable
fun FineVolumeRow(
    label: String,
    badgeColor: Color,
    currentRaw: Int,
    defaultRaw: Int?,
    muted: Boolean,
    enabled: Boolean,
    onCommitRaw: (Int) -> Unit,
    onToggleMute: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var draft by remember(currentRaw) { mutableFloatStateOf(currentRaw.coerceIn(1, 255).toFloat()) }
    val shown = if (dragging) draft.roundToInt() else currentRaw

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (muted) OpenHearColors.Coral else badgeColor))
                Text(label, style = MaterialTheme.typography.titleMedium)
                if (defaultRaw != null) {
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Text(
                            "Start $defaultRaw",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = if (muted) "MUTED" else "$shown / 255",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (muted) OpenHearColors.Coral else badgeColor,
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilledTonalIconButton(
                onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onToggleMute() },
                enabled = enabled,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (muted) "Unmute $label" else "Mute $label",
                )
            }
            FilledTonalIconButton(
                onClick = { onCommitRaw((currentRaw - 4).coerceAtLeast(1)) },
                enabled = enabled && currentRaw > 1,
                modifier = Modifier.size(40.dp),
            ) { Icon(Icons.Rounded.Remove, "Fine down") }
            Slider(
                value = if (muted && !dragging) 1f else draft,
                onValueChange = { dragging = true; draft = it },
                onValueChangeFinished = {
                    dragging = false
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCommitRaw(draft.roundToInt().coerceIn(1, 255))
                },
                valueRange = 1f..255f,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = badgeColor, activeTrackColor = badgeColor),
            )
            FilledTonalIconButton(
                onClick = { onCommitRaw((currentRaw + 4).coerceAtMost(255)) },
                enabled = enabled && currentRaw < 255,
                modifier = Modifier.size(40.dp),
            ) { Icon(Icons.Rounded.Add, "Fine up") }
        }
    }
}

/** Smooth 3-band EQ frequency-response visualizer (-6..+6 dB). */
@Composable
fun EqCurveCanvas(
    eq: Eq,
    modifier: Modifier = Modifier,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val zeroColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val bAnim by animateFloatAsState(eq.bass.toFloat(), tween(220), label = "eqB")
    val mAnim by animateFloatAsState(eq.middle.toFloat(), tween(220), label = "eqM")
    val tAnim by animateFloatAsState(eq.treble.toFloat(), tween(220), label = "eqT")

    Canvas(modifier = modifier.fillMaxWidth().height(126.dp)) {
        val w = size.width
        val h = size.height
        val padY = 16.dp.toPx()
        val usableH = h - padY * 2f
        fun yFor(db: Float): Float = padY + usableH * (1f - (db + 6f) / 12f)

        // Horizontal dB lines (-6, -3, 0, +3, +6)
        for (db in listOf(-6, -3, 0, 3, 6)) {
            val y = yFor(db.toFloat())
            drawLine(
                color = if (db == 0) zeroColor else gridColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (db == 0) 1.5.dp.toPx() else 1.dp.toPx(),
            )
        }

        val p0 = Offset(0f, yFor(bAnim * 0.85f))
        val pB = Offset(w * 0.18f, yFor(bAnim))
        val pM = Offset(w * 0.50f, yFor(mAnim))
        val pT = Offset(w * 0.82f, yFor(tAnim))
        val pEnd = Offset(w, yFor(tAnim * 0.85f))

        val curve = Path().apply {
            moveTo(p0.x, p0.y)
            cubicTo(w * 0.08f, p0.y, w * 0.10f, pB.y, pB.x, pB.y)
            cubicTo(w * 0.30f, pB.y, w * 0.36f, pM.y, pM.x, pM.y)
            cubicTo(w * 0.64f, pM.y, w * 0.70f, pT.y, pT.x, pT.y)
            cubicTo(w * 0.90f, pT.y, w * 0.92f, pEnd.y, pEnd.x, pEnd.y)
        }

        val fill = Path().apply {
            addPath(curve)
            lineTo(w, yFor(0f))
            lineTo(0f, yFor(0f))
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                listOf(lineColor.copy(alpha = 0.30f), lineColor.copy(alpha = 0.02f)),
            ),
        )
        drawPath(curve, color = lineColor, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))

        for (pt in listOf(pB, pM, pT)) {
            drawCircle(color = lineColor.copy(alpha = 0.25f), radius = 11.dp.toPx(), center = pt)
            drawCircle(color = lineColor, radius = 5.dp.toPx(), center = pt)
        }
    }
}

/** Animated radar proximity visualizer for Find My Hearing Aids. */
@Composable
fun RadarProximityGauge(
    rssi: Int?,
    sideLabel: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val score = rssi?.let { ProximityMath.score(it) } ?: 0f
    val animScore by animateFloatAsState(score, tween(350), label = "rssiScore")
    val pulse by rememberInfiniteTransition(label = "radar").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_800), RepeatMode.Restart),
        label = "radarPulse",
    )
    val track = MaterialTheme.colorScheme.outlineVariant

    Box(modifier = modifier.size(132.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f - 4.dp.toPx()
            val c = Offset(size.width / 2f, size.height / 2f)
            for (frac in listOf(0.35f, 0.65f, 1.0f)) {
                drawCircle(color = track, radius = maxR * frac, center = c, style = Stroke(1.2.dp.toPx()))
            }
            if (rssi != null) {
                drawCircle(
                    color = accentColor.copy(alpha = (1f - pulse) * 0.28f),
                    radius = maxR * (0.25f + pulse * 0.75f),
                    center = c,
                    style = Stroke(2.dp.toPx()),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.18f),
                    radius = maxR * (0.28f + animScore * 0.68f),
                    center = c,
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(sideLabel, style = MaterialTheme.typography.labelMedium, color = accentColor, fontWeight = FontWeight.Bold)
            Text(
                text = rssi?.let { "$it" } ?: "—",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (rssi != null) "dBm" else "offline",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Dual-ear battery drain sparkline chart. */
@Composable
fun BatteryHistoryChart(
    samples: List<BatterySampleRow>,
    modifier: Modifier = Modifier,
) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val leftSamples = samples.filter { it.side == "LEFT" }.sortedBy { it.timestampMs }
    val rightSamples = samples.filter { it.side == "RIGHT" }.sortedBy { it.timestampMs }

    if (leftSamples.size < 2 && rightSamples.size < 2) {
        Box(
            modifier = modifier.fillMaxWidth().height(120.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Battery curve will populate as samples are logged.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val minTs = samples.minOf { it.timestampMs }
    val maxTs = samples.maxOf { it.timestampMs }.coerceAtLeast(minTs + 60_000L)
    val span = (maxTs - minTs).toFloat()

    Canvas(modifier = modifier.fillMaxWidth().height(140.dp)) {
        val w = size.width
        val h = size.height
        val pad = 10.dp.toPx()
        fun xOf(ts: Long) = ((ts - minTs) / span) * w
        fun yOf(pct: Int) = pad + (h - pad * 2f) * (1f - pct.coerceIn(0, 100) / 100f)

        for (pct in listOf(0, 25, 50, 75, 100)) {
            drawLine(grid, Offset(0f, yOf(pct)), Offset(w, yOf(pct)), strokeWidth = 1.dp.toPx())
        }

        fun drawSeries(rows: List<BatterySampleRow>, color: Color) {
            if (rows.size < 2) return
            val path = Path().apply {
                moveTo(xOf(rows.first().timestampMs), yOf(rows.first().percent))
                for (i in 1 until rows.size) {
                    lineTo(xOf(rows[i].timestampMs), yOf(rows[i].percent))
                }
            }
            drawPath(path, color = color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            val last = rows.last()
            drawCircle(color, radius = 4.dp.toPx(), center = Offset(xOf(last.timestampMs), yOf(last.percent)))
        }

        drawSeries(leftSamples, OpenHearColors.LeftEar)
        drawSeries(rightSamples, OpenHearColors.RightEar)
    }
}

@Composable
fun DbMeterBar(
    db: Float?,
    thresholdDb: Int,
    modifier: Modifier = Modifier,
) {
    val frac = if (db == null) 0f else ((db - 30f) / 75f).coerceIn(0f, 1f)
    val anim by animateFloatAsState(frac, tween(120), label = "dbBar")
    val threshFrac = ((thresholdDb - 30f) / 75f).coerceIn(0f, 1f)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val marker = MaterialTheme.colorScheme.onSurface

    Canvas(modifier = modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp))) {
        drawRect(track)
        if (anim > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(OpenHearColors.Mint, OpenHearColors.Teal, OpenHearColors.Amber, OpenHearColors.Coral),
                ),
                size = Size(size.width * anim, size.height),
            )
        }
        val tx = size.width * threshFrac
        drawLine(marker, Offset(tx, 0f), Offset(tx, size.height), strokeWidth = 2.dp.toPx())
    }
}

@Composable
fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
