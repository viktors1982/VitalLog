package com.vitallog.health.domain

import com.vitallog.health.data.local.SleepLogEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class SleepSummary(
    val latestNightScore: Int,
    val avgDurationMin7d: Int,
    val avgEfficiencyPct: Float,
    val avgDeepPct: Float,
    val avgRemPct: Float,
    val sleepDebt14dHours: Float,
    val bedtimeRegularityScore: Int,
    val nightsCount: Int,
    val optimalBedtimeHourMin: String = "23:00",
    val caffeineCutoffHourMin: String = "15:00",
    val activeJetLag: CircadianRecoveryStatus? = null
)

/**
 * Sleep Architecture, Efficiency, Circadian Regularity & 14-Day Cumulative Sleep Debt Engine.
 */
object SleepAnalyticsEngine {

    fun scoreSingleNight(log: SleepLogEntity, targetHours: Float = 7.75f): Int {
        val safeTargetHours = if (targetHours.isFinite()) targetHours else 7.75f
        val targetMin = (safeTargetHours * 60f).coerceIn(240f, 660f)
        val total = log.totalSleepMin.coerceAtLeast(1)
        val timeInBed = ((log.endTimeMs - log.startTimeMs) / 60_000L).toInt()
            .coerceAtLeast(total + log.awakeMin)
            .coerceAtLeast(1)
        val efficiency = (total.toFloat() / timeInBed.toFloat() * 100f).coerceIn(0f, 100f)

        // Duration sub-score (max 55 pts)
        val durationRatio = (total / targetMin).coerceIn(0f, 1.15f)
        val durationPts = when {
            durationRatio >= 0.95f && durationRatio <= 1.12f -> 55f
            durationRatio < 0.95f -> (durationRatio / 0.95f * 55f)
            else -> 52f
        }

        // Efficiency sub-score (max 25 pts; >=88% optimal)
        val effPts = ((efficiency - 65f) / 25f * 25f).coerceIn(0f, 25f)

        // Architecture sub-score (max 20 pts; clinical targets: Deep 15-25%, REM 20-25%)
        val hasStages = (log.deepMin + log.remMin) > 0
        val stagePts = if (hasStages) {
            val deepPct = log.deepMin * 100f / total
            val remPct = log.remMin * 100f / total
            val deepScore = (10f - abs(deepPct - 20f) * 0.45f).coerceIn(2f, 10f)
            val remScore = (10f - abs(remPct - 22f) * 0.45f).coerceIn(2f, 10f)
            deepScore + remScore
        } else {
            15f // Neutral when wearable doesn't provide stage breakdown
        }

        return (durationPts + effPts + stagePts).roundToInt().coerceIn(5, 100)
    }

    fun summarize(
        logs: List<SleepLogEntity>,
        targetHours: Float = 7.75f,
        zoneId: ZoneId = ZoneId.systemDefault(),
        activeJetLag: CircadianRecoveryStatus? = null
    ): SleepSummary? {
        if (logs.isEmpty()) return null
        val safeTargetHours = if (targetHours.isFinite()) targetHours.coerceIn(4f, 11f) else 7.75f
        val sorted = logs.sortedByDescending { it.endTimeMs }
        val latestScore = scoreSingleNight(sorted.first(), safeTargetHours)

        val last7 = sorted.take(7)
        val avgDuration = last7.map { it.totalSleepMin }.average().roundToInt()

        val efficiencies = last7.map { log ->
            val tib = ((log.endTimeMs - log.startTimeMs) / 60_000L).toInt()
                .coerceAtLeast(log.totalSleepMin + log.awakeMin).coerceAtLeast(1)
            (log.totalSleepMin * 100f / tib).coerceIn(0f, 100f)
        }
        val avgEff = efficiencies.average().toFloat()

        val staged = last7.filter { (it.deepMin + it.remMin) > 0 && it.totalSleepMin > 0 }
        val avgDeepPct = if (staged.isNotEmpty()) {
            staged.map { it.deepMin * 100.0 / it.totalSleepMin }.average().toFloat()
        } else 0f
        val avgRemPct = if (staged.isNotEmpty()) {
            staged.map { it.remMin * 100.0 / it.totalSleepMin }.average().toFloat()
        } else 0f

        // 14-day cumulative sleep debt (positive = owed sleep hours, surplus capped at +1h/night)
        val targetMin = (safeTargetHours * 60f)
        val last14 = sorted.take(14)
        var debtMin = 0f
        for (log in last14) {
            val nightDiff = targetMin - log.totalSleepMin
            debtMin += nightDiff.coerceAtLeast(-60f)
        }
        val sleepDebtHours = (debtMin / 60f).coerceAtLeast(0f)

        // True circular statistics on the 24-hour clock (invariant across midnight & noon/shift schedules)
        val twoPi = 2.0 * PI
        var sumSin = 0.0
        var sumCos = 0.0
        for (log in last14) {
            val zdt = Instant.ofEpochMilli(log.startTimeMs).atZone(zoneId)
            val minsFromMidnight = zdt.hour * 60 + zdt.minute
            val angle = twoPi * (minsFromMidnight / 1440.0)
            sumSin += sin(angle)
            sumCos += cos(angle)
        }
        val meanSin = sumSin / last14.size
        val meanCos = sumCos / last14.size
        val meanResultantLength = hypot(meanSin, meanCos).coerceIn(0.0, 1.0)

        val regularity = if (last14.size >= 3) {
            // Circular SD in minutes: sqrt(-2 * ln(R)) * (1440 / 2π)
            val circularSdRad = sqrt((-2.0 * ln(meanResultantLength.coerceAtLeast(1e-6))).coerceAtLeast(0.0))
            val circularSdMin = circularSdRad * (1440.0 / twoPi)
            (100.0 - circularSdMin * 0.85).roundToInt().coerceIn(15, 100)
        } else {
            85
        }

        val normalizedBedMin = if (meanResultantLength > 1e-6) {
            val meanAngle = atan2(meanSin, meanCos)
            (((meanAngle / twoPi * 1440.0).roundToInt() % 1440) + 1440) % 1440
        } else {
            23 * 60
        }
        val caffeineCutoffMin = ((normalizedBedMin - 8 * 60) % 1440 + 1440) % 1440

        return SleepSummary(
            latestNightScore = latestScore,
            avgDurationMin7d = avgDuration,
            avgEfficiencyPct = avgEff,
            avgDeepPct = avgDeepPct,
            avgRemPct = avgRemPct,
            sleepDebt14dHours = sleepDebtHours,
            bedtimeRegularityScore = regularity,
            nightsCount = sorted.size,
            optimalBedtimeHourMin = formatClockMin(normalizedBedMin),
            caffeineCutoffHourMin = formatClockMin(caffeineCutoffMin),
            activeJetLag = activeJetLag?.takeIf { it.active }
        )
    }

    private fun formatClockMin(minutesSinceMidnight: Int): String {
        val m = ((minutesSinceMidnight % 1440) + 1440) % 1440
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60)
    }
}
