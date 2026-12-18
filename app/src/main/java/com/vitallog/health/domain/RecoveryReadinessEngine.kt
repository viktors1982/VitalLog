package com.vitallog.health.domain

import com.vitallog.health.data.local.ExternalLoadEntity
import com.vitallog.health.data.local.FlightExposureEntity
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.ReadinessTier
import com.vitallog.health.data.model.VitalType
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PersonalBaselineSummary(
    val baselineLnRmssdMean: Float,
    val baselineLnRmssdSd: Float,
    val swcLowLnRmssd: Float,
    val swcHighLnRmssd: Float,
    val rolling7dLnRmssd: Float,
    val rolling7dCvPct: Float,
    val baselineRhrBpm: Float,
    val baselineTempC: Float,
    val baselineSpo2Pct: Float,
    val baselineSleepMin: Float,
    val baselineSampleDays: Int
)

data class SymptomWarningRadar(
    val warningActive: Boolean,
    val severityLevel: Int, // 0 = clear, 1 = watch, 2 = elevated alert
    val triggers: List<String>,
    val postFlightConfounderActive: Boolean = false,
    val postFlightConfounder: PostFlightConfounderStatus? = null,
    val confoundedByTravel: Boolean = false
)

data class ReadinessFactorScore(
    val key: String,
    val score0to100: Int,
    val weight: Float,
    val detailText: String
)

data class VitalReadinessReport(
    val readinessScore: Int,
    val vitalBatteryPct: Int = readinessScore,
    val tier: ReadinessTier,
    val latestRmssdMs: Float?,
    val latestLnRmssd: Float?,
    val hrvZScore: Float,
    val latestRhrBpm: Float?,
    val rhrDeltaBpm: Float,
    val latestSleepMin: Int?,
    val latestSpo2Pct: Float?,
    val latestTempC: Float?,
    val baseline: PersonalBaselineSummary,
    val symptomRadar: SymptomWarningRadar,
    val coupling: LoadRecoveryCouplingAnalysis,
    val factors: List<ReadinessFactorScore>,
    val hasEnoughData: Boolean,
    val flightSynergy: FlightSynergySummary = FlightSynergySummary()
)

/**
 * Transparent 60-Day Personal Baseline, Multi-Factor Vital Readiness (0-100),
 * and Illness / Symptom Early Warning Radar Engine.
 *
 * Uses Plews/Buchheit rolling ln(rMSSD) Smallest Worthwhile Change (±0.5 SD)
 * combined with RHR, Sleep, SpO2, Temperature, and VektorLog External Load (CTL/ATL/ACWR).
 * 100% deterministic and auditable on-device — zero cloud black boxes.
 */
object RecoveryReadinessEngine {

    private const val DAY_MS = 86_400_000L

    fun evaluate(
        hrvSessions: List<HrvSessionEntity>,
        vitals: List<VitalMeasurementEntity>,
        sleepLogs: List<SleepLogEntity>,
        externalLoadDays: List<ExternalLoadEntity>,
        targetSleepHours: Float = 7.75f,
        nowMs: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        flightExposures: List<FlightExposureEntity> = emptyList()
    ): VitalReadinessReport {
        val cutoff60d = nowMs - 60L * DAY_MS
        val cutoff7d = nowMs - 7L * DAY_MS

        val sortedHrv = hrvSessions.sortedByDescending { it.timestampMs }
        val hrv60 = sortedHrv.filter { it.timestampMs >= cutoff60d }
        val hrv7 = sortedHrv.filter { it.timestampMs >= cutoff7d }
        val latestHrv = sortedHrv.firstOrNull()

        val lnValues60 = hrv60.map { it.lnRmssd.toDouble() }
        val baseLnMean = if (lnValues60.isNotEmpty()) lnValues60.average() else 3.85 // ~47ms default
        val baseLnSd = if (lnValues60.size >= 3) {
            sqrt(lnValues60.sumOf { (it - baseLnMean).pow(2) } / (lnValues60.size - 1)).coerceIn(0.12, 0.85)
        } else {
            0.30
        }
        val swcHalf = 0.5 * baseLnSd

        val lnValues7 = hrv7.map { it.lnRmssd.toDouble() }
        val rolling7Ln = if (lnValues7.isNotEmpty()) lnValues7.average() else baseLnMean
        val rolling7Sd = if (lnValues7.size >= 3) {
            sqrt(lnValues7.sumOf { (it - rolling7Ln).pow(2) } / (lnValues7.size - 1))
        } else {
            0.0
        }
        val rolling7CvPct = if (rolling7Ln > 0.1) (rolling7Sd / rolling7Ln * 100.0).toFloat() else 0f

        val latestLn = latestHrv?.lnRmssd
        val hrvZ = if (latestLn != null) {
            ((latestLn - baseLnMean) / baseLnSd).toFloat().coerceIn(-3.5f, 3.5f)
        } else {
            0f
        }

        // Resting HR (prefer dedicated RESTING_HR vitals, fall back to morning HRV meanHrBpm when > 0)
        val rhrVitals = vitals.filter { it.type == VitalType.RESTING_HR && it.primaryValue > 0f }.sortedByDescending { it.timestampMs }
        val rhr60Values = rhrVitals.filter { it.timestampMs >= cutoff60d }.map { it.primaryValue.toDouble() }
            .ifEmpty { hrv60.filter { it.meanHrBpm > 0f }.map { it.meanHrBpm.toDouble() } }
        val baseRhr = if (rhr60Values.isNotEmpty()) rhr60Values.average().toFloat() else 58f
        val latestRhr = rhrVitals.firstOrNull()?.primaryValue
            ?: sortedHrv.firstOrNull { it.meanHrBpm > 0f }?.meanHrBpm
        val rhrDelta = if (latestRhr != null) latestRhr - baseRhr else 0f

        // Temperature
        val tempVitals = vitals.filter { it.type == VitalType.BODY_TEMP }.sortedByDescending { it.timestampMs }
        val temp60Values = tempVitals.filter { it.timestampMs >= cutoff60d }.map { it.primaryValue.toDouble() }
        val baseTemp = if (temp60Values.isNotEmpty()) temp60Values.average().toFloat() else 36.55f
        val latestTemp = tempVitals.firstOrNull()?.primaryValue
        val tempDelta = if (latestTemp != null) latestTemp - baseTemp else 0f

        // SpO2
        val spo2Vitals = vitals.filter { it.type == VitalType.SPO2 }.sortedByDescending { it.timestampMs }
        val spo260Values = spo2Vitals.filter { it.timestampMs >= cutoff60d }.map { it.primaryValue.toDouble() }
        val baseSpo2 = if (spo260Values.isNotEmpty()) spo260Values.average().toFloat() else 98.0f
        val latestSpo2 = spo2Vitals.firstOrNull()?.primaryValue

        // Sleep
        val safeTargetSleepHours = if (targetSleepHours.isFinite()) targetSleepHours.coerceIn(4f, 12f) else 7.75f
        val sortedSleep = sleepLogs.sortedByDescending { it.endTimeMs }
        val sleep60Values = sortedSleep.filter { it.endTimeMs >= cutoff60d }.map { it.totalSleepMin.toDouble() }
        val targetSleepMin = (safeTargetSleepHours * 60f).coerceIn(240f, 720f)
        val baseSleep = if (sleep60Values.isNotEmpty()) sleep60Values.average().toFloat() else targetSleepMin
        val latestSleep = sortedSleep.firstOrNull()

        val baseline = PersonalBaselineSummary(
            baselineLnRmssdMean = baseLnMean.toFloat(),
            baselineLnRmssdSd = baseLnSd.toFloat(),
            swcLowLnRmssd = (baseLnMean - swcHalf).toFloat(),
            swcHighLnRmssd = (baseLnMean + swcHalf).toFloat(),
            rolling7dLnRmssd = rolling7Ln.toFloat(),
            rolling7dCvPct = rolling7CvPct,
            baselineRhrBpm = baseRhr,
            baselineTempC = baseTemp,
            baselineSpo2Pct = baseSpo2,
            baselineSleepMin = baseSleep,
            baselineSampleDays = maxOf(hrv60.size, rhr60Values.size, sleep60Values.size)
        )

        // FlightLog Aviation Physiology Synergy (cosmic radiation, circadian shift & 48h cabin hypoxia confounder)
        val flightSynergy = FlightLogSynergyEngine.evaluate(flightExposures, nowMs = nowMs)
        val postFlightConfounder = flightSynergy.postFlightConfounder

        // Symptom / Illness Early Warning Radar (multi-marker deviation check)
        val triggers = mutableListOf<String>()
        if (latestLn != null && hrvZ <= -1.25f) triggers.add("HRV_SUPPRESSED")
        if (latestRhr != null && rhrDelta >= 4.5f) triggers.add("RHR_ELEVATED")
        if (latestTemp != null && (tempDelta >= 0.45f || latestTemp >= 37.5f)) triggers.add("TEMP_ELEVATED")
        if (latestSpo2 != null && (latestSpo2 < 94.5f || latestSpo2 <= baseSpo2 - 2.5f)) triggers.add("SPO2_DROP")
        if (rolling7CvPct >= 10.5f && hrv7.size >= 4) triggers.add("HRV_UNSTABLE_CV")

        val rawSeverity = when {
            triggers.size >= 2 || (latestTemp != null && latestTemp >= 38.0f) || (latestSpo2 != null && latestSpo2 < 92f) -> 2
            triggers.size == 1 -> 1
            else -> 0
        }
        val hasFeverOrCriticalHypoxia = ("TEMP_ELEVATED" in triggers) ||
            (latestTemp != null && latestTemp >= 37.5f) ||
            (latestSpo2 != null && latestSpo2 < 92f)
        val confoundedByTravel = postFlightConfounder.active && triggers.isNotEmpty() && !hasFeverOrCriticalHypoxia
        val severity = if (confoundedByTravel && rawSeverity == 2) 1 else rawSeverity

        val symptomRadar = SymptomWarningRadar(
            warningActive = severity > 0,
            severityLevel = severity,
            triggers = triggers,
            postFlightConfounderActive = postFlightConfounder.active,
            postFlightConfounder = if (postFlightConfounder.active) postFlightConfounder else null,
            confoundedByTravel = confoundedByTravel
        )

        // VektorLog External Load x Internal Recovery Coupling
        val coupling = VektorLogSynergyEngine.analyzeCoupling(
            externalLoadDays = externalLoadDays,
            hrvSessions = hrvSessions,
            hrvZScore = hrvZ,
            rhrDeltaBpm = rhrDelta,
            illnessWarningActive = severity >= 2,
            today = today,
            zoneId = zoneId
        )

        // Transparent weighted readiness scoring (only weights available signals!)
        val factors = mutableListOf<ReadinessFactorScore>()

        if (latestHrv != null) {
            // z = 0 -> 78 pts, z = +1.0 -> 93 pts, z = -1.0 -> 58 pts, z = -2.0 -> 35 pts
            val hrvPts = (78f + hrvZ * 18f - if (hrvZ < -0.8f) abs(hrvZ + 0.8f) * 8f else 0f)
                .roundToInt().coerceIn(10, 100)
            factors.add(
                ReadinessFactorScore(
                    key = "HRV",
                    score0to100 = hrvPts,
                    weight = 0.34f,
                    detailText = String.format(java.util.Locale.US, "rMSSD %.0f ms (z %+.2f)", latestHrv.rmssdMs, hrvZ)
                )
            )
        }

        if (latestRhr != null) {
            // Lower than baseline is favorable; +1 bpm costs ~4.5 pts
            val rhrPts = (82f - rhrDelta * 4.5f).roundToInt().coerceIn(15, 100)
            factors.add(
                ReadinessFactorScore(
                    key = "RHR",
                    score0to100 = rhrPts,
                    weight = 0.22f,
                    detailText = String.format(java.util.Locale.US, "%.0f bpm (%+.1f)", latestRhr, rhrDelta)
                )
            )
        }

        if (latestSleep != null) {
            val sleepScore = SleepAnalyticsEngine.scoreSingleNight(latestSleep, safeTargetSleepHours)
            factors.add(
                ReadinessFactorScore(
                    key = "SLEEP",
                    score0to100 = sleepScore,
                    weight = 0.24f,
                    detailText = String.format(java.util.Locale.US, "%.1f h", latestSleep.totalSleepMin / 60f)
                )
            )
        }

        if (externalLoadDays.isNotEmpty()) {
            val acwr = coupling.acwrRatio
            val loadPts = when {
                acwr <= 0.1f -> 75
                acwr < 0.50f -> 78
                acwr in 0.50f..0.80f -> 85
                acwr in 0.80f..1.25f -> 90
                acwr in 1.25f..1.45f -> 65
                else -> 40
            }
            factors.add(
                ReadinessFactorScore(
                    key = "LOAD",
                    score0to100 = loadPts,
                    weight = 0.12f,
                    detailText = String.format(java.util.Locale.US, "ACWR %.2f · TSB %+.0f", acwr, coupling.tsbForm)
                )
            )
        }

        if (latestSpo2 != null || latestTemp != null) {
            var physioPts = 94
            if (latestSpo2 != null && latestSpo2 < 96f) {
                physioPts -= ((96f - latestSpo2) * 10f).roundToInt()
            }
            if (latestTemp != null && tempDelta > 0.35f) {
                physioPts -= ((tempDelta - 0.35f) * 35f).roundToInt()
            }
            if (latestTemp != null && latestTemp >= 37.8f) {
                physioPts = minOf(physioPts, 40)
            }
            val desc = buildList {
                if (latestSpo2 != null) add(String.format(java.util.Locale.US, "SpO₂ %.0f%%", latestSpo2))
                if (latestTemp != null) add(String.format(java.util.Locale.US, "%.1f°C", latestTemp))
            }.joinToString(" · ")
            factors.add(
                ReadinessFactorScore(
                    key = "PHYSIO",
                    score0to100 = physioPts.coerceIn(10, 100),
                    weight = 0.08f,
                    detailText = desc
                )
            )
        }

        val hasEnoughData = factors.isNotEmpty()
        val rawScore = if (hasEnoughData) {
            val totalWeight = factors.sumOf { it.weight.toDouble() }.coerceAtLeast(1e-6)
            val weighted = factors.sumOf { it.score0to100 * it.weight.toDouble() } / totalWeight
            val penalty = when (severity) {
                2 -> 18.0
                1 -> 6.0
                else -> 0.0
            }
            (weighted - penalty).roundToInt().coerceIn(5, 100)
        } else {
            0
        }

        val tier = when {
            !hasEnoughData -> ReadinessTier.MODERATE
            rawScore >= 85 -> ReadinessTier.PEAK
            rawScore >= 70 -> ReadinessTier.OPTIMAL
            rawScore >= 55 -> ReadinessTier.MODERATE
            rawScore >= 40 -> ReadinessTier.STRAINED
            else -> ReadinessTier.RECOVERY_NEEDED
        }

        // Autonomic Vital Battery (0-100): daily energy reserve combining readiness, sleep debt,
        // VektorLog TSB form balance, and Baevsky autonomic stress index.
        val sleepDebtHours = SleepAnalyticsEngine.summarize(sleepLogs, safeTargetSleepHours, zoneId)?.sleepDebt14dHours ?: 0f
        val latestStressIdx = latestHrv?.baevskyStressIndex ?: 95f
        val vitalBattery = if (hasEnoughData) {
            val sleepPenalty = (sleepDebtHours * 2.5f).coerceIn(0f, 18f)
            val stressPenalty = ((latestStressIdx - 150f) / 15f).coerceIn(0f, 15f)
            val formAdjust = (coupling.tsbForm * 0.25f).coerceIn(-10f, 8f)
            (rawScore - sleepPenalty - stressPenalty + formAdjust).roundToInt().coerceIn(5, 100)
        } else {
            0
        }

        return VitalReadinessReport(
            readinessScore = rawScore,
            vitalBatteryPct = vitalBattery,
            tier = tier,
            latestRmssdMs = latestHrv?.rmssdMs,
            latestLnRmssd = latestLn,
            hrvZScore = hrvZ,
            latestRhrBpm = latestRhr,
            rhrDeltaBpm = rhrDelta,
            latestSleepMin = latestSleep?.totalSleepMin,
            latestSpo2Pct = latestSpo2,
            latestTempC = latestTemp,
            baseline = baseline,
            symptomRadar = symptomRadar,
            coupling = coupling,
            factors = factors,
            hasEnoughData = hasEnoughData,
            flightSynergy = flightSynergy
        )
    }
}
