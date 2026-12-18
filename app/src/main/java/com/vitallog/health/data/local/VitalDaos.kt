package com.vitallog.health.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.vitallog.health.data.model.VitalType
import kotlinx.coroutines.flow.Flow

@Dao
interface HrvSessionDao {
    @Query("SELECT * FROM hrv_sessions ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<HrvSessionEntity>>

    @Query("SELECT * FROM hrv_sessions ORDER BY timestampMs DESC")
    suspend fun getAll(): List<HrvSessionEntity>

    @Query("SELECT * FROM hrv_sessions WHERE timestampMs >= :sinceMs ORDER BY timestampMs ASC")
    suspend fun getSince(sinceMs: Long): List<HrvSessionEntity>

    @Query("SELECT * FROM hrv_sessions ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLatest(): HrvSessionEntity?

    @Query("SELECT COUNT(*) FROM hrv_sessions WHERE externalId = :externalId")
    suspend fun countByExternalId(externalId: String): Int

    @Query("SELECT COUNT(*) FROM hrv_sessions WHERE ABS(timestampMs - :timestampMs) <= :windowMs")
    suspend fun countNearTimestamp(timestampMs: Long, windowMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: HrvSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<HrvSessionEntity>)

    @Query("DELETE FROM hrv_sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM hrv_sessions")
    suspend fun deleteAll()
}

@Dao
interface VitalMeasurementDao {
    @Query("SELECT * FROM vital_measurements ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<VitalMeasurementEntity>>

    @Query("SELECT * FROM vital_measurements WHERE type = :type ORDER BY timestampMs DESC")
    fun observeByType(type: VitalType): Flow<List<VitalMeasurementEntity>>

    @Query("SELECT * FROM vital_measurements ORDER BY timestampMs DESC")
    suspend fun getAll(): List<VitalMeasurementEntity>

    @Query("SELECT * FROM vital_measurements WHERE type = :type ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLatestByType(type: VitalType): VitalMeasurementEntity?

    @Query("SELECT COUNT(*) FROM vital_measurements WHERE externalId = :externalId")
    suspend fun countByExternalId(externalId: String): Int

    @Query("SELECT COUNT(*) FROM vital_measurements WHERE type = :type AND ABS(timestampMs - :timestampMs) <= :windowMs")
    suspend fun countNearTimestamp(type: VitalType, timestampMs: Long, windowMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: VitalMeasurementEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<VitalMeasurementEntity>)

    @Query("DELETE FROM vital_measurements WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM vital_measurements")
    suspend fun deleteAll()
}

@Dao
interface SleepLogDao {
    @Query("SELECT * FROM sleep_logs ORDER BY endTimeMs DESC")
    fun observeAll(): Flow<List<SleepLogEntity>>

    @Query("SELECT * FROM sleep_logs ORDER BY endTimeMs DESC")
    suspend fun getAll(): List<SleepLogEntity>

    @Query("SELECT * FROM sleep_logs ORDER BY endTimeMs DESC LIMIT 1")
    suspend fun getLatest(): SleepLogEntity?

    @Query("SELECT COUNT(*) FROM sleep_logs WHERE externalId = :externalId")
    suspend fun countByExternalId(externalId: String): Int

    @Query("SELECT COUNT(*) FROM sleep_logs WHERE ABS(endTimeMs - :endTimeMs) <= :windowMs")
    suspend fun countNearEndTime(endTimeMs: Long, windowMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: SleepLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<SleepLogEntity>)

    @Query("DELETE FROM sleep_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM sleep_logs")
    suspend fun deleteAll()
}

@Dao
interface ExternalLoadDao {
    @Query("SELECT * FROM external_load_days ORDER BY dateIso DESC")
    fun observeAll(): Flow<List<ExternalLoadEntity>>

    @Query("SELECT * FROM external_load_days ORDER BY dateIso ASC")
    suspend fun getAllAsc(): List<ExternalLoadEntity>

    @Query("SELECT * FROM external_load_days ORDER BY dateIso DESC LIMIT 1")
    suspend fun getLatest(): ExternalLoadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ExternalLoadEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<ExternalLoadEntity>)

    @Query("DELETE FROM external_load_days")
    suspend fun deleteAll()
}

@Dao
interface MedicationDao {
    @Query("SELECT * FROM medications ORDER BY active DESC, name ASC")
    fun observeAll(): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications ORDER BY active DESC, name ASC")
    suspend fun getAll(): List<MedicationEntity>

    @Query("SELECT * FROM medication_dose_logs ORDER BY takenAtMs DESC")
    fun observeAllDoseLogs(): Flow<List<MedicationDoseLogEntity>>

    @Query("SELECT * FROM medication_dose_logs ORDER BY takenAtMs DESC")
    suspend fun getAllDoseLogs(): List<MedicationDoseLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedication(med: MedicationEntity): Long

    @Update
    suspend fun updateMedication(med: MedicationEntity)

    @Query("DELETE FROM medications WHERE id = :id")
    suspend fun deleteMedicationById(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDoseLog(log: MedicationDoseLogEntity): Long

    @Query("DELETE FROM medication_dose_logs")
    suspend fun deleteAllDoseLogs()

    @Query("DELETE FROM medications")
    suspend fun deleteAllMedications()
}

@Dao
interface LabResultDao {
    @Query("SELECT * FROM lab_results ORDER BY testedAtMs DESC")
    fun observeAll(): Flow<List<LabResultEntity>>

    @Query("SELECT * FROM lab_results ORDER BY testedAtMs DESC")
    suspend fun getAll(): List<LabResultEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(lab: LabResultEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(labs: List<LabResultEntity>)

    @Query("DELETE FROM lab_results WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM lab_results")
    suspend fun deleteAll()
}

@Dao
interface MedicalVaultDao {
    @Query("SELECT * FROM medical_vault_items ORDER BY id ASC")
    fun observeAllAsc(): Flow<List<MedicalVaultItemEntity>>

    @Query("SELECT * FROM medical_vault_items ORDER BY id ASC")
    suspend fun getAllAsc(): List<MedicalVaultItemEntity>

    @Query("SELECT * FROM medical_vault_items ORDER BY id DESC LIMIT 1")
    suspend fun getLastInserted(): MedicalVaultItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: MedicalVaultItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<MedicalVaultItemEntity>)

    @Query("DELETE FROM medical_vault_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM medical_vault_items")
    suspend fun deleteAll()
}

@Dao
interface FlightExposureDao {
    @Query("SELECT * FROM flight_exposures ORDER BY endTimeMs DESC")
    fun observeAll(): Flow<List<FlightExposureEntity>>

    @Query("SELECT * FROM flight_exposures ORDER BY endTimeMs DESC")
    suspend fun getAll(): List<FlightExposureEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(flights: List<FlightExposureEntity>)

    @Query("DELETE FROM flight_exposures WHERE source = :source")
    suspend fun deleteBySource(source: com.vitallog.health.data.model.DataSourceType)

    @Query("DELETE FROM flight_exposures")
    suspend fun deleteAll()
}
