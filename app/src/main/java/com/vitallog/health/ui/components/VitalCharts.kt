package com.vitallog.health.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitallog.health.R
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.model.BreathingPattern
import com.vitallog.health.domain.HrvSpectralResult
import com.vitallog.health.ui.theme.VitalColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun ReadinessRingGauge(
    score: Int,
    hasData: Boolean,
    accentColor: Color,
    tierLabel: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(196.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            val stroke = 14.dp.toPx()
            val diameter = min(size.width, size.height) - stroke
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            // Background track
            drawArc(
                color = Color(0xFF132C2D),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )

            // Active progress arc
            val sweep = if (hasData) (score.coerceIn(0, 100) / 100f) * 270f else 0f
            if (sweep > 1f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(VitalColors.TealDark, accentColor, VitalColors.TealBright)
                    ),
                    startAngle = 135f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.2.sp
            )
            Text(
                text = if (hasData) "$score" else "--",
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                color = if (hasData) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (hasData) tierLabel else "—",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun RrTachogramCanvas(
    rrIntervalsMs: List<Double>,
    modifier: Modifier = Modifier,
    artifactIndices: Set<Int> = emptySet()
) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    Canvas(modifier = modifier.fillMaxWidth().height(130.dp)) {
        if (rrIntervalsMs.size < 2) {
            drawLine(
                color = gridColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 1.5f
            )
            return@Canvas
        }
        val window = rrIntervalsMs.takeLast(120)
        val offsetIndex = (rrIntervalsMs.size - window.size).coerceAtLeast(0)
        val minRr = (window.minOrNull() ?: 600.0) - 25.0
        val maxRr = (window.maxOrNull() ?: 1100.0) + 25.0
        val span = (maxRr - minRr).coerceAtLeast(40.0)

        // Subtle horizontal grid lines
        for (i in 1..3) {
            val y = size.height * i / 4f
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }

        val path = Path()
        val fillPath = Path()
        val stepX = size.width / (window.size - 1).coerceAtLeast(1)

        window.forEachIndexed { idx, rr ->
            val x = idx * stepX
            val norm = ((rr - minRr) / span).toFloat().coerceIn(0f, 1f)
            val y = size.height - norm * (size.height - 12f) - 6f
            if (idx == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if ((offsetIndex + idx) in artifactIndices) {
                drawCircle(color = VitalColors.Coral, radius = 4.5f, center = Offset(x, y))
            }
        }
        fillPath.lineTo(size.width, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                listOf(VitalColors.Teal.copy(alpha = 0.28f), Color.Transparent)
            )
        )
        drawPath(
            path = path,
            color = VitalColors.TealBright,
            style = Stroke(width = 2.6f, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun PoincareScatterCanvas(
    rrIntervalsMs: List<Double>,
    sd1Ms: Float,
    sd2Ms: Float,
    modifier: Modifier = Modifier
) {
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    Canvas(modifier = modifier.fillMaxWidth().height(170.dp)) {
        val pad = 16f
        val plotSize = min(size.width, size.height) - pad * 2
        val left = (size.width - plotSize) / 2f
        val top = (size.height - plotSize) / 2f

        // Bounding frame & identity diagonal y = x
        drawRect(
            color = borderColor,
            topLeft = Offset(left, top),
            size = Size(plotSize, plotSize),
            style = Stroke(width = 1.2f)
        )
        drawLine(
            color = borderColor,
            start = Offset(left, top + plotSize),
            end = Offset(left + plotSize, top),
            strokeWidth = 1.2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
        )

        if (rrIntervalsMs.size < 3) return@Canvas
        val minRr = (rrIntervalsMs.minOrNull() ?: 600.0) - 40.0
        val maxRr = (rrIntervalsMs.maxOrNull() ?: 1200.0) + 40.0
        val span = (maxRr - minRr).coerceAtLeast(120.0)

        fun mapX(rr: Double): Float = left + ((rr - minRr) / span).toFloat().coerceIn(0f, 1f) * plotSize
        fun mapY(rr: Double): Float = top + plotSize - ((rr - minRr) / span).toFloat().coerceIn(0f, 1f) * plotSize

        // Scatter points (RR_n, RR_{n+1})
        for (i in 0 until rrIntervalsMs.lastIndex) {
            val x = mapX(rrIntervalsMs[i])
            val y = mapY(rrIntervalsMs[i + 1])
            drawCircle(
                color = VitalColors.TealBright.copy(alpha = 0.72f),
                radius = 3.2f,
                center = Offset(x, y)
            )
        }

        // SD1 / SD2 clinical ellipse rotated 45 deg around (mean, mean)
        val mean = rrIntervalsMs.average()
        val cx = mapX(mean)
        val cy = mapY(mean)
        val rx = ((sd2Ms * 2.0 / span) * plotSize).toFloat().coerceIn(8f, plotSize * 0.45f)
        val ry = ((sd1Ms * 2.0 / span) * plotSize).toFloat().coerceIn(6f, plotSize * 0.45f)

        rotate(degrees = -45f, pivot = Offset(cx, cy)) {
            drawOval(
                color = VitalColors.Amber.copy(alpha = 0.85f),
                topLeft = Offset(cx - rx, cy - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = 2.4f)
            )
        }
    }
}

@Composable
fun SpectralPowerBars(
    spectral: HrvSpectralResult,
    modifier: Modifier = Modifier
) {
    val maxPower = maxOf(spectral.vlfPowerMs2, spectral.lfPowerMs2, spectral.hfPowerMs2, 1f)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SpectralBarRow("VLF (0.003–0.04 Hz)", spectral.vlfPowerMs2, maxPower, VitalColors.Violet)
        SpectralBarRow("LF  (0.04–0.15 Hz)", spectral.lfPowerMs2, maxPower, VitalColors.Amber)
        SpectralBarRow("HF  (0.15–0.40 Hz)", spectral.hfPowerMs2, maxPower, VitalColors.Teal)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = String.format(Locale.US, "LF/HF %.2f", spectral.lfHfRatio),
                style = MaterialTheme.typography.labelMedium,
                color = VitalColors.TealBright
            )
            Text(
                text = String.format(Locale.US, "LFnu %.0f%% · HFnu %.0f%%", spectral.lfNu, spectral.hfNu),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = String.format(Locale.US, "EDR %.1f br/m", spectral.edrBreathsPerMin),
                style = MaterialTheme.typography.labelMedium,
                color = VitalColors.Cyan
            )
        }
    }
}

@Composable
private fun SpectralBarRow(label: String, power: Float, maxPower: Float, color: Color) {
    val frac = (power / maxPower).coerceIn(0.02f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                String.format(Locale.US, "%.0f ms²", power),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = color
            )
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(8.dp)) {
            drawRoundRect(
                color = Color(0xFF142628),
                cornerRadius = CornerRadius(4f, 4f),
                size = size
            )
            drawRoundRect(
                color = color,
                cornerRadius = CornerRadius(4f, 4f),
                size = Size(size.width * frac, size.height)
            )
        }
    }
}

@Composable
fun CouplingQuadrantCanvas(
    acwrRatio: Float,
    hrvZScore: Float,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    Canvas(modifier = modifier.fillMaxWidth().height(150.dp)) {
        val pad = 14f
        val w = size.width - pad * 2
        val h = size.height - pad * 2

        // Quadrant fills
        val midX = pad + w * 0.58f // ACWR ~1.25 threshold
        val midY = pad + h * 0.50f // HRV z = 0

        // Top-left: Fresh / Peak (low-normal ACWR, +HRV)
        drawRect(VitalColors.Teal.copy(alpha = 0.10f), Offset(pad, pad), Size(midX - pad, midY - pad))
        // Top-right: Functional Load (+ACWR, +HRV)
        drawRect(VitalColors.Amber.copy(alpha = 0.10f), Offset(midX, pad), Size(pad + w - midX, midY - pad))
        // Bottom-left: Non-training stressor / illness (low ACWR, -HRV)
        drawRect(VitalColors.Violet.copy(alpha = 0.10f), Offset(pad, midY), Size(midX - pad, pad + h - midY))
        // Bottom-right: Overreaching warning (high ACWR, -HRV)
        drawRect(VitalColors.Coral.copy(alpha = 0.14f), Offset(midX, midY), Size(pad + w - midX, pad + h - midY))

        drawRect(grid, Offset(pad, pad), Size(w, h), style = Stroke(1.2f))
        drawLine(grid, Offset(midX, pad), Offset(midX, pad + h), strokeWidth = 1.2f)
        drawLine(grid, Offset(pad, midY), Offset(pad + w, midY), strokeWidth = 1.2f)

        // Map ACWR 0.2..2.0 -> X, HRV Z -2.5..+2.5 -> Y
        val normX = ((acwrRatio - 0.2f) / 1.8f).coerceIn(0.03f, 0.97f)
        val normY = ((hrvZScore + 2.5f) / 5.0f).coerceIn(0.05f, 0.95f)
        val px = pad + normX * w
        val py = pad + h - normY * h

        drawCircle(dotColor.copy(alpha = 0.28f), radius = 16f, center = Offset(px, py))
        drawCircle(dotColor, radius = 7.5f, center = Offset(px, py))
    }
}

@Composable
fun DualLineTrendCanvas(
    primaryValues: List<Float>,
    modifier: Modifier = Modifier,
    secondaryValues: List<Float> = emptyList(),
    primaryColor: Color = VitalColors.TealBright,
    secondaryColor: Color = VitalColors.Amber
) {
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    Canvas(modifier = modifier.fillMaxWidth().height(124.dp)) {
        if (primaryValues.size < 2) {
            drawLine(grid, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.5f)
            return@Canvas
        }
        val combined = primaryValues + secondaryValues
        val minV = (combined.minOrNull() ?: 0f)
        val maxV = (combined.maxOrNull() ?: 100f)
        val padSpan = max((maxV - minV) * 0.15f, 1f)
        val lo = minV - padSpan
        val hi = maxV + padSpan
        val span = (hi - lo).coerceAtLeast(1f)

        for (i in 1..3) {
            val y = size.height * i / 4f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f)
        }

        fun drawSeries(values: List<Float>, color: Color, strokeWidth: Float) {
            if (values.size < 2) return
            val path = Path()
            val step = size.width / (values.size - 1).coerceAtLeast(1)
            values.forEachIndexed { idx, v ->
                val x = idx * step
                val y = size.height - ((v - lo) / span).coerceIn(0f, 1f) * (size.height - 12f) - 6f
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                drawCircle(color, radius = 3.2f, center = Offset(x, y))
            }
            drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        }

        if (secondaryValues.size >= 2) {
            drawSeries(secondaryValues, secondaryColor, 2.4f)
        }
        drawSeries(primaryValues, primaryColor, 3.0f)
    }
}

@Composable
fun SleepStageStackedChart(
    nights: List<SleepLogEntity>,
    modifier: Modifier = Modifier
) {
    val recent = nights.take(7).reversed()
    Canvas(modifier = modifier.fillMaxWidth().height(116.dp)) {
        if (recent.isEmpty()) return@Canvas
        val maxMin = max(
            recent.maxOf { max(it.totalSleepMin + it.awakeMin, it.deepMin + it.remMin + it.lightMin + it.awakeMin) },
            480
        ).toFloat()
        val gap = 10f
        val barWidth = ((size.width - gap * (recent.size + 1)) / recent.size).coerceIn(14f, 44f)
        val totalBarsWidth = recent.size * barWidth + (recent.size - 1) * gap
        val startX = (size.width - totalBarsWidth) / 2f

        recent.forEachIndexed { idx, night ->
            val x = startX + idx * (barWidth + gap)
            var currentTop = size.height
            val segments = listOf(
                night.deepMin to VitalColors.TealDark,
                night.remMin to VitalColors.Cyan,
                (if (night.lightMin > 0) night.lightMin else (night.totalSleepMin - night.deepMin - night.remMin).coerceAtLeast(0)) to VitalColors.Teal.copy(alpha = 0.55f),
                night.awakeMin to VitalColors.Amber.copy(alpha = 0.65f)
            )
            for ((mins, color) in segments) {
                if (mins <= 0) continue
                val h = (mins / maxMin) * (size.height - 8f)
                currentTop -= h
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, currentTop),
                    size = Size(barWidth, h.coerceAtLeast(2f)),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }
        }
    }
}

@Composable
fun ResonanceBreathingPacer(
    pattern: BreathingPattern,
    cycleProgressSec: Float,
    coherenceScore: Int,
    modifier: Modifier = Modifier
) {
    val totalCycle = (pattern.inhaleSec + pattern.holdInSec + pattern.exhaleSec + pattern.holdOutSec)
        .coerceAtLeast(4f)
    val t = ((cycleProgressSec % totalCycle) + totalCycle) % totalCycle

    val inhaleLabel = stringResource(R.string.breathing_inhale)
    val holdLabel = stringResource(R.string.breathing_hold)
    val exhaleLabel = stringResource(R.string.breathing_exhale)

    val (phaseLabel, radiusFraction, phaseColor) = when {
        t < pattern.inhaleSec -> {
            val f = t / pattern.inhaleSec.coerceAtLeast(0.1f)
            Triple(inhaleLabel, 0.38f + 0.56f * (0.5f - 0.5f * cos(f * PI).toFloat()), VitalColors.TealBright)
        }
        t < pattern.inhaleSec + pattern.holdInSec -> {
            Triple(holdLabel, 0.94f, VitalColors.Cyan)
        }
        t < pattern.inhaleSec + pattern.holdInSec + pattern.exhaleSec -> {
            val f = (t - pattern.inhaleSec - pattern.holdInSec) / pattern.exhaleSec.coerceAtLeast(0.1f)
            Triple(exhaleLabel, 0.94f - 0.56f * (0.5f - 0.5f * cos(f * PI).toFloat()), VitalColors.Teal)
        }
        else -> {
            Triple(holdLabel, 0.38f, VitalColors.Slate)
        }
    }

    Box(
        modifier = modifier.fillMaxWidth().height(170.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(156.dp)) {
            val maxR = min(size.width, size.height) / 2f - 4f
            val r = maxR * radiusFraction
            drawCircle(
                color = phaseColor.copy(alpha = 0.16f),
                radius = maxR
            )
            drawCircle(
                brush = Brush.radialGradient(listOf(phaseColor.copy(alpha = 0.55f), phaseColor.copy(alpha = 0.12f))),
                radius = r
            )
            drawCircle(
                color = phaseColor,
                radius = r,
                style = Stroke(width = 3f)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = phaseLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = String.format(Locale.US, "RSA %d%%", coherenceScore),
                style = MaterialTheme.typography.labelMedium,
                color = VitalColors.TealBright
            )
        }
    }
}
