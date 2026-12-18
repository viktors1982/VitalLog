package com.vitallog.health.domain

import com.vitallog.health.data.local.ExternalLoadEntity
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.model.CouplingQuadrant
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

class ZeroInternetAndEdgeCasesTest {

    @Test
    fun `merged manifests contain ZERO INTERNET and ZERO ACCESS_NETWORK_STATE permissions`() {
        val buildDirCandidates = listOf(File("build/intermediates/merged_manifests"), File("app/build/intermediates/merged_manifests"))
        val mergedRoot = buildDirCandidates.firstOrNull { it.exists() }
        assertNotNull("Merged manifests directory should exist during debug test run", mergedRoot)
        val manifests = mergedRoot!!.walkTopDown().filter { it.name == "AndroidManifest.xml" }.toList()
        assertTrue("Expected at least one merged AndroidManifest.xml", manifests.isNotEmpty())
        for (mf in manifests) {
            val xml = mf.readText()
            assertFalse("Merged manifest ${mf.path} must NOT contain android.permission.INTERNET", xml.contains("android.permission.INTERNET"))
            assertFalse("Merged manifest ${mf.path} must NOT contain android.permission.ACCESS_NETWORK_STATE", xml.contains("android.permission.ACCESS_NETWORK_STATE"))
        }
    }

    @Test
    fun `BLE GATT full-flag composite packets advance offsets accurately for PLX, BP, Weight, and Thermo`() {
        // PLX Continuous: flags=0x1F (Fast + Slow + MeasStatus + DevStatus + PAI)
        val plxFull = byteArrayOf(
            0x1F,
            0x62, 0x00, 0x3C, 0x00,             // Normal: SpO2=98, PR=60
            0x62, 0x00, 0x3D, 0x00,             // Fast (4 bytes)
            0x61, 0x00, 0x3B, 0x00,             // Slow (4 bytes)
            0x00, 0x40,                         // MeasStatus bit 14 (Questionable Measurement per PLX v1.0.1)
            0x20, 0x04, 0x00,                   // DevStatus bit 5 (Low Perfusion) + bit 10 (Sensor Interference)
            0x34, 0xF0.toByte()                 // PAI = 52 * 10^-1 = 5.2
        )
        val plx = BleGattMedicalParsers.parsePlxContinuous(plxFull)
        assertNotNull(plx)
        assertEquals(98f, plx!!.spo2Pct, 0.01f)
        assertEquals(60f, plx.pulseRateBpm, 0.01f)
        assertTrue(plx.motionArtifact)
        assertTrue(plx.lowPerfusion)
        assertEquals(5.2f, plx.pulseAmplitudeIndex!!, 0.05f)

        // BP with Timestamp(7B) + PulseRate(2B) + UserId(1B) + Status(2B) AND MAP = NaN (fallback to dia + (sys-dia)/3)
        val bpFull = byteArrayOf(
            0x1E,                               // mmHg + TS + PR + User + Status
            0x82.toByte(), 0x00,                // Sys = 130
            0x50, 0x00,                         // Dia = 80
            0xFF.toByte(), 0x07,                // MAP = SFLOAT NaN -> fallback 96.67
            0xEA.toByte(), 0x07, 6, 15, 9, 30, 0, // 7-byte GATT timestamp
            0x44, 0x00,                         // PR = 68
            0x01,                               // User ID = 1
            0x03, 0x00                          // body movement (0x01) + loose cuff (0x02)
        )
        val bp = BleGattMedicalParsers.parseBloodPressureMeasurement(bpFull)
        assertNotNull(bp)
        assertEquals(130f, bp!!.systolicMmHg, 0.01f)
        assertEquals(80f, bp.diastolicMmHg, 0.01f)
        assertEquals(96.67f, bp.meanArterialPressureMmHg, 0.1f)
        assertEquals(68f, bp.pulseRateBpm!!, 0.01f)
        assertTrue(bp.bodyMovementDetected)
        assertTrue(bp.cuffFitLoose)
        assertFalse(bp.irregularPulseDetected)

        // Weight Scale Imperial with Timestamp(7B) + UserId(1B) + BMI & Height (inches * 0.1 -> cm)
        // 154.32 lb (raw 15432 = 0x3C48) -> ~70.0 kg; BMI 22.5 (225 = 0x00E1); Height 70.0 in (700 = 0x02BC) -> 177.8 cm
        val wtFull = byteArrayOf(
            0x0F,
            0x48, 0x3C,
            0xEA.toByte(), 0x07, 6, 15, 7, 0, 0,
            0x02,
            0xE1.toByte(), 0x00,
            0xBC.toByte(), 0x02
        )
        val wt = BleGattMedicalParsers.parseWeightMeasurement(wtFull)
        assertNotNull(wt)
        assertEquals(70.0f, wt!!.weightKg, 0.05f)
        assertEquals(22.5f, wt.bmi!!, 0.05f)
        assertEquals(177.8f, wt.heightCm!!, 0.2f)

        // Thermometer FLOAT32 NaN rejected cleanly
        val badTemp = byteArrayOf(0x00, 0xFF.toByte(), 0xFF.toByte(), 0x7F, 0x00)
        assertNull(BleGattMedicalParsers.parseTemperatureMeasurement(badTemp))
    }

    @Test
    fun `HRV engine handles zero-variance constant RR series and orthostatic evaluation without NaN`() {
        val constantRr = List(50) { 1000.0 }
        val res = HrvAnalysisEngine.analyze(constantRr)
        assertNotNull(res)
        assertEquals(60.0f, res!!.meanHrBpm, 0.01f)
        assertEquals(0.0f, res.rmssdMs, 0.01f)
        assertEquals(0.0f, res.sdnnMs, 0.01f)
        assertEquals(0.0f, res.sd1Ms, 0.01f)
        assertTrue(res.dfaAlpha1.isFinite())
        assertTrue(res.baevskyStressIndex.isFinite())
        assertTrue(res.spectral.lfHfRatio.isFinite())

        // Orthostatic stress: supine 54 bpm / high HRV vs standing 88 bpm / low HRV -> SYMPATHETIC_OVERREACH
        val supine = HrvAnalysisEngine.analyze(ClinicalSignalSimulator.generateRrSeries(45, baseHrBpm = 54.0, rsaAmplitudeMs = 60.0, seed = 1L))!!
        val standing = HrvAnalysisEngine.analyze(ClinicalSignalSimulator.generateRrSeries(45, baseHrBpm = 88.0, rsaAmplitudeMs = 12.0, seed = 2L))!!
        val ortho = HrvAnalysisEngine.evaluateOrthostaticTest(supine, standing)
        assertEquals("SYMPATHETIC_OVERREACH", ortho.statusLabel)
        assertTrue(ortho.deltaHrBpm > 25f)
        assertTrue(ortho.deltaLnRmssd < -0.5f)
    }

    @Test
    fun `VektorLog synergy computes accurate negative lag-1 Pearson correlation and coupling quadrants`() {
        val today = LocalDate.of(2026, 6, 20)
        var loadSeries = emptyList<ExternalLoadEntity>()
        val hrvList = mutableListOf<HrvSessionEntity>()

        // Alternating hard (150) & easy (10) days: next-day HRV drops sharply after hard days -> strong negative lag-1 r
        for (offset in 13 downTo 0) {
            val d = today.minusDays(offset.toLong())
            val hard = (offset % 2 == 0)
            val load = if (hard) 150f else 10f
            loadSeries = VektorLogSynergyEngine.recomputeWithDailyOverride(
                existingDays = loadSeries,
                date = d,
                dailyLoad = load,
                today = today
            )
            // Yesterday's load determines today's HRV (lag +1)
            val yesterdayHard = ((offset + 1) % 2 == 0)
            val rmssd = if (yesterdayHard) 36f else 78f
            hrvList.add(
                HrvSessionEntity(
                    timestampMs = d.atTime(7, 30).toInstant(ZoneOffset.UTC).toEpochMilli(),
                    durationSec = 60,
                    meanHrBpm = 56f, minHrBpm = 50f, maxHrBpm = 62f,
                    rmssdMs = rmssd, lnRmssd = ln(rmssd.toDouble()).toFloat(),
                    sdnnMs = rmssd * 1.2f, pnn50Pct = 25f, sd1Ms = rmssd / 1.41f, sd2Ms = rmssd * 1.4f,
                    baevskyStressIndex = 90f, dfaAlpha1 = 1.0f, lfPowerMs2 = 500f, hfPowerMs2 = 700f,
                    lfHfRatio = 0.7f, respirationRateBpm = 13f, artifactPct = 0f, sampleCount = 60
                )
            )
        }

        val coupling = VektorLogSynergyEngine.analyzeCoupling(
            externalLoadDays = loadSeries,
            hrvSessions = hrvList,
            hrvZScore = -1.1f,
            rhrDeltaBpm = 5.0f,
            illnessWarningActive = false,
            today = today,
            zoneId = ZoneOffset.UTC
        )
        assertNotNull(coupling.lag1LoadToHrvCorr)
        assertTrue("Expected strong negative lag-1 correlation (< -0.85), got ${coupling.lag1LoadToHrvCorr}",
            coupling.lag1LoadToHrvCorr!! < -0.85f)

        // Peak Supercompensation quadrant check
        val freshLoad = listOf(
            ExternalLoadEntity(
                dateIso = today.toString(),
                dailyLoad = 20f,
                ctlFitness = 45f,
                atlFatigue = 32f,
                tsbForm = 13f,
                acwrRatio = 0.71f,
                updatedAtMs = 1000L
            )
        )
        val peak = VektorLogSynergyEngine.analyzeCoupling(
            externalLoadDays = freshLoad,
            hrvSessions = emptyList(),
            hrvZScore = 0.8f,
            rhrDeltaBpm = -2.0f,
            illnessWarningActive = false,
            today = today
        )
        assertEquals(CouplingQuadrant.PEAK_SUPERCOMPENSATION, peak.quadrant)
    }

    @Test
    fun `MedicalVaultCryptoEngine rejects malformed JSON, unknown format, and bogus iteration bounds`() {
        val pass = "TestPass123!".toCharArray()
        assertEquals(VaultCryptoError.INVALID_FORMAT, (MedicalVaultCryptoEngine.decryptMedicalVault("{not json", pass) as VaultDecryptOutcome.Failure).error)
        assertEquals(VaultCryptoError.INVALID_FORMAT, (MedicalVaultCryptoEngine.decryptMedicalVault("""{"format":"OTHER"}""", pass) as VaultDecryptOutcome.Failure).error)
        assertEquals(
            VaultCryptoError.INVALID_FORMAT,
            (MedicalVaultCryptoEngine.decryptMedicalVault("""{"format":"VITALLOG_MEDICAL_VAULT_V1","iterations":99999999}""", pass) as VaultDecryptOutcome.Failure).error
        )
    }
}
