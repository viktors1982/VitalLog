package com.vitallog.health.domain

import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.CouplingQuadrant
import com.vitallog.health.data.model.ReadinessTier
import com.vitallog.health.data.model.TrainingPrescription
import com.vitallog.health.data.model.VitalType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.ln

class RecoveryReadinessAndSynergyTest {

    @Test
    fun `VektorLog backup JSON import computes exact Banister CTL, ATL, TSB, ACWR and ignores motorized commutes`() {
        val today = LocalDate.of(2026, 6, 15)
        val tracks = JSONArray()

        // 14 consecutive running workouts (~10 km in 50 min = 3.33 m/s -> high effort load)
        for (offset in 13 downTo 0) {
            val startMs = today.minusDays(offset.toLong()).atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            val pts = JSONArray()
            // 11 points spaced 1 km apart northbound (~0.009 deg lat per km), 5 min apart
            for (k in 0..10) {
                pts.put(
                    JSONObject()
                        .put("ts", startMs + k * 300_000L)
                        .put("lat", 56.95 + k * 0.008993)
                        .put("lon", 24.10)
                        .put("alt", 10.0 + k * 5.0)
                )
            }
            tracks.put(
                JSONObject()
                    .put("name", "Run #$offset")
                    .put("startedAtMs", startMs)
                    .put("endedAtMs", startMs + 3_000_000L)
                    .put("transportMode", "RUNNING")
                    .put("points", pts)
            )
        }

        // Add a motorized driving track that MUST yield 0 effort load
        val driveStart = today.atTime(14, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        tracks.put(
            JSONObject()
                .put("name", "Highway Drive")
                .put("startedAtMs", driveStart)
                .put("endedAtMs", driveStart + 3_600_000L)
                .put("transportMode", "DRIVING")
                .put("distanceMeters", 80_000.0)
        )

        val backupJson = JSONObject()
            .put("format", "vektorlog_backup")
            .put("version", 1)
            .put("tracks", tracks)
            .toString()

        val result = VektorLogSynergyEngine.importVektorLogBackupJson(backupJson, today = today, zoneId = ZoneOffset.UTC)
        assertNotNull(result)
        assertEquals(14, result!!.importedWorkouts) // Driving excluded
        assertTrue("CTL should build up > 15, got ${result.latestCtl}", result.latestCtl > 15f)
        assertTrue("ATL should exceed CTL during ramp: atl=${result.latestAtl} ctl=${result.latestCtl}", result.latestAtl > result.latestCtl)
        assertTrue("ACWR should be > 1.2, got ${result.latestAcwr}", result.latestAcwr > 1.2f)
        assertEquals(result.latestCtl - result.latestAtl, result.latestTsb, 0.05f)
    }

    @Test
    fun `VektorLog encrypted vlvault archive supports real VektorLog v2 header-bound AAD, rejects header tamper, and keeps v1 compat`() {
        val plainBackup = JSONObject()
            .put("format", "vektorlog_backup")
            .put("version", 1)
            .put(
                "tracks",
                JSONArray().put(
                    JSONObject()
                        .put("name", "Encrypted Run")
                        .put("startedAtMs", LocalDate.of(2026, 6, 15).atTime(7, 0).toInstant(ZoneOffset.UTC).toEpochMilli())
                        .put("endedAtMs", JSONObject.NULL) // Real VektorLog exports null for active/unclosed tracks
                        .put("transportMode", "RUNNING")
                        .put("distanceMeters", 12_000.0)
                        .put("elevationGainM", 120.0)
                )
            ).toString()

        val pass = "SynergySecret#2026".toCharArray()
        val vaultV2Json = createMockVektorLogVaultV2(plainBackup, pass)
        val vaultV1Json = createMockVektorLogVaultV1(plainBackup, pass)

        // Notes mentioning VEKTORLOG_VAULT_V1 inside a plaintext backup must NOT false-positive
        val plaintextWithMention = JSONObject()
            .put("format", "vektorlog_backup")
            .put("notes", "Exported earlier as \"VEKTORLOG_VAULT_V1\"")
            .toString()
        assertFalse(VektorLogSynergyEngine.isVektorLogEncryptedVault(plaintextWithMention))

        // Real VektorLog v2 envelope decrypts cleanly
        assertTrue(VektorLogSynergyEngine.isVektorLogEncryptedVault(vaultV2Json))
        assertNull(VektorLogSynergyEngine.decryptVektorLogVault(vaultV2Json, "WrongPassword".toCharArray()))
        val decryptedV2 = VektorLogSynergyEngine.decryptVektorLogVault(vaultV2Json, pass)
        assertNotNull("Must decrypt real VektorLog aadVersion=2 vault", decryptedV2)

        // Tampering with createdAtUtc header in v2 vault MUST fail GCM AAD authentication
        val tamperedV2 = JSONObject(vaultV2Json).put("createdAtUtc", "2099-01-01T00:00:00Z").toString()
        assertNull("Header tamper must fail GCM tag verification", VektorLogSynergyEngine.decryptVektorLogVault(tamperedV2, pass))

        // Legacy v1 vault still decrypts cleanly
        val decryptedV1 = VektorLogSynergyEngine.decryptVektorLogVault(vaultV1Json, pass)
        assertNotNull("Must keep backwards compatibility with legacy v1 vault", decryptedV1)

        val imported = VektorLogSynergyEngine.importVektorLogBackupJson(
            decryptedV2!!,
            today = LocalDate.of(2026, 6, 15),
            zoneId = ZoneOffset.UTC,
            encryptedSource = true
        )
        assertNotNull(imported)
        assertEquals(1, imported!!.importedWorkouts)
        assertTrue(imported.encryptedSource)
    }

    @Test
    fun `stale VektorLog load decays CTL and ATL forward to today and Health Connect rMSSD-only HRV does not pollute RHR`() {
        val importDay = LocalDate.of(2026, 6, 1)
        val tenDaysLater = LocalDate.of(2026, 6, 11)
        val staleLoad = listOf(
            com.vitallog.health.data.local.ExternalLoadEntity(
                dateIso = importDay.toString(),
                dailyLoad = 160f,
                ctlFitness = 40f,
                atlFatigue = 68f, // ACWR was 1.70 (OVERREACHING) on June 1
                tsbForm = -28f,
                acwrRatio = 1.70f,
                updatedAtMs = 1000L
            )
        )
        val couplingLater = VektorLogSynergyEngine.analyzeCoupling(
            externalLoadDays = staleLoad,
            hrvSessions = emptyList(),
            hrvZScore = 0.6f,
            rhrDeltaBpm = 0f,
            illnessWarningActive = false,
            today = tenDaysLater,
            zoneId = ZoneOffset.UTC
        )
        // After 10 rest days: ATL decays exp(-10/7)=0.24 -> ~16.3, CTL decays exp(-10/42)=0.79 -> ~31.5 -> ACWR ~0.52 (Fresh/Peak!)
        assertTrue("ATL should decay sharply after 10 rest days, got ${couplingLater.atlFatigue}", couplingLater.atlFatigue < 20f)
        assertTrue("CTL should decay slower than ATL, got ${couplingLater.ctlFitness}", couplingLater.ctlFitness > 28f)
        assertTrue("ACWR must drop well below 1.0 after 10 rest days, got ${couplingLater.acwrRatio}", couplingLater.acwrRatio < 0.7f)
        assertEquals(CouplingQuadrant.PEAK_SUPERCOMPENSATION, couplingLater.quadrant)

        // Health Connect rMSSD-only HRV (meanHrBpm = 0f) must NOT produce a fake RHR reading
        val nowMs = tenDaysLater.atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val hcHrvOnly = listOf(
            HrvSessionEntity(
                timestampMs = nowMs,
                durationSec = 60,
                meanHrBpm = 0f,
                minHrBpm = 0f,
                maxHrBpm = 0f,
                rmssdMs = 64f,
                lnRmssd = ln(64.0).toFloat(),
                sdnnMs = 80f,
                pnn50Pct = 29f,
                sd1Ms = 45f,
                sd2Ms = 99f,
                baevskyStressIndex = 93f,
                dfaAlpha1 = 1.0f,
                lfPowerMs2 = 0f,
                hfPowerMs2 = 0f,
                lfHfRatio = 0f,
                respirationRateBpm = 0f,
                artifactPct = 0f,
                sampleCount = 0
            )
        )
        val report = RecoveryReadinessEngine.evaluate(
            hrvSessions = hcHrvOnly,
            vitals = emptyList(),
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            nowMs = nowMs,
            today = tenDaysLater,
            zoneId = ZoneOffset.UTC
        )
        assertNull("rMSSD-only Health Connect session must leave latestRhrBpm null instead of fabricating 60 or 0 bpm", report.latestRhrBpm)
        assertFalse("RHR factor must be omitted when no real HR exists", report.factors.any { it.key == "RHR" })
    }

    @Test
    fun `illness early-warning radar triggers on suppressed HRV + elevated RHR + fever and prescribes rest`() {
        val today = LocalDate.of(2026, 6, 15)
        val nowMs = today.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val dayMs = 86_400_000L

        // 20 days of healthy baseline: rMSSD ~65ms, RHR ~54 bpm, Temp ~36.5 C
        val hrvList = (1..20).map { d ->
            val rmssd = 63f + (d % 5) * 1.5f
            HrvSessionEntity(
                timestampMs = nowMs - d * dayMs,
                durationSec = 60,
                meanHrBpm = 54f,
                minHrBpm = 49f,
                maxHrBpm = 62f,
                rmssdMs = rmssd,
                lnRmssd = ln(rmssd.toDouble()).toFloat(),
                sdnnMs = 75f,
                pnn50Pct = 35f,
                sd1Ms = 45f,
                sd2Ms = 95f,
                baevskyStressIndex = 75f,
                dfaAlpha1 = 1.0f,
                lfPowerMs2 = 700f,
                hfPowerMs2 = 1100f,
                lfHfRatio = 0.64f,
                respirationRateBpm = 13f,
                artifactPct = 0f,
                sampleCount = 60
            )
        }.toMutableList()

        // Today: sharp HRV drop to 24ms, RHR spike to 68 bpm!
        hrvList.add(
            hrvList.first().copy(
                timestampMs = nowMs,
                meanHrBpm = 68f,
                rmssdMs = 24f,
                lnRmssd = ln(24.0).toFloat()
            )
        )

        val vitals = listOf(
            VitalMeasurementEntity(timestampMs = nowMs - dayMs, type = VitalType.BODY_TEMP, primaryValue = 36.5f, unit = "°C"),
            VitalMeasurementEntity(timestampMs = nowMs, type = VitalType.BODY_TEMP, primaryValue = 37.9f, unit = "°C"),
            VitalMeasurementEntity(timestampMs = nowMs, type = VitalType.SPO2, primaryValue = 93f, unit = "%")
        )
        val sleep = listOf(
            SleepLogEntity(startTimeMs = nowMs - 8 * 3_600_000L, endTimeMs = nowMs - 3_600_000L, totalSleepMin = 390, deepMin = 55, remMin = 65, lightMin = 270, awakeMin = 30)
        )

        val report = RecoveryReadinessEngine.evaluate(
            hrvSessions = hrvList,
            vitals = vitals,
            sleepLogs = sleep,
            externalLoadDays = emptyList(),
            nowMs = nowMs,
            today = today,
            zoneId = ZoneOffset.UTC
        )

        assertTrue(report.hasEnoughData)
        assertTrue(report.symptomRadar.warningActive)
        assertEquals(2, report.symptomRadar.severityLevel)
        assertTrue("HRV_SUPPRESSED" in report.symptomRadar.triggers)
        assertTrue("RHR_ELEVATED" in report.symptomRadar.triggers)
        assertTrue("TEMP_ELEVATED" in report.symptomRadar.triggers)
        assertTrue("SPO2_DROP" in report.symptomRadar.triggers)
        assertEquals(CouplingQuadrant.NON_TRAINING_STRESSOR, report.coupling.quadrant)
        assertEquals(TrainingPrescription.FULL_REST_AND_MONITOR, report.coupling.prescription)
        assertTrue("Readiness should be low under illness alert, got ${report.readinessScore}", report.readinessScore < 45)
        assertTrue(report.tier == ReadinessTier.STRAINED || report.tier == ReadinessTier.RECOVERY_NEEDED)
    }

    @Test
    fun `empty history returns clean zeroed readiness report without errors`() {
        val report = RecoveryReadinessEngine.evaluate(emptyList(), emptyList(), emptyList(), emptyList())
        assertFalse(report.hasEnoughData)
        assertEquals(0, report.readinessScore)
        assertFalse(report.symptomRadar.warningActive)
    }

    private fun createMockVektorLogVaultV2(plaintextJson: String, passphrase: CharArray): String {
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val iter = 10_000
        val createdAtUtc = "2026-06-15T08:00:00Z"
        val spec = PBEKeySpec(passphrase, salt, iter, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(plaintextJson.toByteArray(StandardCharsets.UTF_8)) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val aad = "VEKTORLOG_VAULT_V1|PBKDF2WithHmacSHA256|$iter|AES-256-GCM|GZIP|$createdAtUtc"
        cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        val ct = cipher.doFinal(bos.toByteArray())
        val b64 = Base64.getEncoder()
        return JSONObject()
            .put("format", "VEKTORLOG_VAULT_V1")
            .put("aadVersion", 2)
            .put("kdf", "PBKDF2WithHmacSHA256")
            .put("iterations", iter)
            .put("cipher", "AES-256-GCM")
            .put("compression", "GZIP")
            .put("createdAtUtc", createdAtUtc)
            .put("saltB64", b64.encodeToString(salt))
            .put("ivB64", b64.encodeToString(iv))
            .put("ciphertextB64", b64.encodeToString(ct))
            .toString()
    }

    private fun createMockVektorLogVaultV1(plaintextJson: String, passphrase: CharArray): String {
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val spec = PBEKeySpec(passphrase, salt, 10_000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(plaintextJson.toByteArray(StandardCharsets.UTF_8)) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("VEKTORLOG_VAULT_V1|AES-256-GCM|GZIP".toByteArray(StandardCharsets.UTF_8))
        val ct = cipher.doFinal(bos.toByteArray())
        val b64 = Base64.getEncoder()
        return JSONObject()
            .put("format", "VEKTORLOG_VAULT_V1")
            .put("iterations", 10_000)
            .put("saltB64", b64.encodeToString(salt))
            .put("ivB64", b64.encodeToString(iv))
            .put("ciphertextB64", b64.encodeToString(ct))
            .toString()
    }
}
