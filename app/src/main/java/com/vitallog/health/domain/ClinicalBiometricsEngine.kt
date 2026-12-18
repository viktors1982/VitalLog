package com.vitallog.health.domain

import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.BiologicalSex
import com.vitallog.health.data.model.BloodPressureCategory
import com.vitallog.health.data.model.VitalType
import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow
import kotlin.math.roundToInt

data class BloodPressureSummary(
    val latestSystolic: Float,
    val latestDiastolic: Float,
    val latestMapMmHg: Float,
    val pulsePressureMmHg: Float,
    val ratePressureProduct: Int?,
    val category: BloodPressureCategory,
    val avg7dSystolic: Float,
    val avg7dDiastolic: Float,
    val morningAvgSystolic: Float?,
    val eveningAvgSystolic: Float?,
    val irregularPulseCount30d: Int,
    val readingCount: Int
)

data class WeightTrendPoint(
    val timestampMs: Long,
    val rawKg: Float,
    val ewmaKg: Float
)

data class BodyMetabolicSummary(
    val latestWeightKg: Float,
    val ewmaWeightKg: Float,
    val weeklyDeltaKg: Float,
    val bmi: Float,
    val bmiCategory: String,
    val bmrKcal: Int,
    val tdeeLightKcal: Int,
    val tdeeModerateKcal: Int,
    val trendPoints: List<WeightTrendPoint>
)

data class Spo2ClinicalSummary(
    val latestSpo2Pct: Float,
    val minSpo2Pct: Float,
    val avgSpo2Pct: Float,
    val desatBelow94Count: Int,
    val statusCode: String
)

data class CardioFitnessEstimate(
    val estimatedHrMaxBpm: Int,
    val vo2MaxMlKgMin: Float,
    val fitnessTier: String
)

data class HeartRateZone(
    val zone: Int,
    val label: String,
    val pctLow: Int,
    val pctHigh: Int,
    val minBpm: Int,
    val maxBpm: Int
)

/**
 * Clinical Biometrics & Cardiovascular Analytics Engine.
 * - ACC/AHA Blood Pressure Classification, MAP, Pulse Pressure, RPP, 7-day AM/PM averages
 * - Weight 7-day EWMA trend smoothing, BMI, Mifflin-St Jeor BMR & TDEE
 * - SpO2 Hypoxemia screening
 * - Thermometry fever/hypothermia classification
 * - Uth-Sorensen non-exercise VO2max estimator (Tanaka HRmax)
 */
object ClinicalBiometricsEngine {

    private const val DAY_MS = 86_400_000L

    fun classifyBloodPressure(systolicMmHg: Float, diastolicMmHg: Float): BloodPressureCategory = when {
        systolicMmHg >= 180f || diastolicMmHg >= 120f -> BloodPressureCategory.HYPERTENSIVE_CRISIS
        systolicMmHg >= 140f || diastolicMmHg >= 90f -> BloodPressureCategory.HYPERTENSION_STAGE_2
        systolicMmHg >= 130f || diastolicMmHg >= 80f -> BloodPressureCategory.HYPERTENSION_STAGE_1
        systolicMmHg >= 120f && diastolicMmHg < 80f -> BloodPressureCategory.ELEVATED
        systolicMmHg < 90f || diastolicMmHg < 60f -> BloodPressureCategory.HYPOTENSION
        else -> BloodPressureCategory.NORMAL
    }

    fun computeMeanArterialPressure(systolic: Float, diastolic: Float): Float =
        diastolic + (systolic - diastolic) / 3f

    fun summarizeBloodPressure(
        measurements: List<VitalMeasurementEntity>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BloodPressureSummary? {
        val bps = measurements
            .filter { it.type == VitalType.BLOOD_PRESSURE && it.secondaryValue != null }
            .sortedByDescending { it.timestampMs }
        if (bps.isEmpty()) return null

        val latest = bps.first()
        val sys = latest.primaryValue
        val dia = latest.secondaryValue!!
        val map = computeMeanArterialPressure(sys, dia)
        val pp = (sys - dia).coerceAtLeast(0f)
        val rpp = latest.tertiaryValue?.takeIf { it > 0f }?.let { (sys * it).roundToInt() }

        val last7 = bps.filter { it.timestampMs >= nowMs - 7L * DAY_MS }.ifEmpty { bps.take(7) }
        val avg7Sys = last7.map { it.primaryValue.toDouble() }.average().toFloat()
        val avg7Dia = last7.map { (it.secondaryValue ?: 0f).toDouble() }.average().toFloat()

        val last30 = bps.filter { it.timestampMs >= nowMs - 30L * DAY_MS }
        val morning = last30.filter {
            val hour = Instant.ofEpochMilli(it.timestampMs).atZone(zoneId).hour
            hour in 4..11
        }
        val evening = last30.filter {
            val hour = Instant.ofEpochMilli(it.timestampMs).atZone(zoneId).hour
            hour in 17..23
        }
        val irregular30 = last30.count { it.flagIrregular }

        return BloodPressureSummary(
            latestSystolic = sys,
            latestDiastolic = dia,
            latestMapMmHg = map,
            pulsePressureMmHg = pp,
            ratePressureProduct = rpp,
            category = classifyBloodPressure(sys, dia),
            avg7dSystolic = avg7Sys,
            avg7dDiastolic = avg7Dia,
            morningAvgSystolic = if (morning.isNotEmpty()) morning.map { it.primaryValue.toDouble() }.average().toFloat() else null,
            eveningAvgSystolic = if (evening.isNotEmpty()) evening.map { it.primaryValue.toDouble() }.average().toFloat() else null,
            irregularPulseCount30d = irregular30,
            readingCount = bps.size
        )
    }

    /**
     * Computes 7-day Exponentially Weighted Moving Average (alpha = 0.25) for weight
     * to filter daily hydration noise, plus BMI & Mifflin-St Jeor BMR/TDEE.
     */
    fun summarizeBodyMetrics(
        measurements: List<VitalMeasurementEntity>,
        heightCm: Float,
        ageYears: Int,
        sex: BiologicalSex
    ): BodyMetabolicSummary? {
        val weights = measurements
            .filter { it.type == VitalType.WEIGHT && it.primaryValue > 10f }
            .sortedBy { it.timestampMs }
        if (weights.isEmpty()) return null

        val alpha = 0.25f
        var ewma = weights.first().primaryValue
        val points = mutableListOf<WeightTrendPoint>()
        for (w in weights) {
            ewma = alpha * w.primaryValue + (1f - alpha) * ewma
            points.add(WeightTrendPoint(w.timestampMs, w.primaryValue, ewma))
        }

        val latest = points.last()
        val weekAgoCutoff = latest.timestampMs - 7L * DAY_MS
        val refPoint = points.lastOrNull { it.timestampMs <= weekAgoCutoff } ?: points.first()
        val daysSpan = ((latest.timestampMs - refPoint.timestampMs).toDouble() / DAY_MS.toDouble()).coerceAtLeast(1.0)
        val weeklyDelta = if (points.size >= 2) {
            ((latest.ewmaKg - refPoint.ewmaKg) / daysSpan * 7.0).toFloat()
        } else {
            0f
        }

        val safeHeightCm = (if (heightCm.isFinite()) heightCm else 175f).coerceIn(90f, 240f)
        val hMeters = safeHeightCm / 100f
        val bmi = latest.rawKg / (hMeters * hMeters)
        val bmiCat = when {
            bmi < 18.5f -> "UNDERWEIGHT"
            bmi < 25.0f -> "NORMAL"
            bmi < 30.0f -> "OVERWEIGHT"
            else -> "OBESE"
        }

        // Mifflin-St Jeor BMR
        val sexOffset = when (sex) {
            BiologicalSex.MALE -> 5.0
            BiologicalSex.FEMALE -> -161.0
            BiologicalSex.UNSPECIFIED -> -78.0
        }
        val bmr = (10.0 * latest.rawKg + 6.25 * safeHeightCm - 5.0 * ageYears.coerceIn(10, 120) + sexOffset)
            .roundToInt().coerceAtLeast(800)

        return BodyMetabolicSummary(
            latestWeightKg = latest.rawKg,
            ewmaWeightKg = latest.ewmaKg,
            weeklyDeltaKg = weeklyDelta,
            bmi = bmi,
            bmiCategory = bmiCat,
            bmrKcal = bmr,
            tdeeLightKcal = (bmr * 1.375).roundToInt(),
            tdeeModerateKcal = (bmr * 1.55).roundToInt(),
            trendPoints = points
        )
    }

    fun summarizeSpo2(measurements: List<VitalMeasurementEntity>): Spo2ClinicalSummary? {
        val list = measurements
            .filter { it.type == VitalType.SPO2 && it.primaryValue in 50f..100f }
            .sortedByDescending { it.timestampMs }
        if (list.isEmpty()) return null
        val latest = list.first().primaryValue
        val minVal = list.minOf { it.primaryValue }
        val avgVal = list.map { it.primaryValue.toDouble() }.average().toFloat()
        val desat = list.count { it.primaryValue < 94f }
        val status = when {
            latest >= 95f -> "NORMAL"
            latest >= 90f -> "MILD_HYPOXEMIA"
            else -> "CRITICAL_LOW"
        }
        return Spo2ClinicalSummary(
            latestSpo2Pct = latest,
            minSpo2Pct = minVal,
            avgSpo2Pct = avgVal,
            desatBelow94Count = desat,
            statusCode = status
        )
    }

    fun classifyTemperatureC(tempC: Float): String = when {
        tempC < 35.5f -> "HYPOTHERMIA"
        tempC < 37.3f -> "NORMAL"
        tempC < 38.0f -> "LOW_GRADE"
        tempC < 39.5f -> "FEVER"
        else -> "HIGH_FEVER"
    }

    /**
     * Uth-Sorensen non-exercise VO2max estimation using Tanaka HRmax = 208 - 0.7 * age.
     */
    fun estimateCardioFitness(ageYears: Int, restingHrBpm: Float): CardioFitnessEstimate {
        val clampedAge = ageYears.coerceIn(15, 95)
        val hrMax = (208.0 - 0.7 * clampedAge).roundToInt()
        val safeRhr = if (restingHrBpm.isFinite()) restingHrBpm else 60f
        val rhr = safeRhr.coerceIn(32f, 115f)
        val vo2 = (15.3 * (hrMax.toDouble() / rhr.toDouble())).toFloat().coerceIn(20f, 88f)
        val tier = when {
            vo2 >= 56f -> "SUPERIOR"
            vo2 >= 47f -> "EXCELLENT"
            vo2 >= 40f -> "GOOD"
            vo2 >= 33f -> "FAIR"
            else -> "BELOW_AVG"
        }
        return CardioFitnessEstimate(
            estimatedHrMaxBpm = hrMax,
            vo2MaxMlKgMin = vo2,
            fitnessTier = tier
        )
    }

    /**
     * Personalized Karvonen Heart Rate Reserve (HRR) 5-Zone Training Calculator
     * using Tanaka HRmax = 208 - 0.7 * age and personal Resting Heart Rate.
     */
    fun computeKarvonenZones(ageYears: Int, restingHrBpm: Float): List<HeartRateZone> {
        val clampedAge = ageYears.coerceIn(15, 95)
        val hrMax = (208.0 - 0.7 * clampedAge).roundToInt()
        val safeRhr = if (restingHrBpm.isFinite()) restingHrBpm else 60f
        val rhr = safeRhr.coerceIn(35f, (hrMax - 20).coerceAtLeast(45).toFloat()).toDouble()
        val hrr = (hrMax - rhr).coerceAtLeast(20.0)
        val specs = listOf(
            Triple(1, "Z1 Recovery", 50 to 60),
            Triple(2, "Z2 Aerobic Base", 60 to 70),
            Triple(3, "Z3 Tempo", 70 to 80),
            Triple(4, "Z4 Lactate Threshold", 80 to 90),
            Triple(5, "Z5 VO2max Peak", 90 to 100)
        )
        return specs.map { (zone, label, pct) ->
            val lo = (rhr + hrr * (pct.first / 100.0)).roundToInt()
            val hi = (rhr + hrr * (pct.second / 100.0)).roundToInt().coerceAtLeast(lo + 1)
            HeartRateZone(
                zone = zone,
                label = label,
                pctLow = pct.first,
                pctHigh = pct.second,
                minBpm = lo,
                maxBpm = hi
            )
        }
    }
}
