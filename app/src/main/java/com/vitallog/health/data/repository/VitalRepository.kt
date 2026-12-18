package com.vitallog.health.data.repository

import androidx.room.withTransaction
import com.vitallog.health.data.healthconnect.HealthConnectManager
import com.vitallog.health.data.healthconnect.HealthConnectSyncOutcome
import com.vitallog.health.data.local.ExternalLoadEntity
import com.vitallog.health.data.local.FlightExposureEntity
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.local.LabResultEntity
import com.vitallog.health.data.local.MedicalVaultItemEntity
import com.vitallog.health.data.local.MedicationDoseLogEntity
import com.vitallog.health.data.local.MedicationEntity
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VaultFieldCipher
import com.vitallog.health.data.local.VitalLogDatabase
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.BodyPosture
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.HrvProtocol
import com.vitallog.health.data.model.MedicalVaultCategory
import com.vitallog.health.data.model.VitalType
import com.vitallog.health.data.prefs.SettingsRepository
import com.vitallog.health.domain.ClinicalExportEngine
import com.vitallog.health.domain.ExportDocument
import com.vitallog.health.domain.FlightLogParseOutcome
import com.vitallog.health.domain.FlightLogSynergyEngine
import com.vitallog.health.domain.HrvAnalysisResult
import com.vitallog.health.domain.MedicalVaultCryptoEngine
import com.vitallog.health.domain.VaultDecryptOutcome
import com.vitallog.health.domain.VektorLogImportResult
import com.vitallog.health.domain.VektorLogSynergyEngine
import com.vitallog.health.domain.VitalBackupSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ln

class VitalRepository(
    val db: VitalLogDatabase,
    private val settingsRepository: SettingsRepository,
    val healthConnectManager: HealthConnectManager,
    private val vaultFieldCipher: VaultFieldCipher? = null
) {
    val hrvSessionsFlow: Flow<List<HrvSessionEntity>> = db.hrvSessionDao().observeAll()
    val vitalsFlow: Flow<List<VitalMeasurementEntity>> = db.vitalMeasurementDao().observeAll()
    val sleepLogsFlow: Flow<List<SleepLogEntity>> = db.sleepLogDao().observeAll()
    val externalLoadFlow: Flow<List<ExternalLoadEntity>> = db.externalLoadDao().observeAll()
    val flightExposuresFlow: Flow<List<FlightExposureEntity>> = db.flightExposureDao().observeAll()
    val medicationsFlow: Flow<List<MedicationEntity>> = db.medicationDao().observeAll()
    val doseLogsFlow: Flow<List<MedicationDoseLogEntity>> = db.medicationDao().observeAllDoseLogs()
    val labResultsFlow: Flow<List<LabResultEntity>> = db.labResultDao().observeAll()
    val vaultItemsAscFlow: Flow<List<MedicalVaultItemEntity>> =
        db.medicalVaultDao().observeAllAsc().map { list -> list.map(::decryptVaultItem) }

    private fun encryptVaultItem(item: MedicalVaultItemEntity): MedicalVaultItemEntity =
        vaultFieldCipher?.encryptItem(item) ?: item

    private fun decryptVaultItem(item: MedicalVaultItemEntity): MedicalVaultItemEntity =
        vaultFieldCipher?.decryptItem(item) ?: item

    suspend fun saveHrvAnalysis(
        result: HrvAnalysisResult,
        protocol: HrvProtocol,
        posture: BodyPosture,
        source: DataSourceType,
        deviceName: String,
        notes: String = "",
        pushToHealthConnect: Boolean = true
    ): Long {
        val rrJson = JSONArray().apply {
            result.cleanedRrMs.take(600).forEach { put(Math.round(it * 10.0) / 10.0) }
        }.toString()

        val entity = HrvSessionEntity(
            timestampMs = System.currentTimeMillis(),
            durationSec = result.durationSec,
            protocol = protocol,
            posture = posture,
            source = source,
            deviceName = deviceName,
            meanHrBpm = result.meanHrBpm,
            minHrBpm = result.minHrBpm,
            maxHrBpm = result.maxHrBpm,
            rmssdMs = result.rmssdMs,
            lnRmssd = result.lnRmssd,
            sdnnMs = result.sdnnMs,
            pnn50Pct = result.pnn50Pct,
            sd1Ms = result.sd1Ms,
            sd2Ms = result.sd2Ms,
            baevskyStressIndex = result.baevskyStressIndex,
            dfaAlpha1 = result.dfaAlpha1,
            lfPowerMs2 = result.spectral.lfPowerMs2,
            hfPowerMs2 = result.spectral.hfPowerMs2,
            lfHfRatio = result.spectral.lfHfRatio,
            respirationRateBpm = result.spectral.edrBreathsPerMin,
            artifactPct = result.artifactPct,
            sampleCount = result.sampleCount,
            rrIntervalsJson = rrJson,
            notes = notes
        )
        val id = db.hrvSessionDao().insert(entity)
        if (pushToHealthConnect && source != DataSourceType.SIMULATOR) {
            healthConnectManager.writeHrvSession(entity)
        }
        return id
    }

    suspend fun deleteHrvSession(id: Long) = db.hrvSessionDao().deleteById(id)

    suspend fun saveVital(
        type: VitalType,
        primaryValue: Float,
        secondaryValue: Float? = null,
        tertiaryValue: Float? = null,
        unit: String,
        source: DataSourceType = DataSourceType.MANUAL,
        deviceName: String = "",
        flagIrregular: Boolean = false,
        contextTag: String = "",
        notes: String = "",
        timestampMs: Long = System.currentTimeMillis(),
        pushToHealthConnect: Boolean = true
    ): Long {
        val entity = VitalMeasurementEntity(
            timestampMs = timestampMs,
            type = type,
            primaryValue = primaryValue,
            secondaryValue = secondaryValue,
            tertiaryValue = tertiaryValue,
            unit = unit,
            source = source,
            deviceName = deviceName,
            flagIrregular = flagIrregular,
            contextTag = contextTag,
            notes = notes
        )
        val id = db.vitalMeasurementDao().insert(entity)
        if (pushToHealthConnect && source != DataSourceType.SIMULATOR) {
            healthConnectManager.writeVitalMeasurement(entity)
        }
        return id
    }

    suspend fun deleteVital(id: Long) = db.vitalMeasurementDao().deleteById(id)

    suspend fun saveSleepLog(
        startTimeMs: Long,
        endTimeMs: Long,
        totalSleepMin: Int,
        deepMin: Int,
        remMin: Int,
        lightMin: Int,
        awakeMin: Int,
        avgHrBpm: Float? = null,
        minSpo2Pct: Float? = null,
        source: DataSourceType = DataSourceType.MANUAL,
        notes: String = "",
        pushToHealthConnect: Boolean = true
    ): Long {
        val entity = SleepLogEntity(
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs,
            totalSleepMin = totalSleepMin,
            deepMin = deepMin,
            remMin = remMin,
            lightMin = lightMin,
            awakeMin = awakeMin,
            avgHrBpm = avgHrBpm,
            minSpo2Pct = minSpo2Pct,
            source = source,
            notes = notes
        )
        val id = db.sleepLogDao().insert(entity)
        if (pushToHealthConnect && source != DataSourceType.SIMULATOR) {
            healthConnectManager.writeSleepLog(entity.copy(id = id))
        }
        return id
    }

    suspend fun deleteSleepLog(id: Long) = db.sleepLogDao().deleteById(id)

    suspend fun saveManualExternalLoad(
        date: LocalDate,
        dailyLoad: Float,
        distanceMeters: Double = 0.0,
        activeMinutes: Int = 0
    ) {
        val existing = db.externalLoadDao().getAllAsc()
        val updated = VektorLogSynergyEngine.recomputeWithDailyOverride(
            existingDays = existing,
            date = date,
            dailyLoad = dailyLoad,
            distanceMeters = distanceMeters,
            activeMinutes = activeMinutes,
            source = DataSourceType.MANUAL
        )
        db.externalLoadDao().upsertAll(updated)
    }

    suspend fun importVektorLogContent(
        rawContent: String,
        passphrase: CharArray? = null
    ): VektorLogImportResult? {
        val encrypted = VektorLogSynergyEngine.isVektorLogEncryptedVault(rawContent)
        val plainJson = if (encrypted) {
            if (passphrase == null || passphrase.isEmpty()) return null
            VektorLogSynergyEngine.decryptVektorLogVault(rawContent, passphrase) ?: return null
        } else {
            rawContent
        }
        val parsed = VektorLogSynergyEngine.importVektorLogBackupJson(
            rawJson = plainJson,
            encryptedSource = encrypted
        ) ?: return null
        if (parsed.dailyLoadDays.isNotEmpty()) {
            db.externalLoadDao().upsertAll(parsed.dailyLoadDays)
            settingsRepository.markVektorLogImported()
        }
        return parsed
    }

    suspend fun importFlightLogJson(rawJson: String): FlightLogParseOutcome {
        val nowMs = System.currentTimeMillis()
        val outcome = FlightLogSynergyEngine.parseFlightLogBackupJson(rawJson, importedAtMs = nowMs)
        if (outcome is FlightLogParseOutcome.Success) {
            val allPersisted = db.withTransaction {
                db.flightExposureDao().deleteBySource(DataSourceType.SIMULATOR)
                db.flightExposureDao().upsertAll(outcome.flights)
                db.flightExposureDao().getAll()
            }
            settingsRepository.markFlightLogImported(nowMs)
            val persisted12m = FlightLogSynergyEngine.computeRadiationLedger(allPersisted, nowMs = nowMs).rolling12mMicroSv
            return outcome.copy(persistedRolling12mMicroSv = persisted12m)
        }
        return outcome
    }

    suspend fun importDemoFlightLog(): FlightLogParseOutcome.Success {
        val nowMs = System.currentTimeMillis()
        val demoFlights = FlightLogSynergyEngine.createDemoFlights(nowMs)
        db.withTransaction {
            db.flightExposureDao().deleteBySource(DataSourceType.SIMULATOR)
            db.flightExposureDao().upsertAll(demoFlights)
        }
        settingsRepository.markFlightLogImported(nowMs)
        return FlightLogParseOutcome.Success(flights = demoFlights)
    }

    suspend fun clearFlightLogExposures() {
        db.flightExposureDao().deleteAll()
        settingsRepository.clearFlightLogImportTimestamp()
    }

    suspend fun addMedication(
        name: String,
        dosage: String,
        scheduleText: String,
        prescribedBy: String = "",
        notes: String = ""
    ): Long = db.medicationDao().insertMedication(
        MedicationEntity(
            name = name.trim(),
            dosage = dosage.trim(),
            scheduleText = scheduleText.trim(),
            active = true,
            prescribedBy = prescribedBy.trim(),
            notes = notes.trim(),
            createdAtMs = System.currentTimeMillis()
        )
    )

    suspend fun toggleMedicationActive(med: MedicationEntity) {
        db.medicationDao().updateMedication(med.copy(active = !med.active))
    }

    suspend fun deleteMedication(id: Long) = db.medicationDao().deleteMedicationById(id)

    suspend fun logMedicationDose(medicationId: Long, skipped: Boolean = false, note: String = "") {
        db.medicationDao().insertDoseLog(
            MedicationDoseLogEntity(
                medicationId = medicationId,
                takenAtMs = System.currentTimeMillis(),
                skipped = skipped,
                note = note
            )
        )
    }

    suspend fun addLabResult(
        biomarkerCode: String,
        displayName: String,
        value: Float,
        unit: String,
        refLow: Float?,
        refHigh: Float?,
        labName: String = "",
        notes: String = "",
        testedAtMs: Long = System.currentTimeMillis()
    ): Long = db.labResultDao().insert(
        LabResultEntity(
            testedAtMs = testedAtMs,
            biomarkerCode = biomarkerCode.trim().uppercase(),
            displayName = displayName.trim(),
            value = value,
            unit = unit.trim(),
            refLow = refLow,
            refHigh = refHigh,
            labName = labName.trim(),
            notes = notes.trim()
        )
    )

    suspend fun deleteLabResult(id: Long) = db.labResultDao().deleteById(id)

    /**
     * Appends a new record to the tamper-evident SHA-256 hash-chained Medical Vault,
     * computing the chain hash over canonical plaintext fields and encrypting sensitive fields at rest.
     */
    suspend fun addMedicalVaultItem(
        category: MedicalVaultCategory,
        title: String,
        details: String,
        severityOrStatus: String = "",
        issuerOrClinic: String = ""
    ): Long = db.withTransaction {
        val last = db.medicalVaultDao().getLastInserted()
        val prevHash = last?.recordHashSha256?.ifBlank { MedicalVaultCryptoEngine.GENESIS_HASH }
            ?: MedicalVaultCryptoEngine.GENESIS_HASH
        val draftPlain = MedicalVaultItemEntity(
            recordedAtMs = System.currentTimeMillis(),
            category = category,
            title = title.trim(),
            details = details.trim(),
            severityOrStatus = severityOrStatus.trim(),
            issuerOrClinic = issuerOrClinic.trim(),
            previousHashSha256 = prevHash
        )
        val sealedHash = MedicalVaultCryptoEngine.computeVaultRecordHash(draftPlain, prevHash)
        val encrypted = encryptVaultItem(draftPlain.copy(recordHashSha256 = sealedHash))
        db.medicalVaultDao().insert(encrypted)
    }

    /**
     * Atomically deletes an item and cleanly re-seals the remaining vault hash chain
     * (recomputing SHA-256 over decrypted plaintext and re-encrypting at rest).
     */
    suspend fun deleteMedicalVaultItemAndReseal(id: Long) {
        db.withTransaction {
            db.medicalVaultDao().deleteById(id)
            val remainingPlain = db.medicalVaultDao().getAllAsc().map(::decryptVaultItem)
            val resealed = resealAndEncryptVaultChain(remainingPlain)
            db.medicalVaultDao().deleteAll()
            if (resealed.isNotEmpty()) db.medicalVaultDao().insertAll(resealed)
        }
    }

    private fun resealAndEncryptVaultChain(itemsPlainAsc: List<MedicalVaultItemEntity>): List<MedicalVaultItemEntity> {
        var prev = MedicalVaultCryptoEngine.GENESIS_HASH
        return itemsPlainAsc.map { item ->
            val clean = item.copy(id = 0L)
            val h = MedicalVaultCryptoEngine.computeVaultRecordHash(clean, prev)
            val sealedPlain = clean.copy(previousHashSha256 = prev, recordHashSha256 = h)
            prev = h
            encryptVaultItem(sealedPlain)
        }
    }

    suspend fun syncHealthConnect(lookbackDays: Long = 30L): HealthConnectSyncOutcome {
        val outcome = healthConnectManager.syncFromHealthConnect(db, lookbackDays)
        if (outcome.errorMessage == null && outcome.grantedPermissionsCount > 0) {
            settingsRepository.markHealthConnectSynced()
        }
        return outcome
    }

    suspend fun buildEncryptedVaultBackup(passphrase: CharArray): ExportDocument {
        val settings = settingsRepository.getSnapshot()
        val snapshot = VitalBackupSnapshot(
            hrvSessions = db.hrvSessionDao().getAll(),
            vitals = db.vitalMeasurementDao().getAll(),
            sleepLogs = db.sleepLogDao().getAll(),
            externalLoadDays = db.externalLoadDao().getAllAsc(),
            medications = db.medicationDao().getAll(),
            doseLogs = db.medicationDao().getAllDoseLogs(),
            labResults = db.labResultDao().getAll(),
            vaultItems = db.medicalVaultDao().getAllAsc().map(::decryptVaultItem),
            flightExposures = db.flightExposureDao().getAll(),
            bloodType = settings.bloodType,
            iceName = settings.iceContactName,
            icePhone = settings.iceContactPhone,
            iceAllergies = settings.iceAllergiesSummary,
            iceConditions = settings.iceMedicalConditions
        )
        val plain = ClinicalExportEngine.serializeFullBackupJson(snapshot)
        val doc = MedicalVaultCryptoEngine.encryptMedicalVault(plain, passphrase)
        settingsRepository.markVaultExported()
        return doc
    }

    /**
     * Atomically and idempotently restores an AES-256-GCM `.vitalvault.json` backup across all 8 tables,
     * deduplicating existing records, remapping medication dose-log foreign keys, and re-encrypting vault items at rest.
     */
    suspend fun restoreEncryptedVaultBackup(vaultJson: String, passphrase: CharArray): VaultDecryptOutcome {
        val outcome = MedicalVaultCryptoEngine.decryptMedicalVault(vaultJson, passphrase)
        if (outcome is VaultDecryptOutcome.Success) {
            val snap = ClinicalExportEngine.parseFullBackupJson(outcome.plaintextJson)
                ?: return VaultDecryptOutcome.Failure(
                    com.vitallog.health.domain.VaultCryptoError.INVALID_FORMAT,
                    "Invalid VitalLog backup payload"
                )

            db.withTransaction {
                val existingHrv = db.hrvSessionDao().getAll()
                val newHrv = filterNewHrvSessions(existingHrv, snap.hrvSessions)
                if (newHrv.isNotEmpty()) db.hrvSessionDao().insertAll(newHrv)

                val existingVitals = db.vitalMeasurementDao().getAll()
                val newVitals = filterNewVitals(existingVitals, snap.vitals)
                if (newVitals.isNotEmpty()) db.vitalMeasurementDao().insertAll(newVitals)

                val existingSleep = db.sleepLogDao().getAll()
                val newSleep = filterNewSleepLogs(existingSleep, snap.sleepLogs)
                if (newSleep.isNotEmpty()) db.sleepLogDao().insertAll(newSleep)

                if (snap.externalLoadDays.isNotEmpty()) {
                    db.externalLoadDao().upsertAll(snap.externalLoadDays)
                }

                if (snap.flightExposures.isNotEmpty()) {
                    db.flightExposureDao().upsertAll(snap.flightExposures)
                }

                // Deduplicate medications and map backup medication ID -> local DB medication ID
                val existingMeds = db.medicationDao().getAll().toMutableList()
                val medIdMap = HashMap<Long, Long>()
                for (med in snap.medications) {
                    val existingMatch = existingMeds.firstOrNull {
                        it.name.equals(med.name, ignoreCase = true) &&
                            it.dosage.equals(med.dosage, ignoreCase = true) &&
                            it.scheduleText.equals(med.scheduleText, ignoreCase = true)
                    }
                    val targetId = if (existingMatch != null) {
                        existingMatch.id
                    } else {
                        val insertedId = db.medicationDao().insertMedication(med.copy(id = 0L))
                        existingMeds.add(med.copy(id = insertedId))
                        insertedId
                    }
                    if (med.id > 0L) medIdMap[med.id] = targetId
                }

                // Restore medication dose logs with remapped medicationId + deduplication
                if (snap.doseLogs.isNotEmpty()) {
                    val existingDoses = db.medicationDao().getAllDoseLogs()
                    val existingDoseKeys = existingDoses.map { Triple(it.medicationId, it.takenAtMs, it.skipped) }.toHashSet()
                    for (dose in snap.doseLogs) {
                        val mappedMedId = medIdMap[dose.medicationId]
                            ?: existingMeds.firstOrNull { it.id == dose.medicationId }?.id
                            ?: continue
                        val key = Triple(mappedMedId, dose.takenAtMs, dose.skipped)
                        if (existingDoseKeys.add(key)) {
                            db.medicationDao().insertDoseLog(
                                dose.copy(id = 0L, medicationId = mappedMedId)
                            )
                        }
                    }
                }

                val existingLabs = db.labResultDao().getAll()
                val newLabs = filterNewLabs(existingLabs, snap.labResults)
                if (newLabs.isNotEmpty()) db.labResultDao().insertAll(newLabs)

                if (snap.vaultItems.isNotEmpty()) {
                    val existingPlain = db.medicalVaultDao().getAllAsc().map(::decryptVaultItem)
                    val mergedPlain = mergeUniqueVaultItems(existingPlain, snap.vaultItems)
                    val resealedEncrypted = resealAndEncryptVaultChain(mergedPlain)
                    db.medicalVaultDao().deleteAll()
                    if (resealedEncrypted.isNotEmpty()) db.medicalVaultDao().insertAll(resealedEncrypted)
                }
            }

            if (snap.bloodType.isNotBlank() || snap.iceName.isNotBlank() ||
                snap.iceAllergies.isNotBlank() || snap.iceConditions.isNotBlank()
            ) {
                val cur = settingsRepository.getSnapshot()
                settingsRepository.setIceProfile(
                    bloodType = snap.bloodType.ifBlank { cur.bloodType },
                    contactName = snap.iceName.ifBlank { cur.iceContactName },
                    contactPhone = snap.icePhone.ifBlank { cur.iceContactPhone },
                    allergies = snap.iceAllergies.ifBlank { cur.iceAllergiesSummary },
                    conditions = snap.iceConditions.ifBlank { cur.iceMedicalConditions },
                    organDonor = cur.iceOrganDonor
                )
            }
        }
        return outcome
    }

    companion object {
        internal fun filterNewHrvSessions(
            existing: List<HrvSessionEntity>,
            incoming: List<HrvSessionEntity>
        ): List<HrvSessionEntity> {
            val out = mutableListOf<HrvSessionEntity>()
            val combined = existing.toMutableList()
            for (cand in incoming) {
                val dup = combined.any {
                    it.timestampMs == cand.timestampMs &&
                        it.durationSec == cand.durationSec &&
                        abs(it.rmssdMs - cand.rmssdMs) < 0.05f
                }
                if (!dup) {
                    val clean = cand.copy(id = 0L)
                    out.add(clean)
                    combined.add(clean)
                }
            }
            return out
        }

        internal fun filterNewVitals(
            existing: List<VitalMeasurementEntity>,
            incoming: List<VitalMeasurementEntity>
        ): List<VitalMeasurementEntity> {
            val out = mutableListOf<VitalMeasurementEntity>()
            val combined = existing.toMutableList()
            for (cand in incoming) {
                val dup = combined.any {
                    it.type == cand.type &&
                        it.timestampMs == cand.timestampMs &&
                        abs(it.primaryValue - cand.primaryValue) < 0.01f &&
                        ((it.secondaryValue == null && cand.secondaryValue == null) ||
                            (it.secondaryValue != null && cand.secondaryValue != null && abs(it.secondaryValue - cand.secondaryValue) < 0.01f))
                }
                if (!dup) {
                    val clean = cand.copy(id = 0L)
                    out.add(clean)
                    combined.add(clean)
                }
            }
            return out
        }

        internal fun filterNewSleepLogs(
            existing: List<SleepLogEntity>,
            incoming: List<SleepLogEntity>
        ): List<SleepLogEntity> {
            val out = mutableListOf<SleepLogEntity>()
            val combined = existing.toMutableList()
            for (cand in incoming) {
                val dup = combined.any {
                    it.startTimeMs == cand.startTimeMs &&
                        it.endTimeMs == cand.endTimeMs &&
                        it.totalSleepMin == cand.totalSleepMin
                }
                if (!dup) {
                    val clean = cand.copy(id = 0L)
                    out.add(clean)
                    combined.add(clean)
                }
            }
            return out
        }

        internal fun filterNewLabs(
            existing: List<LabResultEntity>,
            incoming: List<LabResultEntity>
        ): List<LabResultEntity> {
            val out = mutableListOf<LabResultEntity>()
            val combined = existing.toMutableList()
            for (cand in incoming) {
                val dup = combined.any {
                    it.testedAtMs == cand.testedAtMs &&
                        it.biomarkerCode.equals(cand.biomarkerCode, ignoreCase = true) &&
                        abs(it.value - cand.value) < 0.005f
                }
                if (!dup) {
                    val clean = cand.copy(id = 0L)
                    out.add(clean)
                    combined.add(clean)
                }
            }
            return out
        }

        internal fun mergeUniqueVaultItems(
            existingPlain: List<MedicalVaultItemEntity>,
            incomingPlain: List<MedicalVaultItemEntity>
        ): List<MedicalVaultItemEntity> {
            val merged = existingPlain.toMutableList()
            for (cand in incomingPlain) {
                val dup = merged.any {
                    it.recordedAtMs == cand.recordedAtMs &&
                        it.category == cand.category &&
                        it.title == cand.title &&
                        it.details == cand.details
                }
                if (!dup) merged.add(cand)
            }
            return merged
        }
    }

    /**
     * Seeds realistic 14-day local demo data ONLY when explicitly triggered by the user from Settings.
     */
    suspend fun seedDemoClinicalHistory() {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)

        val rmssdCurve = listOf(56f, 61f, 52f, 48f, 64f, 68f, 59f, 54f, 62f, 66f, 71f, 63f, 65f, 69f)
        val rhrCurve = listOf(56f, 54f, 57f, 59f, 53f, 52f, 55f, 57f, 54f, 53f, 51f, 54f, 53f, 52f)
        val loadCurve = listOf(65f, 0f, 95f, 78f, 0f, 45f, 88f, 110f, 0f, 60f, 52f, 85f, 35f, 58f)

        val hrvList = rmssdCurve.mapIndexed { i, rmssd ->
            val ts = now - (13 - i) * dayMs - 3_600_000L
            HrvSessionEntity(
                timestampMs = ts,
                durationSec = 60,
                protocol = HrvProtocol.MORNING_READINESS,
                posture = BodyPosture.SUPINE,
                source = DataSourceType.SIMULATOR,
                deviceName = "Polar H10 (Demo)",
                meanHrBpm = rhrCurve[i],
                minHrBpm = rhrCurve[i] - 6f,
                maxHrBpm = rhrCurve[i] + 8f,
                rmssdMs = rmssd,
                lnRmssd = ln(rmssd.toDouble()).toFloat(),
                sdnnMs = rmssd * 1.24f,
                pnn50Pct = (rmssd * 0.55f).coerceIn(10f, 75f),
                sd1Ms = rmssd / 1.4142f,
                sd2Ms = rmssd * 1.52f,
                baevskyStressIndex = (5600f / rmssd).coerceIn(45f, 260f),
                dfaAlpha1 = 0.94f + (i % 3) * 0.04f,
                lfPowerMs2 = 720f + i * 18f,
                hfPowerMs2 = 980f + rmssd * 8f,
                lfHfRatio = 0.72f,
                respirationRateBpm = 12.8f,
                artifactPct = 0.5f,
                sampleCount = 58
            )
        }
        db.hrvSessionDao().insertAll(hrvList)

        val vitals = mutableListOf<VitalMeasurementEntity>()
        for (i in 0 until 7) {
            val dayDate = today.minusDays((6 - i).toLong())
            val bpHour = if (i % 2 == 0) 8 else 20
            val bpTs = dayDate.atTime(bpHour, 15).atZone(zone).toInstant().toEpochMilli().coerceAtMost(now)
            val morningTs = dayDate.atTime(7, 30).atZone(zone).toInstant().toEpochMilli().coerceAtMost(now)
            vitals.add(
                VitalMeasurementEntity(
                    timestampMs = bpTs,
                    type = VitalType.BLOOD_PRESSURE,
                    primaryValue = 117f + (i % 3) * 2f,
                    secondaryValue = 74f + (i % 2) * 2f,
                    tertiaryValue = 54f + (i % 3),
                    unit = "mmHg",
                    source = DataSourceType.SIMULATOR,
                    deviceName = "BLE BP 0x1810 (Demo)"
                )
            )
            vitals.add(
                VitalMeasurementEntity(
                    timestampMs = morningTs,
                    type = VitalType.WEIGHT,
                    primaryValue = 76.8f - i * 0.08f,
                    unit = "kg",
                    source = DataSourceType.SIMULATOR,
                    deviceName = "BLE Scale 0x181D (Demo)"
                )
            )
            vitals.add(
                VitalMeasurementEntity(
                    timestampMs = morningTs,
                    type = VitalType.SPO2,
                    primaryValue = if (i == 3) 97f else 98f,
                    tertiaryValue = 54f,
                    unit = "%",
                    source = DataSourceType.SIMULATOR,
                    deviceName = "BLE Oximeter 0x1822 (Demo)"
                )
            )
            vitals.add(
                VitalMeasurementEntity(
                    timestampMs = morningTs,
                    type = VitalType.BODY_TEMP,
                    primaryValue = 36.5f + (i % 3) * 0.08f,
                    unit = "°C",
                    source = DataSourceType.SIMULATOR,
                    deviceName = "BLE Thermo 0x1809 (Demo)"
                )
            )
        }
        db.vitalMeasurementDao().insertAll(vitals)

        val sleeps = (0 until 7).map { i ->
            val wakeDate = today.minusDays((6 - i).toLong())
            val end = wakeDate.atTime(7, (i % 3) * 10).atZone(zone).toInstant().toEpochMilli().coerceAtMost(now)
            val total = 445 + (i % 4) * 18
            val start = end - (total + 22) * 60_000L
            SleepLogEntity(
                startTimeMs = start,
                endTimeMs = end,
                totalSleepMin = total,
                deepMin = (total * 0.21f).toInt(),
                remMin = (total * 0.23f).toInt(),
                lightMin = (total * 0.56f).toInt(),
                awakeMin = 22,
                avgHrBpm = 53f,
                minSpo2Pct = 95f,
                source = DataSourceType.SIMULATOR
            )
        }
        db.sleepLogDao().insertAll(sleeps)

        var loadSeries = emptyList<ExternalLoadEntity>()
        loadCurve.forEachIndexed { i, load ->
            loadSeries = VektorLogSynergyEngine.recomputeWithDailyOverride(
                existingDays = loadSeries,
                date = today.minusDays((13 - i).toLong()),
                dailyLoad = load,
                distanceMeters = if (load > 0f) load * 120.0 else 0.0,
                activeMinutes = if (load > 0f) (load * 0.75f).toInt() else 0,
                source = DataSourceType.VEKTORLOG_IMPORT,
                today = today
            )
        }
        db.externalLoadDao().upsertAll(loadSeries)

        addLabResult("VIT_D", "Vitamin D (25-OH)", 46f, "ng/mL", 30f, 80f, "Central Lab")
        addLabResult("FERRITIN", "Ferritin", 94f, "µg/L", 30f, 300f, "Central Lab")
        addLabResult("HBA1C", "HbA1c", 5.1f, "%", 4.0f, 5.6f, "Central Lab")
        addLabResult("HS_CRP", "hs-CRP", 0.4f, "mg/L", 0.0f, 1.0f, "Central Lab")
        addLabResult("GLUCOSE_FAST", "Fasting Glucose", 4.9f, "mmol/L", 3.9f, 5.5f, "Central Lab")
        addLabResult("INSULIN_FAST", "Fasting Insulin", 5.4f, "mIU/L", 2.0f, 10.0f, "Central Lab")
        addLabResult("CHOL_TOTAL", "Total Cholesterol", 4.7f, "mmol/L", 3.1f, 5.2f, "Central Lab")
        addLabResult("HDL", "HDL Cholesterol", 1.6f, "mmol/L", 1.0f, 2.5f, "Central Lab")
        addLabResult("TRIGLYCERIDES", "Triglycerides", 0.95f, "mmol/L", 0.0f, 1.7f, "Central Lab")
        addMedication("Vitamin D3 + K2", "2000 IU", "Daily · 08:00", notes = "With breakfast")
        addMedication("Magnesium Glycinate", "300 mg", "Evening · 21:30", notes = "Sleep & HRV support")
        addMedicalVaultItem(
            category = MedicalVaultCategory.VACCINATION,
            title = "Tick-Borne Encephalitis (TBE) Booster",
            details = "3-year booster dose completed. Next booster due in 3 years.",
            severityOrStatus = "Up to date",
            issuerOrClinic = "Primary Clinic"
        )
    }
}
