package com.vitallog.health.domain

import com.vitallog.health.data.local.LabResultEntity
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.BiologicalSex
import com.vitallog.health.data.model.BloodPressureCategory
import com.vitallog.health.data.model.LabFlag
import com.vitallog.health.data.model.VitalType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ClinicalBiometricsSleepLabTest {

    @Test
    fun `ACC-AHA blood pressure classification, MAP, pulse pressure, and AM-PM averages`() {
        assertEquals(BloodPressureCategory.HYPOTENSION, ClinicalBiometricsEngine.classifyBloodPressure(85f, 55f))
        assertEquals(BloodPressureCategory.NORMAL, ClinicalBiometricsEngine.classifyBloodPressure(116f, 74f))
        assertEquals(BloodPressureCategory.ELEVATED, ClinicalBiometricsEngine.classifyBloodPressure(125f, 76f))
        assertEquals(BloodPressureCategory.HYPERTENSION_STAGE_1, ClinicalBiometricsEngine.classifyBloodPressure(134f, 82f))
        assertEquals(BloodPressureCategory.HYPERTENSION_STAGE_2, ClinicalBiometricsEngine.classifyBloodPressure(148f, 94f))
        assertEquals(BloodPressureCategory.HYPERTENSIVE_CRISIS, ClinicalBiometricsEngine.classifyBloodPressure(185f, 110f))

        assertEquals(93.33f, ClinicalBiometricsEngine.computeMeanArterialPressure(120f, 80f), 0.1f)

        val day = LocalDate.of(2026, 6, 15)
        val amMs = day.atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val pmMs = day.atTime(20, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val readings = listOf(
            VitalMeasurementEntity(timestampMs = amMs, type = VitalType.BLOOD_PRESSURE, primaryValue = 120f, secondaryValue = 78f, tertiaryValue = 60f, unit = "mmHg"),
            VitalMeasurementEntity(timestampMs = pmMs, type = VitalType.BLOOD_PRESSURE, primaryValue = 132f, secondaryValue = 84f, tertiaryValue = 66f, unit = "mmHg", flagIrregular = true)
        )
        val summary = ClinicalBiometricsEngine.summarizeBloodPressure(readings, nowMs = pmMs + 60_000L, zoneId = ZoneOffset.UTC)
        assertNotNull(summary)
        assertEquals(132f, summary!!.latestSystolic, 0.01f)
        assertEquals(126f, summary.avg7dSystolic, 0.01f)
        assertEquals(120f, summary.morningAvgSystolic!!, 0.01f)
        assertEquals(132f, summary.eveningAvgSystolic!!, 0.01f)
        assertEquals(1, summary.irregularPulseCount30d)
        assertEquals(48f, summary.pulsePressureMmHg, 0.01f)
        assertEquals(8712, summary.ratePressureProduct)
    }

    @Test
    fun `body metrics 7d EWMA smooths weight noise and computes BMI and Mifflin-St Jeor BMR`() {
        val dayMs = 86_400_000L
        val base = 1_750_000_000_000L
        val weights = listOf(80.0f, 80.5f, 79.8f, 79.4f, 79.6f, 79.0f, 78.6f, 78.4f).mapIndexed { i, kg ->
            VitalMeasurementEntity(timestampMs = base + i * dayMs, type = VitalType.WEIGHT, primaryValue = kg, unit = "kg")
        }
        val body = ClinicalBiometricsEngine.summarizeBodyMetrics(weights, heightCm = 180f, ageYears = 34, sex = BiologicalSex.MALE)
        assertNotNull(body)
        assertEquals(78.4f, body!!.latestWeightKg, 0.01f)
        assertTrue("EWMA should lag slightly above raw downward trend: ewma=${body.ewmaWeightKg}", body.ewmaWeightKg > 78.4f)
        assertTrue("Weekly delta should be negative: ${body.weeklyDeltaKg}", body.weeklyDeltaKg < 0f)
        assertEquals(24.2f, body.bmi, 0.1f)
        assertEquals("NORMAL", body.bmiCategory)
        // BMR = 10*78.4 + 6.25*180 - 5*34 + 5 = 784 + 1125 - 170 + 5 = 1744 kcal
        assertEquals(1744, body.bmrKcal)
    }

    @Test
    fun `SpO2, temperature classification, and VO2max estimation work across edge bands`() {
        assertEquals("HYPOTHERMIA", ClinicalBiometricsEngine.classifyTemperatureC(35.1f))
        assertEquals("NORMAL", ClinicalBiometricsEngine.classifyTemperatureC(36.6f))
        assertEquals("LOW_GRADE", ClinicalBiometricsEngine.classifyTemperatureC(37.6f))
        assertEquals("FEVER", ClinicalBiometricsEngine.classifyTemperatureC(38.4f))
        assertEquals("HIGH_FEVER", ClinicalBiometricsEngine.classifyTemperatureC(39.8f))

        val fit = ClinicalBiometricsEngine.estimateCardioFitness(ageYears = 30, restingHrBpm = 50f)
        // Tanaka HRmax = 208 - 21 = 187; VO2 = 15.3 * 187 / 50 = 57.2 -> SUPERIOR
        assertEquals(187, fit.estimatedHrMaxBpm)
        assertEquals(57.2f, fit.vo2MaxMlKgMin, 0.2f)
        assertEquals("SUPERIOR", fit.fitnessTier)

        assertNull(ClinicalBiometricsEngine.summarizeSpo2(emptyList()))
    }

    @Test
    fun `sleep analytics evaluates stages, efficiency, sleep debt, and bedtime regularity`() {
        val base = LocalDate.of(2026, 6, 10)
        val nights = (0..6).map { i ->
            val start = base.plusDays(i.toLong()).atTime(23, if (i % 2 == 0) 0 else 15).toInstant(ZoneOffset.UTC).toEpochMilli()
            val totalMin = 420 // 7.0 h vs 8.0 h target -> 1h debt per night -> 7h total debt
            val end = start + (totalMin + 20) * 60_000L
            SleepLogEntity(
                startTimeMs = start,
                endTimeMs = end,
                totalSleepMin = totalMin,
                deepMin = 90,
                remMin = 95,
                lightMin = 235,
                awakeMin = 20
            )
        }
        val summary = SleepAnalyticsEngine.summarize(nights, targetHours = 8.0f, zoneId = ZoneOffset.UTC)
        assertNotNull(summary)
        assertEquals(420, summary!!.avgDurationMin7d)
        assertEquals(7.0f, summary.sleepDebt14dHours, 0.1f)
        assertTrue("Consistent bedtime should score >= 85, got ${summary.bedtimeRegularityScore}", summary.bedtimeRegularityScore >= 85)
        assertTrue(summary.latestNightScore in 70..95)
    }

    @Test
    fun `lab biomarker engine flags sex-specific ranges, critical values, and computes deltas`() {
        val now = 1_750_000_000_000L
        val labs = listOf(
            LabResultEntity(id = 1, testedAtMs = now - 86_400_000L * 90, biomarkerCode = "HEMOGLOBIN", displayName = "Hemoglobin", value = 128f, unit = "g/L"),
            LabResultEntity(id = 2, testedAtMs = now, biomarkerCode = "HEMOGLOBIN", displayName = "Hemoglobin", value = 132f, unit = "g/L"),
            LabResultEntity(id = 3, testedAtMs = now, biomarkerCode = "VIT_D", displayName = "Vitamin D", value = 10f, unit = "ng/mL")
        )

        // For MALE (ref 135..175), 132 g/L is LOW; for FEMALE (ref 120..155), 132 g/L is OPTIMAL!
        val maleEval = LabBiomarkerEngine.evaluateAll(labs, BiologicalSex.MALE)
        val maleHbLatest = maleEval.first { it.entity.id == 2L }
        assertEquals(LabFlag.LOW, maleHbLatest.flag)
        assertEquals(4.0f, maleHbLatest.deltaFromPrevious!!, 0.01f)

        val femaleEval = LabBiomarkerEngine.evaluateAll(labs, BiologicalSex.FEMALE)
        val femaleHbLatest = femaleEval.first { it.entity.id == 2L }
        assertEquals(LabFlag.OPTIMAL, femaleHbLatest.flag)

        val vitD = maleEval.first { it.entity.id == 3L }
        assertEquals(LabFlag.CRITICAL_LOW, vitD.flag)
    }

    @Test
    fun `Karvonen HR zones, DFA-alpha1 zones, circadian window, Vital Battery, and derived lab ratios handle normal and edge cases`() {
        // 1. DFA-alpha1 physiological zones + NaN guard
        assertEquals(DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2, HrvAnalysisEngine.classifyDfaAlpha1Zone(0.92f))
        assertEquals(DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2, HrvAnalysisEngine.classifyDfaAlpha1Zone(0.75f))
        assertEquals(DfaAlpha1Zone.AEROBIC_THRESHOLD_VT1, HrvAnalysisEngine.classifyDfaAlpha1Zone(0.62f))
        assertEquals(DfaAlpha1Zone.AEROBIC_THRESHOLD_VT1, HrvAnalysisEngine.classifyDfaAlpha1Zone(0.50f))
        assertEquals(DfaAlpha1Zone.ANAEROBIC_OR_FATIGUE, HrvAnalysisEngine.classifyDfaAlpha1Zone(0.41f))
        assertEquals(DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2, HrvAnalysisEngine.classifyDfaAlpha1Zone(Float.NaN))

        // 2. Karvonen 5-zone HRR: age 30 -> Tanaka HRmax = 187, RHR = 57 -> HRR = 130
        // Z1 (50-60%): 122..135, Z5 (90-100%): 174..187
        val zones = ClinicalBiometricsEngine.computeKarvonenZones(ageYears = 30, restingHrBpm = 57f)
        assertEquals(5, zones.size)
        assertEquals(122, zones[0].minBpm)
        assertEquals(135, zones[0].maxBpm)
        assertEquals(174, zones[4].minBpm)
        assertEquals(187, zones[4].maxBpm)
        for (i in 0 until zones.lastIndex) {
            assertTrue(zones[i].minBpm < zones[i].maxBpm)
            assertTrue(zones[i].maxBpm <= zones[i + 1].minBpm + 1)
        }
        // Extreme RHR clamping never yields inverted or NaN bounds
        val extremeZones = ClinicalBiometricsEngine.computeKarvonenZones(ageYears = 90, restingHrBpm = 220f)
        assertEquals(5, extremeZones.size)
        assertTrue(extremeZones.all { it.maxBpm > it.minBpm })

        // 3. Circadian optimal bedtime & caffeine cutoff across midnight wrap-around
        val lateNightStart = LocalDate.of(2026, 6, 15).atTime(0, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val lateNight = SleepLogEntity(
            startTimeMs = lateNightStart,
            endTimeMs = lateNightStart + 450 * 60_000L,
            totalSleepMin = 435,
            deepMin = 90,
            remMin = 95,
            lightMin = 250,
            awakeMin = 15
        )
        val lateSummary = SleepAnalyticsEngine.summarize(listOf(lateNight), targetHours = 7.5f, zoneId = ZoneOffset.UTC)!!
        assertEquals("00:30", lateSummary.optimalBedtimeHourMin)
        assertEquals("16:30", lateSummary.caffeineCutoffHourMin)

        // 4. Derived Cardiometabolic Ratios (HOMA-IR, TG/HDL, Non-HDL, TC/HDL, AST/ALT) + zero-guard
        val now = 1_750_000_000_000L
        val panelLabs = listOf(
            LabResultEntity(id = 1, testedAtMs = now, biomarkerCode = "GLUCOSE_FAST", displayName = "Glucose", value = 5.0f, unit = "mmol/L"),
            LabResultEntity(id = 2, testedAtMs = now, biomarkerCode = "INSULIN_FAST", displayName = "Insulin", value = 14.0f, unit = "mIU/L"), // HOMA-IR = 70/22.5 = 3.11 -> HIGH
            LabResultEntity(id = 3, testedAtMs = now, biomarkerCode = "CHOL_TOTAL", displayName = "Total Chol", value = 5.4f, unit = "mmol/L"),
            LabResultEntity(id = 4, testedAtMs = now, biomarkerCode = "HDL", displayName = "HDL", value = 1.2f, unit = "mmol/L"), // Non-HDL = 4.2 HIGH, TC/HDL = 4.5 BORDERLINE
            LabResultEntity(id = 5, testedAtMs = now, biomarkerCode = "TRIGLYCERIDES", displayName = "TG", value = 0.9f, unit = "mmol/L"), // TG/HDL = 0.75 OPTIMAL
            LabResultEntity(id = 6, testedAtMs = now, biomarkerCode = "AST", displayName = "AST", value = 24f, unit = "U/L"),
            LabResultEntity(id = 7, testedAtMs = now, biomarkerCode = "ALT", displayName = "ALT", value = 22f, unit = "U/L") // AST/ALT = 1.09 OPTIMAL
        )
        val ratios = LabBiomarkerEngine.computeDerivedRatios(panelLabs).associateBy { it.code }
        assertEquals(5, ratios.size)
        assertEquals(3.11f, ratios["HOMA_IR"]!!.value, 0.05f)
        assertEquals(LabFlag.HIGH, ratios["HOMA_IR"]!!.flag)
        assertEquals(0.75f, ratios["TG_HDL"]!!.value, 0.02f)
        assertEquals(LabFlag.OPTIMAL, ratios["TG_HDL"]!!.flag)
        assertEquals(4.2f, ratios["NON_HDL"]!!.value, 0.05f)
        assertEquals(LabFlag.HIGH, ratios["NON_HDL"]!!.flag)
        assertEquals(4.5f, ratios["TC_HDL"]!!.value, 0.05f)
        assertEquals(LabFlag.BORDERLINE, ratios["TC_HDL"]!!.flag)
        assertEquals(1.09f, ratios["AST_ALT"]!!.value, 0.05f)
        assertEquals(LabFlag.OPTIMAL, ratios["AST_ALT"]!!.flag)

        // Zero HDL / ALT must not divide by zero or emit NaN/Infinity
        val zeroDenomLabs = listOf(
            LabResultEntity(id = 10, testedAtMs = now, biomarkerCode = "HDL", displayName = "HDL", value = 0f, unit = "mmol/L"),
            LabResultEntity(id = 11, testedAtMs = now, biomarkerCode = "TRIGLYCERIDES", displayName = "TG", value = 1.5f, unit = "mmol/L"),
            LabResultEntity(id = 12, testedAtMs = now, biomarkerCode = "ALT", displayName = "ALT", value = 0f, unit = "U/L"),
            LabResultEntity(id = 13, testedAtMs = now, biomarkerCode = "AST", displayName = "AST", value = 20f, unit = "U/L")
        )
        assertTrue(LabBiomarkerEngine.computeDerivedRatios(zeroDenomLabs).isEmpty())

        // 5. Vital Battery drops under high Baevsky Stress Index + sleep debt
        val calmSession = com.vitallog.health.data.local.HrvSessionEntity(
            timestampMs = now, durationSec = 60, meanHrBpm = 54f, minHrBpm = 49f, maxHrBpm = 60f,
            rmssdMs = 68f, lnRmssd = 4.22f, sdnnMs = 82f, pnn50Pct = 42f, sd1Ms = 48f, sd2Ms = 104f,
            baevskyStressIndex = 80f, dfaAlpha1 = 1.0f, lfPowerMs2 = 700f, hfPowerMs2 = 1200f,
            lfHfRatio = 0.58f, respirationRateBpm = 12f, artifactPct = 0f, sampleCount = 56
        )
        val stressedSession = calmSession.copy(rmssdMs = 32f, lnRmssd = 3.47f, baevskyStressIndex = 340f)
        val freshReport = RecoveryReadinessEngine.evaluate(listOf(calmSession), emptyList(), listOf(lateNight), emptyList(), nowMs = now)
        val taxedReport = RecoveryReadinessEngine.evaluate(
            listOf(stressedSession),
            emptyList(),
            List(5) { lateNight.copy(totalSleepMin = 300) },
            emptyList(),
            nowMs = now
        )
        assertTrue(freshReport.vitalBatteryPct in 5..100)
        assertTrue(taxedReport.vitalBatteryPct in 5..100)
        assertTrue("Fresh battery (${freshReport.vitalBatteryPct}) should exceed taxed battery (${taxedReport.vitalBatteryPct})",
            freshReport.vitalBatteryPct > taxedReport.vitalBatteryPct + 15)
    }

    @Test
    fun `regression - derived lab ratios pick LATEST reading across longitudinal history and near-zero lower-is-better markers are OPTIMAL`() {
        val older = 1_700_000_000_000L
        val newer = 1_750_000_000_000L
        // Historical panel (high HOMA-IR = 4.84) followed by improved recent panel (optimal HOMA-IR = 1.07)
        val longitudinalLabs = listOf(
            LabResultEntity(id = 1, testedAtMs = older, biomarkerCode = "GLUCOSE_FAST", displayName = "Glucose", value = 6.8f, unit = "mmol/L"),
            LabResultEntity(id = 2, testedAtMs = older, biomarkerCode = "INSULIN_FAST", displayName = "Insulin", value = 16.0f, unit = "mIU/L"),
            LabResultEntity(id = 3, testedAtMs = newer, biomarkerCode = "GLUCOSE_FAST", displayName = "Glucose", value = 4.8f, unit = "mmol/L"),
            LabResultEntity(id = 4, testedAtMs = newer, biomarkerCode = "INSULIN_FAST", displayName = "Insulin", value = 5.0f, unit = "mIU/L"),
            LabResultEntity(id = 5, testedAtMs = older, biomarkerCode = "CHOL_TOTAL", displayName = "Total Chol", value = 6.5f, unit = "mmol/L"),
            LabResultEntity(id = 6, testedAtMs = older, biomarkerCode = "HDL", displayName = "HDL", value = 1.0f, unit = "mmol/L"),
            LabResultEntity(id = 7, testedAtMs = newer, biomarkerCode = "CHOL_TOTAL", displayName = "Total Chol", value = 4.4f, unit = "mmol/L"),
            LabResultEntity(id = 8, testedAtMs = newer, biomarkerCode = "HDL", displayName = "HDL", value = 1.6f, unit = "mmol/L")
        )
        val ratios = LabBiomarkerEngine.computeDerivedRatios(longitudinalLabs).associateBy { it.code }
        val homa = ratios["HOMA_IR"]!!
        assertEquals("Must use latest Glucose (4.8) & Insulin (5.0), not oldest", 1.07f, homa.value, 0.05f)
        assertEquals(LabFlag.OPTIMAL, homa.flag)
        val nonHdl = ratios["NON_HDL"]!!
        assertEquals("Must use latest TC (4.4) - HDL (1.6) = 2.8", 2.8f, nonHdl.value, 0.05f)
        assertEquals(LabFlag.OPTIMAL, nonHdl.flag)

        // Lower-is-better biomarkers (refLow == 0f): near-zero values MUST be OPTIMAL, not BORDERLINE
        assertEquals(LabFlag.OPTIMAL, LabBiomarkerEngine.evaluateFlag(value = 0.05f, low = 0.0f, high = 1.0f, criticalHigh = 10.0f))
        assertEquals(LabFlag.OPTIMAL, LabBiomarkerEngine.evaluateFlag(value = 0.15f, low = 0.0f, high = 3.0f, criticalHigh = 4.9f))
        assertEquals(LabFlag.BORDERLINE, LabBiomarkerEngine.evaluateFlag(value = 0.95f, low = 0.0f, high = 1.0f, criticalHigh = 10.0f))
    }

    @Test
    fun `regression - circular sleep analytics handles shift-worker noon wrap-around and midnight wrap-around`() {
        val day = LocalDate.of(2026, 6, 15)
        // Shift worker sleeping around noon: 11:30, 12:00, 12:30 -> mean 12:00, caffeine cutoff 04:00, high regularity
        val shiftNights = listOf(11 to 30, 12 to 0, 12 to 30).mapIndexed { idx, (h, m) ->
            val start = day.plusDays(idx.toLong()).atTime(h, m).toInstant(ZoneOffset.UTC).toEpochMilli()
            SleepLogEntity(startTimeMs = start, endTimeMs = start + 450 * 60_000L, totalSleepMin = 435, deepMin = 90, remMin = 95, lightMin = 250, awakeMin = 15)
        }
        val shiftSummary = SleepAnalyticsEngine.summarize(shiftNights, targetHours = 7.5f, zoneId = ZoneOffset.UTC)!!
        assertEquals("12:00", shiftSummary.optimalBedtimeHourMin)
        assertEquals("04:00", shiftSummary.caffeineCutoffHourMin)
        assertTrue("Shift worker within ±30min should have high regularity (>=70), got ${shiftSummary.bedtimeRegularityScore}",
            shiftSummary.bedtimeRegularityScore >= 70)

        // Midnight wrap-around: 23:30, 00:00, 00:30 -> mean 00:00, caffeine cutoff 16:00
        val midnightNights = listOf(
            day.atTime(23, 30),
            day.plusDays(1).atTime(0, 0),
            day.plusDays(2).atTime(0, 30)
        ).map { ldt ->
            val start = ldt.toInstant(ZoneOffset.UTC).toEpochMilli()
            SleepLogEntity(startTimeMs = start, endTimeMs = start + 450 * 60_000L, totalSleepMin = 435, deepMin = 90, remMin = 95, lightMin = 250, awakeMin = 15)
        }
        val midSummary = SleepAnalyticsEngine.summarize(midnightNights, targetHours = 7.5f, zoneId = ZoneOffset.UTC)!!
        assertEquals("00:00", midSummary.optimalBedtimeHourMin)
        assertEquals("16:00", midSummary.caffeineCutoffHourMin)
        assertTrue(midSummary.bedtimeRegularityScore >= 70)
    }

    @Test
    fun `regression - ACWR taper zone 0_1 to 0_50 scores healthy, NaN inputs never crash, and flat RR DFA-alpha1 stays neutral`() {
        val today = LocalDate.of(2026, 6, 15)
        val taperLoad = listOf(
            com.vitallog.health.data.local.ExternalLoadEntity(
                dateIso = today.toString(),
                dailyLoad = 15f,
                ctlFitness = 40f,
                atlFatigue = 14f, // ACWR = 0.35 (light taper week)
                tsbForm = 26f,
                acwrRatio = 0.35f,
                updatedAtMs = 1000L
            )
        )
        val taperReport = RecoveryReadinessEngine.evaluate(
            hrvSessions = emptyList(),
            vitals = emptyList(),
            sleepLogs = emptyList(),
            externalLoadDays = taperLoad,
            today = today,
            zoneId = ZoneOffset.UTC
        )
        val loadFactor = taperReport.factors.first { it.key == "LOAD" }
        assertTrue("Light taper ACWR 0.35 must score >= 70 (not 40 overtraining), got ${loadFactor.score0to100}",
            loadFactor.score0to100 >= 70)

        // NaN inputs must never throw IllegalArgumentException in roundToInt()
        val nanZones = ClinicalBiometricsEngine.computeKarvonenZones(ageYears = 30, restingHrBpm = Float.NaN)
        assertEquals(5, nanZones.size)
        assertTrue(nanZones.all { it.maxBpm > it.minBpm })
        val nanCardio = ClinicalBiometricsEngine.estimateCardioFitness(ageYears = 30, restingHrBpm = Float.NaN)
        assertTrue(nanCardio.vo2MaxMlKgMin.isFinite())
        val nanBody = ClinicalBiometricsEngine.summarizeBodyMetrics(
            listOf(VitalMeasurementEntity(timestampMs = 1000L, type = VitalType.WEIGHT, primaryValue = 75f, unit = "kg")),
            heightCm = Float.NaN,
            ageYears = 30,
            sex = BiologicalSex.MALE
        )
        assertNotNull(nanBody)
        assertTrue(nanBody!!.bmi.isFinite())
        assertTrue(nanBody.bmrKcal >= 800)
        val nanCoherence = HrvAnalysisEngine.computeBreathingCoherence(List(40) { 900.0 + (it % 4) * 15.0 }, Float.NaN)
        assertTrue(nanCoherence in 0..100)

        // Zero-variance constant RR series must return neutral DFA-alpha1 (1.0f), not 0.1f anaerobic fatigue
        val flatDfa = HrvAnalysisEngine.computeDfaAlpha1(List(50) { 1000.0 })
        assertEquals(1.0f, flatDfa, 0.01f)
        assertEquals(DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2, HrvAnalysisEngine.classifyDfaAlpha1Zone(flatDfa))
    }

    @Test
    fun `regression - FormatUtils parseLocaleFloat handles Latvian comma decimals and physician export omits paused-only med header`() {
        assertEquals(36.6f, com.vitallog.health.util.FormatUtils.parseLocaleFloat("36,6")!!, 0.001f)
        assertEquals(75.5f, com.vitallog.health.util.FormatUtils.parseLocaleFloat(" 75,5 ")!!, 0.001f)
        assertEquals(7.75f, com.vitallog.health.util.FormatUtils.parseLocaleFloat("7.75")!!, 0.001f)
        assertNull(com.vitallog.health.util.FormatUtils.parseLocaleFloat("NaN"))
        assertNull(com.vitallog.health.util.FormatUtils.parseLocaleFloat("Infinity"))
        assertNull(com.vitallog.health.util.FormatUtils.parseLocaleFloat(""))

        // De Ritis (AST/ALT) boundary aligns with 0.8..1.2 optimal note
        val now = 1_750_000_000_000L
        val borderlineDeRitis = LabBiomarkerEngine.computeDerivedRatios(
            listOf(
                LabResultEntity(id = 1, testedAtMs = now, biomarkerCode = "AST", displayName = "AST", value = 15f, unit = "U/L"),
                LabResultEntity(id = 2, testedAtMs = now, biomarkerCode = "ALT", displayName = "ALT", value = 20f, unit = "U/L") // 0.75 -> BORDERLINE
            )
        ).first { it.code == "AST_ALT" }
        assertEquals(LabFlag.BORDERLINE, borderlineDeRitis.flag)

        // Physician Markdown report omits Active Medications heading when all meds are paused
        val pausedMed = com.vitallog.health.data.local.MedicationEntity(
            name = "Old Med", dosage = "10 mg", scheduleText = "Morning", active = false, createdAtMs = now
        )
        val readiness = RecoveryReadinessEngine.evaluate(emptyList(), emptyList(), emptyList(), emptyList(), nowMs = now)
        val md = ClinicalExportEngine.exportPhysicianMarkdownReport(
            readiness, null, null, null, listOf(pausedMed), emptyList(), emptyList(),
            com.vitallog.health.data.prefs.VitalLogSettings()
        )
        assertTrue(!md.content.contains("## 4. Active Medications"))
    }
}
