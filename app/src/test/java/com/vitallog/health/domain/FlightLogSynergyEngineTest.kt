package com.vitallog.health.domain

import com.vitallog.health.data.local.FlightExposureEntity
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.VitalType
import com.vitallog.health.data.prefs.VitalLogSettings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.ln

class FlightLogSynergyEngineTest {

    private val hourMs = 3_600_000L
    private val dayMs = 86_400_000L
    private val baseNowMs = LocalDate.of(2026, 8, 20).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun `parses authentic FlightExporter v1 backup JSON with optional fields, BOM, points fallback, and deduplication`() {
        val f1Start = baseNowMs - 10 * dayMs
        val f1End = f1Start + 3 * hourMs
        val f2Start = baseNowMs - 2 * dayMs

        // Matches FlightExporter.toBackupJson structure including points & optional omitted endTimeMs
        val backupJson = "\uFEFF" + JSONObject()
            .put("format", "FlightLogBackup")
            .put("version", 1)
            .put("exportedAt", "2026-08-20T12:00:00Z")
            .put(
                "flights",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("title", "RIX -> LHR")
                            .put("flightNumber", "BT651")
                            .put("airline", "airBaltic")
                            .put("aircraftCode", "a223")
                            .put("originIata", "rix")
                            .put("destIata", "lhr")
                            .put("startTimeMs", f1Start)
                            .put("endTimeMs", f1End)
                            .put("scheduledDurationMin", 180)
                            .put("distanceFlownM", 1_685_000.0)
                            .put("greatCircleDistanceM", 1_672_000.0)
                            .put("maxCabinAltitudeM", 1980.0)
                            .put("minCabinPressureHpa", 797.5)
                            .put("maxTurbulenceG", 1.34)
                            .put("cosmicDoseMicroSv", 15.2)
                            .put("timezoneDeltaHours", -2.0)
                            .put("points", JSONArray())
                            .put("sightings", JSONArray())
                    )
                    // Duplicate of flight 1 with updated cosmic dose -> deduplicated keeping latest
                    .put(
                        JSONObject()
                            .put("aircraftCode", "A223")
                            .put("originIata", "RIX")
                            .put("destIata", "LHR")
                            .put("startTimeMs", f1Start)
                            .put("endTimeMs", f1End)
                            .put("distanceFlownM", 1_685_000.0)
                            .put("maxCabinAltitudeM", 1980.0)
                            .put("minCabinPressureHpa", 797.5)
                            .put("maxTurbulenceG", 1.34)
                            .put("cosmicDoseMicroSv", 16.0)
                            .put("timezoneDeltaHours", -2.0)
                    )
                    // Missing endTimeMs, distanceFlownM=0, maxCabinAltitudeM=0 -> derives from points & greatCircleDistanceM
                    .put(
                        JSONObject()
                            .put("originIata", "LHR")
                            .put("destIata", "JFK")
                            .put("aircraftCode", JSONObject.NULL)
                            .put("startTimeMs", f2Start)
                            .put("endTimeMs", JSONObject.NULL)
                            .put("greatCircleDistanceM", 5_540_000.0)
                            .put("cosmicDoseMicroSv", 45.0)
                            .put("timezoneDeltaHours", -5.0)
                            .put(
                                "points",
                                JSONArray()
                                    .put(JSONObject().put("t", f2Start + 60_000L).put("ca", 1200.0).put("cp", 875.0).put("vg", 1.1))
                                    .put(JSONObject().put("t", f2Start + 7 * hourMs).put("ca", 1850.0).put("cp", 810.0).put("vg", 1.48))
                            )
                    )
                    // Invalid entry without startTimeMs -> skipped cleanly
                    .put(JSONObject().put("originIata", "BAD"))
            ).toString()

        val outcome = FlightLogSynergyEngine.parseFlightLogBackupJson(backupJson, importedAtMs = baseNowMs)
        assertTrue("Expected Success, got $outcome", outcome is FlightLogParseOutcome.Success)
        val ok = outcome as FlightLogParseOutcome.Success
        assertEquals(2, ok.flights.size)
        assertEquals(1, ok.skippedInvalidCount)
        assertEquals("2026-08-20T12:00:00Z", ok.exportedAtUtc)

        // Sorted descending by endTimeMs: LHR->JFK first, RIX->LHR second
        val jfk = ok.flights[0]
        assertEquals("LHR", jfk.originIata)
        assertEquals("JFK", jfk.destIata)
        assertEquals("", jfk.aircraftCode) // JSONObject.NULL must NOT become "null"
        assertEquals(f2Start + 7 * hourMs, jfk.endTimeMs)
        assertEquals(5_540_000.0, jfk.distanceFlownM, 0.1)
        assertEquals(1850.0, jfk.maxCabinAltitudeM, 0.1)
        assertEquals(810.0, jfk.minCabinPressureHpa, 0.1)
        assertEquals(1.48f, jfk.maxTurbulenceG, 0.01f)
        assertEquals(-5.0, jfk.timezoneDeltaHours, 0.01)

        val lhr = ok.flights[1]
        assertEquals("RIX", lhr.originIata)
        assertEquals("LHR", lhr.destIata)
        assertEquals("A223", lhr.aircraftCode)
        assertEquals(16.0, lhr.cosmicDoseMicroSv, 0.01) // Dedup kept updated entry
    }

    @Test
    fun `rejects empty, malformed JSON, wrong format, unsupported version, missing or empty flights with clear errors`() {
        val empty = FlightLogSynergyEngine.parseFlightLogBackupJson("   \uFEFF  ")
        assertEquals(FlightLogParseError.EMPTY_INPUT, (empty as FlightLogParseOutcome.Failure).error)
        assertTrue(empty.message.isNotBlank())

        val malformed = FlightLogSynergyEngine.parseFlightLogBackupJson("{not valid json")
        assertEquals(FlightLogParseError.MALFORMED_JSON, (malformed as FlightLogParseOutcome.Failure).error)

        val wrongFmt = FlightLogSynergyEngine.parseFlightLogBackupJson("""{"format":"vektorlog_backup","version":1,"flights":[]}""")
        assertEquals(FlightLogParseError.UNSUPPORTED_FORMAT, (wrongFmt as FlightLogParseOutcome.Failure).error)

        val wrongVer = FlightLogSynergyEngine.parseFlightLogBackupJson("""{"format":"FlightLogBackup","version":99,"flights":[]}""")
        assertEquals(FlightLogParseError.UNSUPPORTED_VERSION, (wrongVer as FlightLogParseOutcome.Failure).error)

        val missingArr = FlightLogSynergyEngine.parseFlightLogBackupJson("""{"format":"FlightLogBackup","version":1}""")
        assertEquals(FlightLogParseError.MISSING_FLIGHTS_ARRAY, (missingArr as FlightLogParseOutcome.Failure).error)

        val emptyArr = FlightLogSynergyEngine.parseFlightLogBackupJson("""{"format":"FlightLogBackup","version":1,"flights":[]}""")
        assertEquals(FlightLogParseError.NO_VALID_FLIGHTS, (emptyArr as FlightLogParseOutcome.Failure).error)

        val allInvalid = FlightLogSynergyEngine.parseFlightLogBackupJson("""{"format":"FlightLogBackup","version":1,"flights":["oops",{"originIata":"RIX"}]}""")
        assertEquals(FlightLogParseError.NO_VALID_FLIGHTS, (allInvalid as FlightLogParseOutcome.Failure).error)
    }

    @Test
    fun `computes rolling 12-month and lifetime ICRP cosmic radiation ledger and all risk thresholds accurately`() {
        // One flight older than 365 days (400d ago) + two flights within 12 months
        val flights = listOf(
            sampleFlight(key = "OLD", endMs = baseNowMs - 400 * dayMs, cosmicMicroSv = 150.0, distM = 5_000_000.0),
            sampleFlight(key = "R1", endMs = baseNowMs - 90 * dayMs, cosmicMicroSv = 120.5, distM = 4_000_000.0),
            sampleFlight(key = "R2", endMs = baseNowMs - 10 * dayMs, cosmicMicroSv = 80.5, distM = 3_000_000.0)
        )
        val ledger = FlightLogSynergyEngine.computeRadiationLedger(flights, nowMs = baseNowMs)
        assertEquals(201.0, ledger.rolling12mMicroSv, 0.01)
        assertEquals(0.201, ledger.rolling12mMilliSv, 0.0001)
        assertEquals(351.0, ledger.lifetimeMicroSv, 0.01)
        assertEquals(0.351, ledger.lifetimeMilliSv, 0.0001)
        assertEquals(20.1, ledger.publicAnnualLimitPct, 0.05) // 201 / 1000 * 100
        assertEquals(1.005, ledger.aircrewAnnualLimitPct, 0.01) // 201 / 20000 * 100
        assertEquals(2, ledger.rolling12mFlightCount)
        assertEquals(3, ledger.lifetimeFlightCount)
        assertEquals(12_000.0, ledger.totalDistanceKm, 0.1)
        assertEquals(CosmicRadiationTier.LOW, ledger.tier)

        // Verify ICRP threshold bands
        assertEquals(
            CosmicRadiationTier.MODERATE,
            FlightLogSynergyEngine.computeRadiationLedger(listOf(sampleFlight("M", baseNowMs - dayMs, cosmicMicroSv = 350.0)), baseNowMs).tier
        )
        assertEquals(
            CosmicRadiationTier.ELEVATED,
            FlightLogSynergyEngine.computeRadiationLedger(listOf(sampleFlight("E", baseNowMs - dayMs, cosmicMicroSv = 850.0)), baseNowMs).tier
        )
        val overPublic = FlightLogSynergyEngine.computeRadiationLedger(
            listOf(sampleFlight("P", baseNowMs - dayMs, cosmicMicroSv = 1250.0)),
            baseNowMs
        )
        assertEquals(CosmicRadiationTier.ABOVE_PUBLIC_LIMIT, overPublic.tier)
        assertEquals(125.0, overPublic.publicAnnualLimitPct, 0.01)
        assertEquals(6.25, overPublic.aircrewAnnualLimitPct, 0.01)

        val overAircrew = FlightLogSynergyEngine.computeRadiationLedger(
            listOf(sampleFlight("A", baseNowMs - dayMs, cosmicMicroSv = 21_000.0)),
            baseNowMs
        )
        assertEquals(CosmicRadiationTier.ABOVE_AIRCREW_LIMIT, overAircrew.tier)
        assertEquals(105.0, overAircrew.aircrewAnnualLimitPct, 0.01)
    }

    @Test
    fun `circadian phase-shift math differentiates eastward vs westward, caps sensibly, expires cleanly, and annotates Sleep Analytics`() {
        // Window duration math: ~1.0d/h eastward (cap 12d), ~0.7d/h westward (cap 9d), <1.5h = 0
        assertEquals(0.0, FlightLogSynergyEngine.computeCircadianWindowDays(1.0), 0.001)
        assertEquals(0.0, FlightLogSynergyEngine.computeCircadianWindowDays(-1.0), 0.001)
        assertEquals(7.0, FlightLogSynergyEngine.computeCircadianWindowDays(7.0), 0.001)
        assertEquals(12.0, FlightLogSynergyEngine.computeCircadianWindowDays(14.0), 0.001)
        assertEquals(3.5, FlightLogSynergyEngine.computeCircadianWindowDays(-5.0), 0.001)
        assertEquals(9.0, FlightLogSynergyEngine.computeCircadianWindowDays(-14.0), 0.001)

        // Active Eastward RIX->NRT (+7h) landed 2 days ago -> 5.0d remaining, ~5.0h phase lag
        val eastwardFlight = sampleFlight(
            key = "EAST",
            origin = "RIX",
            dest = "NRT",
            endMs = baseNowMs - 2 * dayMs,
            tzDelta = 7.0
        )
        // Subsequent domestic 0h hop 12h ago must NOT erase the active Tokyo jet lag!
        val domesticHop = sampleFlight(
            key = "DOM",
            origin = "NRT",
            dest = "KIX",
            endMs = baseNowMs - 12 * hourMs,
            tzDelta = 0.0
        )
        val eastStatus = FlightLogSynergyEngine.computeCircadianRecovery(listOf(eastwardFlight, domesticHop), baseNowMs)
        assertTrue(eastStatus.active)
        assertEquals("RIX→NRT", eastStatus.flightRoute)
        assertEquals(CircadianShiftDirection.EASTWARD, eastStatus.direction)
        assertEquals(7.0f, eastStatus.totalRecoveryDays, 0.01f)
        assertEquals(5.0f, eastStatus.remainingDays, 0.05f)
        assertEquals(5.0f, eastStatus.estimatedPhaseLagHours, 0.05f)

        // Active Westward LHR->JFK (-5h) landed 1 day ago -> 3.5d total, 2.5d remaining
        val westwardFlight = sampleFlight(
            key = "WEST",
            origin = "LHR",
            dest = "JFK",
            endMs = baseNowMs - 1 * dayMs,
            tzDelta = -5.0
        )
        val westStatus = FlightLogSynergyEngine.computeCircadianRecovery(listOf(westwardFlight), baseNowMs)
        assertTrue(westStatus.active)
        assertEquals(CircadianShiftDirection.WESTWARD, westStatus.direction)
        assertEquals(3.5f, westStatus.totalRecoveryDays, 0.01f)
        assertEquals(2.5f, westStatus.remainingDays, 0.05f)

        // Expired westward flight (4 days ago > 3.5d window) -> inactive
        val expiredWest = sampleFlight(
            key = "EXP",
            origin = "LHR",
            dest = "JFK",
            endMs = baseNowMs - 4 * dayMs,
            tzDelta = -5.0
        )
        assertFalse(FlightLogSynergyEngine.computeCircadianRecovery(listOf(expiredWest), baseNowMs).active)

        // Sleep Analytics integration propagates active jet lag cleanly
        val sleep = listOf(
            SleepLogEntity(
                startTimeMs = baseNowMs - 9 * hourMs,
                endTimeMs = baseNowMs - 1 * hourMs,
                totalSleepMin = 440,
                deepMin = 85,
                remMin = 95,
                lightMin = 260,
                awakeMin = 40
            )
        )
        val sleepSummaryWithJetLag = SleepAnalyticsEngine.summarize(sleep, zoneId = ZoneOffset.UTC, activeJetLag = eastStatus)
        assertNotNull(sleepSummaryWithJetLag?.activeJetLag)
        assertEquals("RIX→NRT", sleepSummaryWithJetLag!!.activeJetLag!!.flightRoute)

        val sleepSummaryClear = SleepAnalyticsEngine.summarize(sleep, zoneId = ZoneOffset.UTC, activeJetLag = CircadianRecoveryStatus())
        assertNull(sleepSummaryClear?.activeJetLag)
    }

    @Test
    fun `48h post-flight hypoxia confounder checks altitude, pressure, duration, zero-pressure guard, and Illness Radar tagging`() {
        // 1. Short low-altitude flight with missing barometer (0.0 hPa) MUST NOT falsely trigger confounder!
        val shortLowFlight = sampleFlight(
            key = "SHORT",
            origin = "RIX",
            dest = "TLL",
            endMs = baseNowMs - 6 * hourMs,
            durationMin = 50,
            cabinAltM = 900.0,
            minHpa = 0.0
        )
        assertFalse(FlightLogSynergyEngine.computePostFlightConfounder(listOf(shortLowFlight), baseNowMs).active)

        // 2. Qualifies via cabin altitude >= 1500m alone
        val highCabinAlt = sampleFlight("ALT", endMs = baseNowMs - 10 * hourMs, durationMin = 60, cabinAltM = 1650.0, minHpa = 0.0)
        val altCf = FlightLogSynergyEngine.computePostFlightConfounder(listOf(highCabinAlt), baseNowMs)
        assertTrue(altCf.active)
        assertTrue("CABIN_ALTITUDE" in altCf.reasons)

        // 3. Qualifies via minCabinPressureHpa <= 850 hPa alone
        val lowPress = sampleFlight("HPA", endMs = baseNowMs - 20 * hourMs, durationMin = 70, cabinAltM = 0.0, minHpa = 825.0)
        val pressCf = FlightLogSynergyEngine.computePostFlightConfounder(listOf(lowPress), baseNowMs)
        assertTrue(pressCf.active)
        assertTrue("LOW_CABIN_PRESSURE" in pressCf.reasons)

        // 4. Qualifies via duration >= 2h alone; expires right after 48h!
        val twoHourFlight = sampleFlight("DUR", endMs = baseNowMs - 48 * hourMs, durationMin = 120, cabinAltM = 0.0, minHpa = 0.0)
        assertTrue(FlightLogSynergyEngine.computePostFlightConfounder(listOf(twoHourFlight), baseNowMs).active)
        val expiredFlight = twoHourFlight.copy(endTimeMs = baseNowMs - 48 * hourMs - 60_000L, startTimeMs = baseNowMs - 50 * hourMs - 60_000L)
        assertFalse(FlightLogSynergyEngine.computePostFlightConfounder(listOf(expiredFlight), baseNowMs).active)

        // 5. Illness Radar integration: suppressed HRV + elevated RHR (no fever) within 48h of flight
        val today = LocalDate.of(2026, 8, 20)
        val baselineHrv = (1..15).map { d ->
            val rmssd = 64f + (d % 4) * 1.2f
            HrvSessionEntity(
                timestampMs = baseNowMs - d * dayMs,
                durationSec = 60,
                meanHrBpm = 54f, minHrBpm = 49f, maxHrBpm = 61f,
                rmssdMs = rmssd, lnRmssd = ln(rmssd.toDouble()).toFloat(),
                sdnnMs = 74f, pnn50Pct = 34f, sd1Ms = 45f, sd2Ms = 94f,
                baevskyStressIndex = 78f, dfaAlpha1 = 1.0f, lfPowerMs2 = 700f, hfPowerMs2 = 1050f,
                lfHfRatio = 0.66f, respirationRateBpm = 13f, artifactPct = 0f, sampleCount = 60
            )
        }
        val stressedToday = baselineHrv.first().copy(
            timestampMs = baseNowMs,
            meanHrBpm = 63f, // +9 bpm over 54 baseline -> RHR_ELEVATED
            rmssdMs = 30f,   // deep drop -> HRV_SUPPRESSED
            lnRmssd = ln(30.0).toFloat()
        )
        val allHrv = baselineHrv + stressedToday
        val normalVitals = listOf(
            VitalMeasurementEntity(timestampMs = baseNowMs, type = VitalType.BODY_TEMP, primaryValue = 36.6f, unit = "°C"),
            VitalMeasurementEntity(timestampMs = baseNowMs, type = VitalType.SPO2, primaryValue = 97f, unit = "%")
        )
        val recentLongHaul = sampleFlight(
            key = "LH",
            origin = "RIX",
            dest = "NRT",
            endMs = baseNowMs - 14 * hourMs,
            durationMin = 645,
            cabinAltM = 1890.0,
            minHpa = 806.0,
            cosmicMicroSv = 68.2,
            tzDelta = 7.0
        )

        // Without flight: HRV_SUPPRESSED + RHR_ELEVATED -> severity 2 acute illness alert
        val withoutFlight = RecoveryReadinessEngine.evaluate(
            hrvSessions = allHrv,
            vitals = normalVitals,
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            nowMs = baseNowMs,
            today = today,
            zoneId = ZoneOffset.UTC
        )
        assertEquals(2, withoutFlight.symptomRadar.severityLevel)
        assertFalse(withoutFlight.symptomRadar.postFlightConfounderActive)
        assertFalse(withoutFlight.symptomRadar.confoundedByTravel)

        // With recent flight (<48h, no fever): annotated with confounder & downgraded to watch (severity 1)
        val withFlight = RecoveryReadinessEngine.evaluate(
            hrvSessions = allHrv,
            vitals = normalVitals,
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            nowMs = baseNowMs,
            today = today,
            zoneId = ZoneOffset.UTC,
            flightExposures = listOf(recentLongHaul)
        )
        assertTrue(withFlight.symptomRadar.warningActive)
        assertEquals(1, withFlight.symptomRadar.severityLevel)
        assertTrue(withFlight.symptomRadar.postFlightConfounderActive)
        assertTrue(withFlight.symptomRadar.confoundedByTravel)
        assertEquals("RIX→NRT", withFlight.symptomRadar.postFlightConfounder?.flightRoute)
        assertTrue("Confounded readiness (${withFlight.readinessScore}) should exceed unconfounded (${withoutFlight.readinessScore})",
            withFlight.readinessScore > withoutFlight.readinessScore)

        // With recent flight AND actual FEVER (38.3°C): severity 2 acute illness MUST NOT be suppressed!
        val feverVitals = listOf(
            VitalMeasurementEntity(timestampMs = baseNowMs, type = VitalType.BODY_TEMP, primaryValue = 38.3f, unit = "°C"),
            VitalMeasurementEntity(timestampMs = baseNowMs, type = VitalType.SPO2, primaryValue = 97f, unit = "%")
        )
        val withFlightAndFever = RecoveryReadinessEngine.evaluate(
            hrvSessions = allHrv,
            vitals = feverVitals,
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            nowMs = baseNowMs,
            today = today,
            zoneId = ZoneOffset.UTC,
            flightExposures = listOf(recentLongHaul)
        )
        assertEquals(2, withFlightAndFever.symptomRadar.severityLevel)
        assertTrue(withFlightAndFever.symptomRadar.postFlightConfounderActive)
        assertFalse(withFlightAndFever.symptomRadar.confoundedByTravel)
    }

    @Test
    fun `1-tap demo FlightLog sample lights up all 3 physiological insights and round-trips through backup and physician report`() {
        val demoJson = FlightLogSynergyEngine.createDemoBackupJson(baseNowMs)
        val parsed = FlightLogSynergyEngine.parseFlightLogBackupJson(demoJson, importedAtMs = baseNowMs)
        assertTrue(parsed is FlightLogParseOutcome.Success)
        val demoFlights = FlightLogSynergyEngine.createDemoFlights(baseNowMs)
        assertEquals(3, demoFlights.size)
        assertEquals(setOf("DEMO_RIX_LHR", "DEMO_LHR_JFK", "DEMO_RIX_NRT"), demoFlights.map { it.flightKey }.toSet())
        assertTrue(demoFlights.all { it.source == DataSourceType.SIMULATOR })

        val summary = FlightLogSynergyEngine.evaluate(demoFlights, nowMs = baseNowMs)
        assertTrue(summary.hasFlights)
        assertEquals(3, summary.totalFlights)
        assertEquals(129.5, summary.radiation.rolling12mMicroSv, 0.1) // 14.8 + 46.5 + 68.2
        assertEquals(0.1295, summary.radiation.rolling12mMilliSv, 0.001)
        assertTrue(summary.circadianRecovery.active)
        assertEquals("RIX→NRT", summary.circadianRecovery.flightRoute)
        assertEquals(CircadianShiftDirection.EASTWARD, summary.circadianRecovery.direction)
        assertTrue(summary.postFlightConfounder.active)
        assertEquals("RIX→NRT", summary.postFlightConfounder.flightRoute)

        // Full encrypted backup JSON serializer/parser preserves flightExposures
        val snap = VitalBackupSnapshot(
            hrvSessions = emptyList(),
            vitals = emptyList(),
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            medications = emptyList(),
            doseLogs = emptyList(),
            labResults = emptyList(),
            vaultItems = emptyList(),
            flightExposures = demoFlights
        )
        val backupText = ClinicalExportEngine.serializeFullBackupJson(snap)
        val restored = ClinicalExportEngine.parseFullBackupJson(backupText)
        assertNotNull(restored)
        assertEquals(3, restored!!.flightExposures.size)
        assertEquals(129.5, restored.flightExposures.sumOf { it.cosmicDoseMicroSv }, 0.1)

        // Physician report includes aviation radiation & jet-lag / confounder details
        val readiness = RecoveryReadinessEngine.evaluate(
            hrvSessions = emptyList(),
            vitals = emptyList(),
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            nowMs = baseNowMs,
            flightExposures = demoFlights
        )
        val md = ClinicalExportEngine.exportPhysicianMarkdownReport(
            readiness, null, null, null, emptyList(), emptyList(), emptyList(), VitalLogSettings()
        )
        assertTrue(md.content.contains("Aviation Cosmic Radiation"))
        assertTrue(md.content.contains("RIX→NRT"))
        assertTrue(md.content.contains("48h Post-Flight Confounder"))

        // Source AndroidManifest declares FlightLog release & debug packages in <queries>
        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() }
        assertNotNull("AndroidManifest.xml should be readable", manifestFile)
        val xml = manifestFile!!.readText()
        assertTrue(xml.contains("com.flightlog.aviation"))
        assertTrue(xml.contains("com.flightlog.aviation.debug"))
    }

    @Test
    fun `rejects implausible barometer glitches, non-integer versions, non-string IATA values, and timestamp overflow`() {
        // 1. Non-integer version (1.9) must NOT be silently truncated to 1
        val floatVer = FlightLogSynergyEngine.parseFlightLogBackupJson(
            """{"format":"FlightLogBackup","version":1.9,"flights":[{"startTimeMs":$baseNowMs}]}"""
        )
        assertTrue(floatVer is FlightLogParseOutcome.Failure)
        assertEquals(FlightLogParseError.UNSUPPORTED_VERSION, (floatVer as FlightLogParseOutcome.Failure).error)

        // 2. Corrupted barometer (< 100 hPa) falls back to valid points cp, or 0.0 if no valid points; non-string fields become ""
        val f1Start = baseNowMs - 6 * hourMs
        val f2Start = baseNowMs - 5 * hourMs
        val trickyBackup = JSONObject()
            .put("format", "FlightLogBackup")
            .put("version", 1)
            .put(
                "flights",
                JSONArray()
                    // Glitch 12 hPa with no points -> must NOT store 12 hPa or trigger confounder
                    .put(
                        JSONObject()
                            .put("originIata", JSONObject().put("bad", 1))
                            .put("destIata", 12345)
                            .put("aircraftCode", true)
                            .put("startTimeMs", f1Start)
                            .put("endTimeMs", f1Start + 45 * 60_000L)
                            .put("maxCabinAltitudeM", 600.0)
                            .put("minCabinPressureHpa", 12.0)
                    )
                    // Glitch 12 hPa top-level WITH valid point cp=815 hPa -> falls back to 815 hPa
                    .put(
                        JSONObject()
                            .put("originIata", "RIX")
                            .put("destIata", "ARN")
                            .put("startTimeMs", f2Start)
                            .put("endTimeMs", f2Start + 55 * 60_000L)
                            .put("minCabinPressureHpa", 12.0)
                            .put("points", JSONArray().put(JSONObject().put("t", f2Start + 20 * 60_000L).put("cp", 815.0)))
                    )
                    // Extreme Long.MAX_VALUE startTimeMs + scheduledDurationMin must NOT overflow endTimeMs negative
                    .put(
                        JSONObject()
                            .put("originIata", "TST")
                            .put("destIata", "MAX")
                            .put("startTimeMs", Long.MAX_VALUE)
                            .put("scheduledDurationMin", 180)
                    )
            ).toString()

        val parsed = FlightLogSynergyEngine.parseFlightLogBackupJson(trickyBackup, importedAtMs = baseNowMs)
        assertTrue(parsed is FlightLogParseOutcome.Success)
        val flights = (parsed as FlightLogParseOutcome.Success).flights
        assertEquals(3, flights.size)

        val maxRow = flights.first { it.originIata == "TST" }
        assertTrue("endTimeMs must not overflow negative", maxRow.endTimeMs >= maxRow.startTimeMs)

        val glitchOnly = flights.first { it.startTimeMs == f1Start }
        assertEquals("", glitchOnly.originIata)
        assertEquals("", glitchOnly.destIata)
        assertEquals("", glitchOnly.aircraftCode)
        assertEquals(0.0, glitchOnly.minCabinPressureHpa, 0.001)
        assertFalse(
            "Corrupted <100 hPa barometer reading must not trigger confounder",
            FlightLogSynergyEngine.computePostFlightConfounder(listOf(glitchOnly), baseNowMs).active
        )

        val fallbackRow = flights.first { it.startTimeMs == f2Start }
        assertEquals(815.0, fallbackRow.minCabinPressureHpa, 0.01)
        assertTrue(
            "Valid 815 hPa point fallback must trigger LOW_CABIN_PRESSURE confounder",
            FlightLogSynergyEngine.computePostFlightConfounder(listOf(fallbackRow), baseNowMs).active
        )

        // Direct entity with corrupted 15 hPa still rejected by qualifyingConfounderReasons
        val directGlitch = sampleFlight("G", endMs = baseNowMs - 2 * hourMs, durationMin = 45, cabinAltM = 500.0, minHpa = 15.0)
        assertTrue(FlightLogSynergyEngine.qualifyingConfounderReasons(directGlitch).isEmpty())
    }

    @Test
    fun `multi-leg circadian recovery preserves dominant same-direction shift and prevents zombie outbound resurrection after return flight`() {
        // 1. Big eastward flight 2d ago (5d left) + small eastward hop 12h ago (1.5d left) -> keeps dominant RIX->NRT!
        val bigEast = sampleFlight("BIG_E", origin = "RIX", dest = "NRT", endMs = baseNowMs - 2 * dayMs, tzDelta = 7.0)
        val smallEast = sampleFlight("SML_E", origin = "NRT", dest = "GUM", endMs = baseNowMs - 12 * hourMs, tzDelta = 2.0)
        val sameDir = FlightLogSynergyEngine.computeCircadianRecovery(listOf(bigEast, smallEast), baseNowMs)
        assertTrue(sameDir.active)
        assertEquals("RIX→NRT", sameDir.flightRoute)
        assertEquals(5.0f, sameDir.remainingDays, 0.05f)

        // 2. Opposing return flight supersedes outbound shift
        val returnHome = sampleFlight("RET", origin = "NRT", dest = "RIX", endMs = baseNowMs - 6 * hourMs, tzDelta = -7.0)
        val afterReturn = FlightLogSynergyEngine.computeCircadianRecovery(listOf(bigEast, returnHome), baseNowMs)
        assertTrue(afterReturn.active)
        assertEquals("NRT→RIX", afterReturn.flightRoute)
        assertEquals(CircadianShiftDirection.WESTWARD, afterReturn.direction)

        // 3. Expired return flight (5d ago > 4.9d westward window) must NOT zombie-resurrect 6d-old outbound (+7h -> 7d window)!
        val oldOutbound = sampleFlight("OUT6", origin = "RIX", dest = "NRT", endMs = baseNowMs - 6 * dayMs, tzDelta = 7.0)
        val expiredReturn = sampleFlight("RET5", origin = "NRT", dest = "RIX", endMs = baseNowMs - 5 * dayMs, tzDelta = -7.0)
        val postReturnClear = FlightLogSynergyEngine.computeCircadianRecovery(listOf(oldOutbound, expiredReturn), baseNowMs)
        assertFalse("Returning home and completing recovery must not resurrect old outbound jet-lag", postReturnClear.active)

        // 4. Complementary integer hours always sum to 48
        assertEquals(14 to 34, FlightLogSynergyEngine.complementaryConfounderHours(14.5f))
        assertEquals(47 to 1, FlightLogSynergyEngine.complementaryConfounderHours(47.8f))
        assertEquals(0 to 48, FlightLogSynergyEngine.complementaryConfounderHours(0.25f))
        assertEquals(0 to 48, FlightLogSynergyEngine.complementaryConfounderHours(Float.NaN))
    }

    @Test
    fun `backup restore sanitizes null or corrupted flight fields and physician report omits zero barometer telemetry`() {
        // Backup JSON containing JSONObject.NULL strings, corrupted pressure < 100 hPa, and invalid numeric strings
        val messyBackup = JSONObject()
            .put("format", ClinicalExportEngine.BACKUP_FORMAT)
            .put("version", 1)
            .put(
                "flightExposures",
                JSONArray().put(
                    JSONObject()
                        .put("flightKey", JSONObject.NULL)
                        .put("startTimeMs", baseNowMs - 5 * hourMs)
                        .put("endTimeMs", baseNowMs - 2 * hourMs)
                        .put("originIata", JSONObject.NULL)
                        .put("destIata", "lhr")
                        .put("aircraftCode", JSONObject.NULL)
                        .put("minCabinPressureHpa", 12.0)
                        .put("timezoneDeltaHours", "bad")
                        .put("maxTurbulenceG", "NaN")
                        .put("cosmicDoseMicroSv", -5.0)
                )
            ).toString()

        val restored = ClinicalExportEngine.parseFullBackupJson(messyBackup)
        assertNotNull(restored)
        assertEquals(1, restored!!.flightExposures.size)
        val f = restored.flightExposures.first()
        assertEquals("", f.originIata)
        assertEquals("LHR", f.destIata)
        assertEquals("", f.aircraftCode)
        assertEquals(0.0, f.minCabinPressureHpa, 0.001)
        assertEquals(0.0, f.timezoneDeltaHours, 0.001)
        assertEquals(0.0, f.cosmicDoseMicroSv, 0.001)
        assertEquals(1.0f, f.maxTurbulenceG, 0.001f)

        // Duration-only confounder (0m cabin, 0 hPa) must NOT print "Cabin 0m / 0 hPa" in Physician Markdown Report
        val durationOnlyFlight = sampleFlight(
            key = "DUR_ONLY",
            origin = "RIX",
            dest = "LHR",
            endMs = baseNowMs - 5 * hourMs,
            durationMin = 180,
            cabinAltM = 0.0,
            minHpa = 0.0
        )
        val readiness = RecoveryReadinessEngine.evaluate(
            hrvSessions = emptyList(),
            vitals = emptyList(),
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            nowMs = baseNowMs,
            flightExposures = listOf(durationOnlyFlight)
        )
        val report = ClinicalExportEngine.exportPhysicianMarkdownReport(
            readiness, null, null, null, emptyList(), emptyList(), emptyList(), VitalLogSettings()
        )
        assertTrue(report.content.contains("48h Post-Flight Confounder"))
        assertTrue(report.content.contains("3h 0m"))
        assertFalse("Must never report 0 hPa vacuum to physician", report.content.contains("0 hPa"))
        assertFalse("Must never report Cabin 0m when absent", report.content.contains("Cabin 0m"))

        // Bilingual EN + LV string & plurals parity check
        val enRes = listOf(File("src/main/res/values/strings.xml"), File("app/src/main/res/values/strings.xml")).first { it.exists() }.readText()
        val lvRes = listOf(File("src/main/res/values-lv/strings.xml"), File("app/src/main/res/values-lv/strings.xml")).first { it.exists() }.readText()
        val keyRegex = Regex("""<(string|plurals)\s+name="([^"]+)"""")
        val enKeys = keyRegex.findAll(enRes).map { "${it.groupValues[1]}:${it.groupValues[2]}" }.toSet()
        val lvKeys = keyRegex.findAll(lvRes).map { "${it.groupValues[1]}:${it.groupValues[2]}" }.toSet()
        assertEquals("EN and LV string/plural keys must match identically", enKeys, lvKeys)
        assertTrue("plurals:flight_synergy_imported_toast" in enKeys)
        assertTrue("plurals:flight_radiation_lifetime" in enKeys)
    }

    private fun sampleFlight(
        key: String,
        endMs: Long,
        origin: String = "RIX",
        dest: String = "LHR",
        durationMin: Int = 180,
        cabinAltM: Double = 1900.0,
        minHpa: Double = 805.0,
        cosmicMicroSv: Double = 15.0,
        tzDelta: Double = 0.0,
        distM: Double = 1_680_000.0
    ): FlightExposureEntity = FlightExposureEntity(
        flightKey = key,
        startTimeMs = endMs - durationMin * 60_000L,
        endTimeMs = endMs,
        originIata = origin,
        destIata = dest,
        aircraftCode = "A223",
        distanceFlownM = distM,
        maxCabinAltitudeM = cabinAltM,
        minCabinPressureHpa = minHpa,
        cosmicDoseMicroSv = cosmicMicroSv,
        timezoneDeltaHours = tzDelta,
        maxTurbulenceG = 1.25f,
        source = DataSourceType.FLIGHTLOG_IMPORT,
        importedAtMs = baseNowMs
    )
}
