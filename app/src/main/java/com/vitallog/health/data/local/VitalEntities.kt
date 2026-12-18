package com.vitallog.health.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.vitallog.health.data.model.BodyPosture
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.HrvProtocol
import com.vitallog.health.data.model.MedicalVaultCategory
import com.vitallog.health.data.model.VitalType

@Entity(
    tableName = "hrv_sessions",
    indices = [Index(value = ["timestampMs"])]
)
data class HrvSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val durationSec: Int,
    val protocol: HrvProtocol = HrvProtocol.MORNING_READINESS,
    val posture: BodyPosture = BodyPosture.SUPINE,
    val source: DataSourceType = DataSourceType.BLE_SENSOR,
    val deviceName: String = "",
    val meanHrBpm: Float,
    val minHrBpm: Float,
    val maxHrBpm: Float,
    val rmssdMs: Float,
    val lnRmssd: Float,
    val sdnnMs: Float,
    val pnn50Pct: Float,
    val sd1Ms: Float,
    val sd2Ms: Float,
    val baevskyStressIndex: Float,
    val dfaAlpha1: Float,
    val lfPowerMs2: Float,
    val hfPowerMs2: Float,
    val lfHfRatio: Float,
    val respirationRateBpm: Float,
    val artifactPct: Float,
    val sampleCount: Int,
    val rrIntervalsJson: String = "[]",
    val notes: String = "",
    val externalId: String? = null
)

@Entity(
    tableName = "vital_measurements",
    indices = [
        Index(value = ["type", "timestampMs"]),
        Index(value = ["timestampMs"])
    ]
)
data class VitalMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val type: VitalType,
    val primaryValue: Float,
    val secondaryValue: Float? = null,
    val tertiaryValue: Float? = null,
    val unit: String,
    val source: DataSourceType = DataSourceType.MANUAL,
    val deviceName: String = "",
    val flagIrregular: Boolean = false,
    val contextTag: String = "",
    val notes: String = "",
    val externalId: String? = null
)

@Entity(
    tableName = "sleep_logs",
    indices = [Index(value = ["endTimeMs"])]
)
data class SleepLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val totalSleepMin: Int,
    val deepMin: Int = 0,
    val remMin: Int = 0,
    val lightMin: Int = 0,
    val awakeMin: Int = 0,
    val avgHrBpm: Float? = null,
    val minSpo2Pct: Float? = null,
    val source: DataSourceType = DataSourceType.MANUAL,
    val notes: String = "",
    val externalId: String? = null
)

@Entity(
    tableName = "external_load_days",
    indices = [Index(value = ["dateIso"], unique = true)]
)
data class ExternalLoadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dateIso: String,
    val dailyLoad: Float,
    val ctlFitness: Float,
    val atlFatigue: Float,
    val tsbForm: Float,
    val acwrRatio: Float,
    val distanceMeters: Double = 0.0,
    val activeDurationMin: Int = 0,
    val sessionCount: Int = 0,
    val source: DataSourceType = DataSourceType.VEKTORLOG_IMPORT,
    val updatedAtMs: Long
)

@Entity(tableName = "medications")
data class MedicationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val dosage: String,
    val scheduleText: String,
    val active: Boolean = true,
    val prescribedBy: String = "",
    val notes: String = "",
    val createdAtMs: Long
)

@Entity(
    tableName = "medication_dose_logs",
    foreignKeys = [
        ForeignKey(
            entity = MedicationEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["medicationId"]),
        Index(value = ["takenAtMs"])
    ]
)
data class MedicationDoseLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val medicationId: Long,
    val takenAtMs: Long,
    val skipped: Boolean = false,
    val note: String = ""
)

@Entity(
    tableName = "lab_results",
    indices = [
        Index(value = ["biomarkerCode", "testedAtMs"]),
        Index(value = ["testedAtMs"])
    ]
)
data class LabResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val testedAtMs: Long,
    val biomarkerCode: String,
    val displayName: String,
    val value: Float,
    val unit: String,
    val refLow: Float? = null,
    val refHigh: Float? = null,
    val labName: String = "",
    val notes: String = ""
)

@Entity(
    tableName = "medical_vault_items",
    indices = [Index(value = ["category", "recordedAtMs"])]
)
data class MedicalVaultItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val recordedAtMs: Long,
    val category: MedicalVaultCategory,
    val title: String,
    val details: String,
    val severityOrStatus: String = "",
    val issuerOrClinic: String = "",
    val previousHashSha256: String = "",
    val recordHashSha256: String = ""
)

@Entity(
    tableName = "flight_exposures",
    indices = [
        Index(value = ["endTimeMs"]),
        Index(value = ["flightKey"], unique = true)
    ]
)
data class FlightExposureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val flightKey: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val originIata: String = "",
    val destIata: String = "",
    val aircraftCode: String = "",
    val distanceFlownM: Double = 0.0,
    val maxCabinAltitudeM: Double = 0.0,
    val minCabinPressureHpa: Double = 0.0,
    val cosmicDoseMicroSv: Double = 0.0,
    val timezoneDeltaHours: Double = 0.0,
    val maxTurbulenceG: Float = 1.0f,
    val source: DataSourceType = DataSourceType.FLIGHTLOG_IMPORT,
    val importedAtMs: Long = 0L
)
