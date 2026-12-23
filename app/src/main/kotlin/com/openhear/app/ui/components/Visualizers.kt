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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.sp
import com.openhear.app.data.BatterySampleRow
import com.openhear.app.data.SurfaceStyle
import com.openhear.app.ui.theme.LocalSurfaceStyle
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.Eq
import com.openhear.protocol.ProximityMath
import com.openhear.protocol.StreamVolume
import kotlin.math.roundToInt

/**
 * Quiet section label placed above a grouped surface (native Settings / hardware app rhythm).
 */
@Composable
fun SectionLabel(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 0.9.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        trailing?.invoke()
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
}

/**
 * Primary grouped container adapting cleanly to the user's selected SurfaceStyle:
 * - TONAL: soft borderless elevated surface (default)
 * - OUTLINED: crisp hairline border on flat canvas
 * - MINIMAL: open layout separated by hairline dividers
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalSurfaceStyle.current
    val resolvedColor = containerColor ?: when (style) {
        SurfaceStyle.TONAL -> MaterialTheme.colorScheme.surfaceContainer
        SurfaceStyle.OUTLINED -> MaterialTheme.colorScheme.surfaceContainerLow
        SurfaceStyle.MINIMAL -> Color.Transparent
    }
    val resolvedBorder: BorderStroke? = when {
        borderColor != null -> BorderStroke(1.dp, borderColor)
        style == SurfaceStyle.OUTLINED -> BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    val shape = RoundedCornerShape(if (style == SurfaceStyle.MINIMAL) 0.dp else 18.dp)
    val innerPad = if (style == SurfaceStyle.MINIMAL && containerColor == null && borderColor == null) 4.dp else 16.dp

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = resolvedColor,
            border = resolvedBorder,
        ) {
            Column(modifier = Modifier.padding(innerPad), content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = resolvedColor,
            border = resolvedBorder,
        ) {
            Column(modifier = Modifier.padding(innerPad), content = content)
        }
    }
    if (style == SurfaceStyle.MINIMAL && containerColor == null && borderColor == null) {
        HairlineDivider(Modifier.padding(top = 6.dp))
    }
}

@Composable
fun BatteryArcRing(
    percent: Int?,
    charging: Boolean,
    sideLabel: String,
    accentColor: Color,
    size: Dp = 48.dp,
) {
    val target = ((percent ?: 0) / 100f).coerceIn(0f, 1f)
    val sweep by animateFloatAsState(targetValue = target * 300f, animationSpec = tween(420), label = "batArc")
    val ringColor = if (percent != null) OpenHearColors.battery(percent, charging) else MaterialTheme.colorScheme.outline
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 3.6.dp.toPx()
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
        if (charging) {
            Icon(Icons.Rounded.Bolt, contentDescription = "Charging", tint = OpenHearColors.Amber, modifier = Modifier.size(16.dp))
        } else {
            Text(
                text = sideLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
            )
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
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (muted) OpenHearColors.Coral else badgeColor),
                )
                Text(label, style = MaterialTheme.typography.titleSmall)
                if (startStep != null) {
                    Text(
                        text = "· start $startStep",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (muted) "Muted" else "$shownStep",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (muted) OpenHearColors.Coral else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.alignByBaseline(),
                )
                if (!muted) {
                    Text(
                        text = "/${StreamVolume.STEPS}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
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
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (muted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (muted) OpenHearColors.Coral else MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(
                    imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (muted) "Unmute $label" else "Mute $label",
                    modifier = Modifier.size(19.dp),
                )
            }

            FilledTonalIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onStepDelta(-1)
                },
                enabled = enabled && (muted || currentStep > 1),
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label", modifier = Modifier.size(19.dp))
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (startStep != null) {
                    val frac = (startStep - 1f) / (StreamVolume.STEPS - 1f)
                    val notchColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    Canvas(modifier = Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 10.dp)) {
                        val x = size.width * frac
                        drawLine(
                            color = notchColor,
                            start = Offset(x, 4.dp.toPx()),
                            end = Offset(x, size.height - 4.dp.toPx()),
                            strokeWidth = 1.5.dp.toPx(),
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
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase $label", modifier = Modifier.size(19.dp))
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
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (muted) OpenHearColors.Coral else badgeColor))
                Text(label, style = MaterialTheme.typography.titleSmall)
                if (defaultRaw != null) {
                    Text(
                        "· start $defaultRaw",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (muted) "Muted" else "$shown",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (muted) OpenHearColors.Coral else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.alignByBaseline(),
                )
                if (!muted) {
                    Text(
                        "/255",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilledTonalIconButton(
                onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onToggleMute() },
                enabled = enabled,
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (muted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (muted) OpenHearColors.Coral else MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(
                    if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (muted) "Unmute $label" else "Mute $label",
                    modifier = Modifier.size(19.dp),
                )
            }
            FilledTonalIconButton(
                onClick = { onCommitRaw((currentRaw - 4).coerceAtLeast(1)) },
                enabled = enabled && currentRaw > 1,
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) { Icon(Icons.Rounded.Remove, "Fine down", Modifier.size(19.dp)) }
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
                colors = SliderDefaults.colors(
                    thumbColor = badgeColor,
                    activeTrackColor = badgeColor,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
            )
            FilledTonalIconButton(
                onClick = { onCommitRaw((currentRaw + 4).coerceAtMost(255)) },
                enabled = enabled && currentRaw < 255,
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) { Icon(Icons.Rounded.Add, "Fine up", Modifier.size(19.dp)) }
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
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val zeroColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val nodeBg = MaterialTheme.colorScheme.surfaceContainer
    val bAnim by animateFloatAsState(eq.bass.toFloat(), tween(200), label = "eqB")
    val mAnim by animateFloatAsState(eq.middle.toFloat(), tween(200), label = "eqM")
    val tAnim by animateFloatAsState(eq.treble.toFloat(), tween(200), label = "eqT")

    Canvas(modifier = modifier.fillMaxWidth().height(118.dp)) {
        val w = size.width
        val h = size.height
        val padY = 14.dp.toPx()
        val usableH = h - padY * 2f
        fun yFor(db: Float): Float = padY + usableH * (1f - (db + 6f) / 12f)

        for (db in listOf(-6, -3, 0, 3, 6)) {
            val y = yFor(db.toFloat())
            drawLine(
                color = if (db == 0) zeroColor else gridColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (db == 0) 1.2.dp.toPx() else 0.75.dp.toPx(),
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
                listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.01f)),
            ),
        )
        drawPath(curve, color = lineColor, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))

        for (pt in listOf(pB, pM, pT)) {
            drawCircle(color = nodeBg, radius = 6.dp.toPx(), center = pt)
            drawCircle(color = lineColor, radius = 4.2.dp.toPx(), center = pt, style = Stroke(2.2.dp.toPx()))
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
        animationSpec = infiniteRepeatable(tween(2_000), RepeatMode.Restart),
        label = "radarPulse",
    )
    val track = MaterialTheme.colorScheme.outlineVariant

    Box(modifier = modifier.size(128.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f - 4.dp.toPx()
            val c = Offset(size.width / 2f, size.height / 2f)
            for (frac in listOf(0.36f, 0.68f, 1.0f)) {
                drawCircle(color = track, radius = maxR * frac, center = c, style = Stroke(0.9.dp.toPx()))
            }
            if (rssi != null) {
                drawCircle(
                    color = accentColor.copy(alpha = (1f - pulse) * 0.25f),
                    radius = maxR * (0.28f + pulse * 0.72f),
                    center = c,
                    style = Stroke(1.6.dp.toPx()),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.14f),
                    radius = maxR * (0.26f + animScore * 0.70f),
                    center = c,
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(sideLabel, style = MaterialTheme.typography.labelSmall, color = accentColor, fontWeight = FontWeight.SemiBold)
            Text(
                text = rssi?.let { "$it" } ?: "—",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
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
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val leftSamples = samples.filter { it.side == "LEFT" }.sortedBy { it.timestampMs }
    val rightSamples = samples.filter { it.side == "RIGHT" }.sortedBy { it.timestampMs }

    if (leftSamples.size < 2 && rightSamples.size < 2) {
        Box(
            modifier = modifier.fillMaxWidth().height(110.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Battery curve populates as samples are logged.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val minTs = samples.minOf { it.timestampMs }
    val maxTs = samples.maxOf { it.timestampMs }.coerceAtLeast(minTs + 60_000L)
    val span = (maxTs - minTs).toFloat()

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier = Modifier.height(132.dp).padding(end = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("100", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("50", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("0%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(modifier = Modifier.weight(1f).height(132.dp)) {
            val w = size.width
            val h = size.height
            val pad = 8.dp.toPx()
            fun xOf(ts: Long) = ((ts - minTs) / span) * w
            fun yOf(pct: Int) = pad + (h - pad * 2f) * (1f - pct.coerceIn(0, 100) / 100f)

            for (pct in listOf(0, 50, 100)) {
                drawLine(grid, Offset(0f, yOf(pct)), Offset(w, yOf(pct)), strokeWidth = 0.8.dp.toPx())
            }

            fun drawSeries(rows: List<BatterySampleRow>, color: Color) {
                if (rows.size < 2) return
                val path = Path().apply {
                    moveTo(xOf(rows.first().timestampMs), yOf(rows.first().percent))
                    for (i in 1 until rows.size) {
                        lineTo(xOf(rows[i].timestampMs), yOf(rows[i].percent))
                    }
                }
                drawPath(path, color = color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
                val last = rows.last()
                drawCircle(color, radius = 3.5.dp.toPx(), center = Offset(xOf(last.timestampMs), yOf(last.percent)))
            }

            drawSeries(leftSamples, OpenHearColors.LeftEar)
            drawSeries(rightSamples, OpenHearColors.RightEar)
        }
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

    Canvas(modifier = modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
        drawRect(track)
        if (anim > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(OpenHearColors.Mint, OpenHearColors.Amber, OpenHearColors.Coral),
                ),
                size = Size(size.width * anim, size.height),
            )
        }
        val tx = size.width * threshFrac
        drawLine(marker, Offset(tx, 0f), Offset(tx, size.height), strokeWidth = 1.8.dp.toPx())
    }
}

@Composable
fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
