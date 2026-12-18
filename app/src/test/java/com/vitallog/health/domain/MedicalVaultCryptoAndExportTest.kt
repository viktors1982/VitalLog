package com.vitallog.health.domain

import com.vitallog.health.AppLockSessionController
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.local.LabResultEntity
import com.vitallog.health.data.local.MedicalVaultItemEntity
import com.vitallog.health.data.local.MedicationDoseLogEntity
import com.vitallog.health.data.local.MedicationEntity
import com.vitallog.health.data.local.RawKeyVaultFieldCipher
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.MedicalVaultCategory
import com.vitallog.health.data.model.VitalType
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.data.repository.VitalRepository
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

class MedicalVaultCryptoAndExportTest {

    @Test
    fun `AES-256-GCM vitalvault encrypt-decrypt round-trip succeeds and rejects wrong key or tampered bytes`() {
        val sampleSnap = VitalBackupSnapshot(
            hrvSessions = listOf(
                HrvSessionEntity(
                    timestampMs = 1_750_000_000_000L,
                    durationSec = 60,
                    meanHrBpm = 56f,
                    minHrBpm = 50f,
                    maxHrBpm = 64f,
                    rmssdMs = 62f,
                    lnRmssd = 4.12f,
                    sdnnMs = 74f,
                    pnn50Pct = 34f,
                    sd1Ms = 43.8f,
                    sd2Ms = 95f,
                    baevskyStressIndex = 80f,
                    dfaAlpha1 = 0.98f,
                    lfPowerMs2 = 640f,
                    hfPowerMs2 = 980f,
                    lfHfRatio = 0.65f,
                    respirationRateBpm = 13.5f,
                    artifactPct = 0.5f,
                    sampleCount = 58
                )
            ),
            vitals = listOf(
                VitalMeasurementEntity(
                    timestampMs = 1_750_000_000_000L,
                    type = VitalType.BLOOD_PRESSURE,
                    primaryValue = 118f,
                    secondaryValue = 76f,
                    unit = "mmHg"
                )
            ),
            sleepLogs = emptyList(),
            externalLoadDays = emptyList(),
            medications = listOf(
                MedicationEntity(id = 42L, name = "Magnesium", dosage = "300 mg", scheduleText = "21:30", createdAtMs = 1_750_000_000_000L)
            ),
            doseLogs = listOf(
                MedicationDoseLogEntity(medicationId = 42L, takenAtMs = 1_750_000_500_000L, skipped = false, note = "After dinner")
            ),
            labResults = listOf(
                LabResultEntity(testedAtMs = 1_750_000_000_000L, biomarkerCode = "VIT_D", displayName = "Vitamin D", value = 52f, unit = "ng/mL")
            ),
            vaultItems = emptyList(),
            bloodType = "O+",
            iceName = "Anna Ozola",
            icePhone = "+37120000000",
            iceAllergies = "Penicillin"
        )

        val plainJson = ClinicalExportEngine.serializeFullBackupJson(sampleSnap)
        val pass = "MedicalVault#2026!".toCharArray()
        assertEquals(PassphraseStrength.STRONG, MedicalVaultCryptoEngine.evaluatePassphraseStrength(String(pass)))

        val doc = MedicalVaultCryptoEngine.encryptMedicalVault(plainJson, pass, iterations = 15_000)
        assertTrue(doc.fileName.endsWith(".vitalvault.json"))
        assertTrue(MedicalVaultCryptoEngine.isEncryptedVitalVault(doc.content))
        assertFalse("Plaintext medical details must never leak into ciphertext", doc.content.contains("Penicillin"))

        // Correct passphrase decrypts losslessly
        val ok = MedicalVaultCryptoEngine.decryptMedicalVault(doc.content, pass)
        assertTrue(ok is VaultDecryptOutcome.Success)
        val restored = ClinicalExportEngine.parseFullBackupJson((ok as VaultDecryptOutcome.Success).plaintextJson)
        assertNotNull(restored)
        assertEquals("O+", restored!!.bloodType)
        assertEquals("Penicillin", restored.iceAllergies)
        assertEquals(1, restored.hrvSessions.size)
        assertEquals(1, restored.vitals.size)
        assertEquals(1, restored.medications.size)
        assertEquals(42L, restored.medications.first().id)
        assertEquals(1, restored.doseLogs.size)
        assertEquals(42L, restored.doseLogs.first().medicationId)
        assertEquals("After dinner", restored.doseLogs.first().note)
        assertEquals(1, restored.labResults.size)

        // Header tampering (createdAtUtc) MUST fail GCM AAD v2 authentication
        val headerTampered = JSONObject(doc.content).put("createdAtUtc", "2099-01-01T00:00:00Z").toString()
        val headerFail = MedicalVaultCryptoEngine.decryptMedicalVault(headerTampered, pass)
        assertTrue(headerFail is VaultDecryptOutcome.Failure)
        assertEquals(VaultCryptoError.WRONG_PASSWORD_OR_TAMPERED, (headerFail as VaultDecryptOutcome.Failure).error)

        // Wrong password fails with WRONG_PASSWORD_OR_TAMPERED
        val wrong = MedicalVaultCryptoEngine.decryptMedicalVault(doc.content, "WrongKey123!".toCharArray())
        assertTrue(wrong is VaultDecryptOutcome.Failure)
        assertEquals(VaultCryptoError.WRONG_PASSWORD_OR_TAMPERED, (wrong as VaultDecryptOutcome.Failure).error)

        // Single-character tamper in ciphertext fails GCM authentication tag immediately
        val env = JSONObject(doc.content)
        val ct = env.getString("ciphertextB64")
        val flippedChar = if (ct[4] == 'A') 'B' else 'A'
        env.put("ciphertextB64", ct.substring(0, 4) + flippedChar + ct.substring(5))
        val tampered = MedicalVaultCryptoEngine.decryptMedicalVault(env.toString(), pass)
        assertTrue(tampered is VaultDecryptOutcome.Failure)
        assertEquals(VaultCryptoError.WRONG_PASSWORD_OR_TAMPERED, (tampered as VaultDecryptOutcome.Failure).error)

        // Empty password rejected cleanly
        val emptyPw = MedicalVaultCryptoEngine.decryptMedicalVault(doc.content, CharArray(0))
        assertEquals(VaultCryptoError.EMPTY_PASSWORD, (emptyPw as VaultDecryptOutcome.Failure).error)
    }

    @Test
    fun `field cipher encrypt-decrypt and SHA-256 tamper-evident vault record chain detect modifications`() {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val enc = MedicalVaultCryptoEngine.encryptField("Diagnosis: Mild seasonal rhinitis", key)
        assertTrue(enc.startsWith("v1:"))
        assertEquals("Diagnosis: Mild seasonal rhinitis", MedicalVaultCryptoEngine.decryptField(enc, key))
        val wrongKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        assertNull(MedicalVaultCryptoEngine.decryptField(enc, wrongKey))

        // Build 3-record SHA-256 hash chain
        val r1Base = MedicalVaultItemEntity(id = 1, recordedAtMs = 1000L, category = MedicalVaultCategory.ALLERGY, title = "Penicillin", details = "Rash")
        val h1 = MedicalVaultCryptoEngine.computeVaultRecordHash(r1Base, MedicalVaultCryptoEngine.GENESIS_HASH)
        val r1 = r1Base.copy(previousHashSha256 = MedicalVaultCryptoEngine.GENESIS_HASH, recordHashSha256 = h1)

        val r2Base = MedicalVaultItemEntity(id = 2, recordedAtMs = 2000L, category = MedicalVaultCategory.VACCINATION, title = "TBE", details = "Booster")
        val h2 = MedicalVaultCryptoEngine.computeVaultRecordHash(r2Base, h1)
        val r2 = r2Base.copy(previousHashSha256 = h1, recordHashSha256 = h2)

        val okReport = MedicalVaultCryptoEngine.verifyRecordChain(listOf(r1, r2))
        assertTrue(okReport.valid)
        assertEquals(2, okReport.totalRecords)

        // Tamper with r1 details -> chain must fail at record 1!
        val tamperedReport = MedicalVaultCryptoEngine.verifyRecordChain(listOf(r1.copy(details = "None"), r2))
        assertFalse(tamperedReport.valid)
        assertEquals(1L, tamperedReport.brokenRecordId)

        // Length-prefixed canonicalization must prevent pipe delimiter boundary collisions
        val colA = MedicalVaultItemEntity(id = 10, recordedAtMs = 5000L, category = MedicalVaultCategory.CLINICAL_NOTE, title = "A|B", details = "C")
        val colB = MedicalVaultItemEntity(id = 10, recordedAtMs = 5000L, category = MedicalVaultCategory.CLINICAL_NOTE, title = "A", details = "B|C")
        assertNotEquals(
            MedicalVaultCryptoEngine.computeVaultRecordHash(colA, MedicalVaultCryptoEngine.GENESIS_HASH),
            MedicalVaultCryptoEngine.computeVaultRecordHash(colB, MedicalVaultCryptoEngine.GENESIS_HASH)
        )

        // At-rest VaultFieldCipher encrypts sensitive columns and transparently decrypts for SHA-256 verification
        val atRestCipher = RawKeyVaultFieldCipher(key)
        val encryptedR1 = atRestCipher.encryptItem(r1)
        assertFalse("Ciphertext must not leak plaintext allergy", encryptedR1.title.contains("Penicillin"))
        assertTrue(MedicalVaultCryptoEngine.isEncryptedField(encryptedR1.title))
        val decryptedR1 = atRestCipher.decryptItem(encryptedR1)
        assertEquals("Penicillin", decryptedR1.title)
        assertEquals("Rash", decryptedR1.details)
        assertTrue(MedicalVaultCryptoEngine.verifyRecordChain(listOf(decryptedR1)).valid)
        // Legacy unencrypted row passes through transparently
        assertEquals("Legacy Note", atRestCipher.decrypt("Legacy Note"))
    }

    @Test
    fun `idempotent restore deduplication, bounded stream reader, FHIR BP components, CSV injection guard, and AppLockSessionController work`() {
        // Bounded stream reader enforces maxBytes limit
        val payload = "A".repeat(200).toByteArray(StandardCharsets.UTF_8)
        assertNull(MedicalVaultCryptoEngine.readBoundedVaultText(ByteArrayInputStream(payload), maxBytes = 100))
        assertEquals(200, MedicalVaultCryptoEngine.readBoundedVaultText(ByteArrayInputStream(payload), maxBytes = 256)?.length)

        // Idempotent restore filters out exact duplicates across HRV, Vitals, Sleep, Labs, and Vault items
        val now = 1_750_000_000_000L
        val h1 = HrvSessionEntity(
            id = 1, timestampMs = now, durationSec = 60, meanHrBpm = 56f, minHrBpm = 50f, maxHrBpm = 62f,
            rmssdMs = 60f, lnRmssd = 4.09f, sdnnMs = 70f, pnn50Pct = 30f, sd1Ms = 42f, sd2Ms = 88f,
            baevskyStressIndex = 80f, dfaAlpha1 = 1.0f, lfPowerMs2 = 500f, hfPowerMs2 = 800f, lfHfRatio = 0.62f,
            respirationRateBpm = 13f, artifactPct = 0f, sampleCount = 60
        )
        assertTrue(VitalRepository.filterNewHrvSessions(listOf(h1), listOf(h1.copy(id = 0))).isEmpty())
        assertEquals(1, VitalRepository.filterNewHrvSessions(listOf(h1), listOf(h1.copy(id = 0, timestampMs = now + 60_000L))).size)

        val v1 = VitalMeasurementEntity(id = 1, timestampMs = now, type = VitalType.BLOOD_PRESSURE, primaryValue = 122f, secondaryValue = 78f, unit = "mmHg", notes = "=SUM(A1:A2)")
        assertTrue(VitalRepository.filterNewVitals(listOf(v1), listOf(v1.copy(id = 0))).isEmpty())

        val s1 = SleepLogEntity(id = 1, startTimeMs = now - 28_800_000L, endTimeMs = now, totalSleepMin = 450)
        assertTrue(VitalRepository.filterNewSleepLogs(listOf(s1), listOf(s1.copy(id = 0))).isEmpty())

        val lab1 = LabResultEntity(id = 1, testedAtMs = now, biomarkerCode = "VIT_D", displayName = "Vitamin D", value = 50f, unit = "ng/mL")
        assertTrue(VitalRepository.filterNewLabs(listOf(lab1), listOf(lab1.copy(id = 0))).isEmpty())

        val vault1 = MedicalVaultItemEntity(id = 1, recordedAtMs = now, category = MedicalVaultCategory.ALLERGY, title = "Latex", details = "Contact rash")
        assertEquals(1, VitalRepository.mergeUniqueVaultItems(listOf(vault1), listOf(vault1.copy(id = 0))).size)

        // FHIR R4 BP uses LOINC component array (8480-6 systolic / 8462-4 diastolic) & CSV neutralizes '=SUM(...)'
        val fhir = JSONObject(ClinicalExportEngine.exportFhirBundleJson(listOf(v1), emptyList(), emptyList(), emptyList()).content)
        val bpRes = fhir.getJSONArray("entry").getJSONObject(0).getJSONObject("resource")
        assertEquals(2, bpRes.getJSONArray("component").length())
        val csv = ClinicalExportEngine.exportVitalsCsv(listOf(v1), emptyList()).content
        assertTrue("CSV formula injection must be neutralized with leading apostrophe", csv.contains("'=SUM(A1:A2)"))

        // AppLockSessionController lifecycle: cold start locks, first-time PIN setup does NOT kick user out, timeout relocks
        val coldLocked = AppLockSessionController()
        coldLocked.onFirstSettingsLoaded(appLockEnabled = true, hasPin = true)
        assertTrue(coldLocked.isLocked.value)
        coldLocked.unlock()
        assertFalse(coldLocked.isLocked.value)
        coldLocked.onBackgrounded(nowMs = 10_000L)
        coldLocked.onForegrounded(appLockEnabled = true, hasPin = true, timeoutSeconds = 60, nowMs = 30_000L)
        assertFalse("Returning before timeout must stay unlocked", coldLocked.isLocked.value)
        coldLocked.onBackgrounded(nowMs = 40_000L)
        coldLocked.onForegrounded(appLockEnabled = true, hasPin = true, timeoutSeconds = 60, nowMs = 120_000L)
        assertTrue("Returning after timeout must relock", coldLocked.isLocked.value)

        val firstTimePin = AppLockSessionController()
        firstTimePin.onFirstSettingsLoaded(appLockEnabled = false, hasPin = false)
        assertFalse(firstTimePin.isLocked.value)
        // User enables PIN in Settings -> must NOT immediately lock them out
        firstTimePin.onFirstSettingsLoaded(appLockEnabled = true, hasPin = true)
        assertFalse("Enabling PIN for first time must not immediately lock user out", firstTimePin.isLocked.value)
    }

    @Test
    fun `PBKDF2 PIN lock enforces format, constant-time verify, brute-force exponential lockout, and background relock`() {
        assertFalse(AppSecurityLockEngine.isValidPinFormat("123"))
        assertFalse(AppSecurityLockEngine.isValidPinFormat("12ab"))
        assertTrue(AppSecurityLockEngine.isValidPinFormat("482910"))

        val stored = AppSecurityLockEngine.hashPin("482910", iterations = 15_000)
        assertTrue(AppSecurityLockEngine.verifyPin("482910", stored))
        assertFalse(AppSecurityLockEngine.verifyPin("000000", stored))

        var fails = 0
        var lockedUntil = 0L
        val now = 1_750_000_000_000L
        repeat(5) {
            val out = AppSecurityLockEngine.evaluatePinAttempt("999999", stored, fails, lockedUntil, now)
            assertFalse(out.unlocked)
            fails = out.failedAttempts
            lockedUntil = out.lockedUntilEpochMs
        }
        assertEquals(5, fails)
        assertEquals(now + 30_000L, lockedUntil)

        // Even correct PIN is rejected during active cooldown
        val duringLock = AppSecurityLockEngine.evaluatePinAttempt("482910", stored, fails, lockedUntil, now + 10_000L)
        assertFalse(duringLock.unlocked)
        assertEquals(20, duringLock.remainingCooldownSec)

        // After cooldown expires, correct PIN unlocks and resets counters
        val afterLock = AppSecurityLockEngine.evaluatePinAttempt("482910", stored, fails, lockedUntil, now + 31_000L)
        assertTrue(afterLock.unlocked)
        assertEquals(0, afterLock.failedAttempts)

        // Background auto-lock timeout
        assertFalse(AppSecurityLockEngine.shouldRelockAfterBackground(true, true, 1000L, 30_000L, timeoutSeconds = 60))
        assertTrue(AppSecurityLockEngine.shouldRelockAfterBackground(true, true, 1000L, 65_000L, timeoutSeconds = 60))
    }

    @Test
    fun `physician markdown, FHIR R4 bundle, CSV export, and 7-check security audit produce valid outputs`() {
        val now = 1_750_000_000_000L
        val settings = VitalLogSettings(
            flagSecureEnabled = true,
            appLockEnabled = true,
            appLockPinHash = "pbkdf2_sha256\$10000\$abc\$def",
            bloodType = "A+",
            iceContactName = "Janis",
            lastVaultExportMs = now - 86_400_000L
        )
        val audit = ClinicalExportEngine.evaluateSecurityAudit(
            hasZeroInternetPermission = true,
            settings = settings,
            vaultChainValid = true,
            nowMs = now
        )
        assertEquals(100, audit.score0to100)
        assertEquals(7, audit.checks.size)

        val vitals = listOf(VitalMeasurementEntity(timestampMs = now, type = VitalType.SPO2, primaryValue = 98f, unit = "%"))
        val meds = listOf(MedicationEntity(name = "Vit D", dosage = "2000 IU", scheduleText = "Morning", createdAtMs = now))
        val fhir = ClinicalExportEngine.exportFhirBundleJson(vitals, emptyList(), meds, emptyList())
        val fhirObj = JSONObject(fhir.content)
        assertEquals("Bundle", fhirObj.getString("resourceType"))
        assertEquals(2, fhirObj.getJSONArray("entry").length())

        val csv = ClinicalExportEngine.exportVitalsCsv(vitals, emptyList())
        assertTrue(csv.content.contains("SPO2"))
        assertTrue(csv.content.contains("98.00"))

        val readiness = RecoveryReadinessEngine.evaluate(emptyList(), vitals, emptyList(), emptyList(), nowMs = now)
        val md = ClinicalExportEngine.exportPhysicianMarkdownReport(readiness, null, null, null, meds, emptyList(), emptyList(), settings)
        assertTrue(md.content.contains("0 INTERNET"))
        assertTrue(md.content.contains("Vit D"))
    }
}
