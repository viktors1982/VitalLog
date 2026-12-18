package com.vitallog.health.data.healthconnect

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VitalLogDatabase
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.VitalType
import com.vitallog.health.domain.ParsedExternalWorkout
import com.vitallog.health.domain.VektorLogSynergyEngine
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.reflect.KClass

enum class HealthConnectAvailability {
    AVAILABLE,
    PROVIDER_UPDATE_REQUIRED,
    UNAVAILABLE
}

data class HealthConnectSyncOutcome(
    val availability: HealthConnectAvailability,
    val grantedPermissionsCount: Int,
    val totalPermissionsCount: Int,
    val importedHrvCount: Int = 0,
    val importedVitalsCount: Int = 0,
    val importedSleepCount: Int = 0,
    val importedExerciseDays: Int = 0,
    val exportedCount: Int = 0,
    val errorMessage: String? = null
)

/**
 * 100% Local On-Device Android Health Connect (`androidx.health.connect:connect-client:1.1.0`) Manager.
 *
 * Operates completely offline (0 INTERNET permission):
 * - Android 14–16 (API 34–36): talks directly to the OS built-in Health Connect framework.
 * - Android 9–13 (API 28–33): talks to the local Health Connect provider app if installed.
 * - Android 8.0–8.1 (API 26–27) / non-GMS: cleanly degrades to UNAVAILABLE while keeping BLE & Vault 100% functional.
 */
class HealthConnectManager(private val context: Context) {

    companion object {
        private const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"
        private const val MAX_PAGINATION_PAGES = 20

        val REQUIRED_PERMISSIONS: Set<String> = setOf(
            HealthPermission.getWritePermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class),
            HealthPermission.getWritePermission(RestingHeartRateRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getReadPermission(OxygenSaturationRecord::class),
            HealthPermission.getWritePermission(OxygenSaturationRecord::class),
            HealthPermission.getReadPermission(BloodPressureRecord::class),
            HealthPermission.getWritePermission(BloodPressureRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class),
            HealthPermission.getWritePermission(WeightRecord::class),
            HealthPermission.getReadPermission(BodyTemperatureRecord::class),
            HealthPermission.getWritePermission(BodyTemperatureRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getWritePermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RespiratoryRateRecord::class),
            HealthPermission.getWritePermission(RespiratoryRateRecord::class),
            HealthPermission.getReadPermission(ExerciseSessionRecord::class)
        )
    }

    fun checkAvailability(): HealthConnectAvailability {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return HealthConnectAvailability.UNAVAILABLE
        }
        return runCatching {
            when (HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE)) {
                HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                    HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED
                else -> HealthConnectAvailability.UNAVAILABLE
            }
        }.getOrDefault(HealthConnectAvailability.UNAVAILABLE)
    }

    private fun getClientOrNull(): HealthConnectClient? {
        if (checkAvailability() != HealthConnectAvailability.AVAILABLE) return null
        return runCatching { HealthConnectClient.getOrCreate(context) }.getOrNull()
    }

    suspend fun getGrantedPermissions(): Set<String> {
        val client = getClientOrNull() ?: return emptySet()
        return runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
    }

    /**
     * Imports last [lookbackDays] of local Health Connect records into VitalLog's Room database
     * with timestamp & externalId deduplication.
     */
    suspend fun syncFromHealthConnect(
        db: VitalLogDatabase,
        lookbackDays: Long = 30L
    ): HealthConnectSyncOutcome {
        val avail = checkAvailability()
        if (avail != HealthConnectAvailability.AVAILABLE) {
            return HealthConnectSyncOutcome(
                availability = avail,
                grantedPermissionsCount = 0,
                totalPermissionsCount = REQUIRED_PERMISSIONS.size
            )
        }
        val client = getClientOrNull() ?: return HealthConnectSyncOutcome(
            availability = HealthConnectAvailability.UNAVAILABLE,
            grantedPermissionsCount = 0,
            totalPermissionsCount = REQUIRED_PERMISSIONS.size
        )

        val granted = getGrantedPermissions()
        val end = Instant.now()
        val start = end.minusSeconds(lookbackDays * 86_400L)
        val range = TimeRangeFilter.between(start, end)

        val ownPackage = context.packageName
        var hrvImported = 0
        var vitalsImported = 0
        var sleepImported = 0
        var exerciseDaysImported = 0

        try {
            // 1. HRV rMSSD (paginated, skips VitalLog's own written records; leaves meanHrBpm = 0f so RHR isn't fabricated)
            if (HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class) in granted) {
                val records = readAllRecords(client, HeartRateVariabilityRmssdRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    val ts = r.time.toEpochMilli()
                    val extId = "hc_hrv_${r.metadata.id}"
                    if (db.hrvSessionDao().countByExternalId(extId) > 0 ||
                        db.hrvSessionDao().countNearTimestamp(ts, 120_000L) > 0
                    ) continue
                    val rmssd = r.heartRateVariabilityMillis.toFloat().coerceIn(1f, 350f)
                    val lnVal = ln(rmssd.toDouble().coerceAtLeast(1.0)).toFloat()
                    db.hrvSessionDao().insert(
                        HrvSessionEntity(
                            timestampMs = ts,
                            durationSec = 60,
                            source = DataSourceType.HEALTH_CONNECT,
                            deviceName = r.metadata.dataOrigin.packageName,
                            meanHrBpm = 0f,
                            minHrBpm = 0f,
                            maxHrBpm = 0f,
                            rmssdMs = rmssd,
                            lnRmssd = lnVal,
                            sdnnMs = rmssd * 1.25f,
                            pnn50Pct = (rmssd / 2.2f).coerceIn(0f, 85f),
                            sd1Ms = (rmssd / 1.4142f),
                            sd2Ms = rmssd * 1.55f,
                            baevskyStressIndex = (6000f / rmssd.coerceAtLeast(10f)).coerceIn(25f, 900f),
                            dfaAlpha1 = 1.0f,
                            lfPowerMs2 = 0f,
                            hfPowerMs2 = 0f,
                            lfHfRatio = 0f,
                            respirationRateBpm = 0f,
                            artifactPct = 0f,
                            sampleCount = 0,
                            externalId = extId
                        )
                    )
                    hrvImported++
                }
            }

            // 2. Resting Heart Rate
            if (HealthPermission.getReadPermission(RestingHeartRateRecord::class) in granted) {
                val records = readAllRecords(client, RestingHeartRateRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    vitalsImported += insertVitalIfNew(
                        db = db,
                        timestampMs = r.time.toEpochMilli(),
                        type = VitalType.RESTING_HR,
                        primary = r.beatsPerMinute.toFloat(),
                        unit = "bpm",
                        device = r.metadata.dataOrigin.packageName,
                        extId = "hc_rhr_${r.metadata.id}"
                    )
                }
            }

            // 3. Oxygen Saturation (SpO2)
            if (HealthPermission.getReadPermission(OxygenSaturationRecord::class) in granted) {
                val records = readAllRecords(client, OxygenSaturationRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    vitalsImported += insertVitalIfNew(
                        db = db,
                        timestampMs = r.time.toEpochMilli(),
                        type = VitalType.SPO2,
                        primary = r.percentage.value.toFloat(),
                        unit = "%",
                        device = r.metadata.dataOrigin.packageName,
                        extId = "hc_spo2_${r.metadata.id}"
                    )
                }
            }

            // 4. Blood Pressure
            if (HealthPermission.getReadPermission(BloodPressureRecord::class) in granted) {
                val records = readAllRecords(client, BloodPressureRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    vitalsImported += insertVitalIfNew(
                        db = db,
                        timestampMs = r.time.toEpochMilli(),
                        type = VitalType.BLOOD_PRESSURE,
                        primary = r.systolic.inMillimetersOfMercury.toFloat(),
                        secondary = r.diastolic.inMillimetersOfMercury.toFloat(),
                        unit = "mmHg",
                        device = r.metadata.dataOrigin.packageName,
                        extId = "hc_bp_${r.metadata.id}"
                    )
                }
            }

            // 5. Weight
            if (HealthPermission.getReadPermission(WeightRecord::class) in granted) {
                val records = readAllRecords(client, WeightRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    vitalsImported += insertVitalIfNew(
                        db = db,
                        timestampMs = r.time.toEpochMilli(),
                        type = VitalType.WEIGHT,
                        primary = r.weight.inKilograms.toFloat(),
                        unit = "kg",
                        device = r.metadata.dataOrigin.packageName,
                        extId = "hc_wt_${r.metadata.id}"
                    )
                }
            }

            // 6. Body Temperature
            if (HealthPermission.getReadPermission(BodyTemperatureRecord::class) in granted) {
                val records = readAllRecords(client, BodyTemperatureRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    vitalsImported += insertVitalIfNew(
                        db = db,
                        timestampMs = r.time.toEpochMilli(),
                        type = VitalType.BODY_TEMP,
                        primary = r.temperature.inCelsius.toFloat(),
                        unit = "°C",
                        device = r.metadata.dataOrigin.packageName,
                        extId = "hc_temp_${r.metadata.id}"
                    )
                }
            }

            // 7. Respiratory Rate
            if (HealthPermission.getReadPermission(RespiratoryRateRecord::class) in granted) {
                val records = readAllRecords(client, RespiratoryRateRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    vitalsImported += insertVitalIfNew(
                        db = db,
                        timestampMs = r.time.toEpochMilli(),
                        type = VitalType.RESPIRATORY_RATE,
                        primary = r.rate.toFloat(),
                        unit = "br/min",
                        device = r.metadata.dataOrigin.packageName,
                        extId = "hc_rr_${r.metadata.id}"
                    )
                }
            }

            // 8. Sleep Sessions (with stages)
            if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) {
                val records = readAllRecords(client, SleepSessionRecord::class, range)
                for (r in records) {
                    if (r.metadata.dataOrigin.packageName == ownPackage) continue
                    val startMs = r.startTime.toEpochMilli()
                    val endMs = r.endTime.toEpochMilli()
                    val extId = "hc_sleep_${r.metadata.id}"
                    if (db.sleepLogDao().countByExternalId(extId) > 0 ||
                        db.sleepLogDao().countNearEndTime(endMs, 1_800_000L) > 0
                    ) continue
                    var deep = 0
                    var rem = 0
                    var light = 0
                    var awake = 0
                    for (stage in r.stages) {
                        val mins = ((stage.endTime.toEpochMilli() - stage.startTime.toEpochMilli()) / 60_000L)
                            .toInt().coerceAtLeast(0)
                        when (stage.stage) {
                            SleepSessionRecord.STAGE_TYPE_DEEP -> deep += mins
                            SleepSessionRecord.STAGE_TYPE_REM -> rem += mins
                            SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_SLEEPING -> light += mins
                            SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> awake += mins
                        }
                    }
                    val totalFromStages = deep + rem + light
                    val totalMin = if (totalFromStages > 0) totalFromStages
                    else (((endMs - startMs) / 60_000L).toInt() - awake).coerceAtLeast(15)

                    db.sleepLogDao().insert(
                        SleepLogEntity(
                            startTimeMs = startMs,
                            endTimeMs = endMs,
                            totalSleepMin = totalMin,
                            deepMin = deep,
                            remMin = rem,
                            lightMin = light,
                            awakeMin = awake,
                            source = DataSourceType.HEALTH_CONNECT,
                            notes = r.title.orEmpty(),
                            externalId = extId
                        )
                    )
                    sleepImported++
                }
            }

            // 9. Exercise Sessions -> External Load fallback (continues updating whenever VektorLog GPS load isn't active)
            if (HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted) {
                val records = readAllRecords(client, ExerciseSessionRecord::class, range)
                if (records.isNotEmpty()) {
                    val parsed = records.map { ex ->
                        val durMs = (ex.endTime.toEpochMilli() - ex.startTime.toEpochMilli()).coerceAtLeast(60_000L)
                        val mode = mapExerciseType(ex.exerciseType)
                        val load = VektorLogSynergyEngine.computeEffortLoad(mode, durMs, 0.0, 0.0, 0f)
                        ParsedExternalWorkout(
                            startedAtMs = ex.startTime.toEpochMilli(),
                            endedAtMs = ex.endTime.toEpochMilli(),
                            modeName = mode,
                            distanceMeters = 0.0,
                            elevationGainMeters = 0.0,
                            avgSpeedMps = 0f,
                            effortLoad = load
                        )
                    }.filter { it.effortLoad > 0f }
                    val existingLoad = db.externalLoadDao().getAllAsc()
                    val hasVektorLogSource = existingLoad.any { it.source == DataSourceType.VEKTORLOG_IMPORT }
                    if (parsed.isNotEmpty() && !hasVektorLogSource) {
                        val series = VektorLogSynergyEngine.computeDailyBanisterSeries(
                            workouts = parsed,
                            source = DataSourceType.HEALTH_CONNECT
                        )
                        db.externalLoadDao().upsertAll(series)
                        exerciseDaysImported = series.size
                    }
                }
            }

            return HealthConnectSyncOutcome(
                availability = HealthConnectAvailability.AVAILABLE,
                grantedPermissionsCount = granted.intersect(REQUIRED_PERMISSIONS).size,
                totalPermissionsCount = REQUIRED_PERMISSIONS.size,
                importedHrvCount = hrvImported,
                importedVitalsCount = vitalsImported,
                importedSleepCount = sleepImported,
                importedExerciseDays = exerciseDaysImported
            )
        } catch (e: Exception) {
            return HealthConnectSyncOutcome(
                availability = HealthConnectAvailability.AVAILABLE,
                grantedPermissionsCount = granted.intersect(REQUIRED_PERMISSIONS).size,
                totalPermissionsCount = REQUIRED_PERMISSIONS.size,
                errorMessage = e.message ?: "Health Connect sync error"
            )
        }
    }

    /**
     * Writes a freshly captured local HRV session to Android Health Connect (on-device only)
     * with deterministic `clientRecordId` values for deduplicated upserts.
     */
    suspend fun writeHrvSession(session: HrvSessionEntity): Boolean {
        val client = getClientOrNull() ?: return false
        val granted = getGrantedPermissions()
        val time = Instant.ofEpochMilli(session.timestampMs)
        val offset = ZoneOffset.systemDefault().rules.getOffset(time)
        val records = mutableListOf<Record>()

        if (HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class) in granted &&
            session.rmssdMs in 1f..200f
        ) {
            records.add(
                HeartRateVariabilityRmssdRecord(
                    time = time,
                    zoneOffset = offset,
                    heartRateVariabilityMillis = session.rmssdMs.toDouble(),
                    metadata = Metadata.manualEntry(clientRecordId = "vitallog_hrv_${session.timestampMs}")
                )
            )
        }
        if (HealthPermission.getWritePermission(RestingHeartRateRecord::class) in granted &&
            session.meanHrBpm in 25f..220f
        ) {
            records.add(
                RestingHeartRateRecord(
                    time = time,
                    zoneOffset = offset,
                    beatsPerMinute = session.meanHrBpm.roundToInt().toLong(),
                    metadata = Metadata.manualEntry(clientRecordId = "vitallog_rhr_${session.timestampMs}")
                )
            )
        }
        if (HealthPermission.getWritePermission(HeartRateRecord::class) in granted &&
            session.meanHrBpm in 25f..220f
        ) {
            val endTime = time.plusSeconds(session.durationSec.coerceAtLeast(1).toLong())
            val endOffset = ZoneOffset.systemDefault().rules.getOffset(endTime)
            records.add(
                HeartRateRecord(
                    startTime = time,
                    startZoneOffset = offset,
                    endTime = endTime,
                    endZoneOffset = endOffset,
                    samples = listOf(HeartRateRecord.Sample(time = time, beatsPerMinute = session.meanHrBpm.roundToInt().toLong())),
                    metadata = Metadata.manualEntry(clientRecordId = "vitallog_hr_${session.timestampMs}")
                )
            )
        }
        if (records.isEmpty()) return false
        return runCatching {
            client.insertRecords(records)
            true
        }.getOrDefault(false)
    }

    /**
     * Writes a locally logged vital sign (BP, SpO2, Weight, Temp, RHR, RR) to Health Connect on-device.
     */
    suspend fun writeVitalMeasurement(vital: VitalMeasurementEntity): Boolean {
        val client = getClientOrNull() ?: return false
        val granted = getGrantedPermissions()
        val time = Instant.ofEpochMilli(vital.timestampMs)
        val offset = ZoneOffset.systemDefault().rules.getOffset(time)
        val cid = "vitallog_${vital.type.name.lowercase()}_${vital.timestampMs}"

        val record: Record? = when (vital.type) {
            VitalType.BLOOD_PRESSURE -> {
                val dia = vital.secondaryValue ?: return false
                if (HealthPermission.getWritePermission(BloodPressureRecord::class) !in granted ||
                    vital.primaryValue !in 20f..200f || dia !in 10f..180f
                ) null
                else BloodPressureRecord(
                    time = time,
                    zoneOffset = offset,
                    systolic = Pressure.millimetersOfMercury(vital.primaryValue.toDouble()),
                    diastolic = Pressure.millimetersOfMercury(dia.toDouble()),
                    metadata = Metadata.manualEntry(clientRecordId = cid)
                )
            }
            VitalType.SPO2 -> {
                if (HealthPermission.getWritePermission(OxygenSaturationRecord::class) !in granted) null
                else OxygenSaturationRecord(
                    time = time,
                    zoneOffset = offset,
                    percentage = Percentage(vital.primaryValue.toDouble().coerceIn(0.0, 100.0)),
                    metadata = Metadata.manualEntry(clientRecordId = cid)
                )
            }
            VitalType.WEIGHT -> {
                if (HealthPermission.getWritePermission(WeightRecord::class) !in granted ||
                    vital.primaryValue !in 1f..500f
                ) null
                else WeightRecord(
                    time = time,
                    zoneOffset = offset,
                    weight = Mass.kilograms(vital.primaryValue.toDouble()),
                    metadata = Metadata.manualEntry(clientRecordId = cid)
                )
            }
            VitalType.BODY_TEMP -> {
                if (HealthPermission.getWritePermission(BodyTemperatureRecord::class) !in granted ||
                    vital.primaryValue !in 25f..45f
                ) null
                else BodyTemperatureRecord(
                    time = time,
                    zoneOffset = offset,
                    temperature = Temperature.celsius(vital.primaryValue.toDouble()),
                    metadata = Metadata.manualEntry(clientRecordId = cid)
                )
            }
            VitalType.RESTING_HR -> {
                if (HealthPermission.getWritePermission(RestingHeartRateRecord::class) !in granted) null
                else RestingHeartRateRecord(
                    time = time,
                    zoneOffset = offset,
                    beatsPerMinute = vital.primaryValue.roundToInt().toLong().coerceIn(25L, 220L),
                    metadata = Metadata.manualEntry(clientRecordId = cid)
                )
            }
            VitalType.RESPIRATORY_RATE -> {
                if (HealthPermission.getWritePermission(RespiratoryRateRecord::class) !in granted) null
                else RespiratoryRateRecord(
                    time = time,
                    zoneOffset = offset,
                    rate = vital.primaryValue.toDouble().coerceIn(4.0, 60.0),
                    metadata = Metadata.manualEntry(clientRecordId = cid)
                )
            }
            VitalType.BLOOD_GLUCOSE -> null
        }

        if (record == null) return false
        return runCatching {
            client.insertRecords(listOf(record))
            true
        }.getOrDefault(false)
    }

    /**
     * Writes a locally logged sleep session (with stage blocks) to Android Health Connect on-device.
     */
    suspend fun writeSleepLog(sleep: SleepLogEntity): Boolean {
        val client = getClientOrNull() ?: return false
        val granted = getGrantedPermissions()
        if (HealthPermission.getWritePermission(SleepSessionRecord::class) !in granted) return false
        if (sleep.endTimeMs <= sleep.startTimeMs) return false

        val start = Instant.ofEpochMilli(sleep.startTimeMs)
        val end = Instant.ofEpochMilli(sleep.endTimeMs)
        val startOffset = ZoneOffset.systemDefault().rules.getOffset(start)
        val endOffset = ZoneOffset.systemDefault().rules.getOffset(end)

        val stages = mutableListOf<SleepSessionRecord.Stage>()
        var cursor = start
        fun appendStage(minutes: Int, stageType: Int) {
            if (minutes <= 0 || !cursor.isBefore(end)) return
            val next = cursor.plusSeconds(minutes * 60L).let { if (it.isAfter(end)) end else it }
            if (next.isAfter(cursor)) {
                stages.add(SleepSessionRecord.Stage(startTime = cursor, endTime = next, stage = stageType))
                cursor = next
            }
        }
        appendStage(sleep.deepMin, SleepSessionRecord.STAGE_TYPE_DEEP)
        appendStage(sleep.lightMin, SleepSessionRecord.STAGE_TYPE_LIGHT)
        appendStage(sleep.remMin, SleepSessionRecord.STAGE_TYPE_REM)
        appendStage(sleep.awakeMin, SleepSessionRecord.STAGE_TYPE_AWAKE)

        val record = SleepSessionRecord(
            startTime = start,
            startZoneOffset = startOffset,
            endTime = end,
            endZoneOffset = endOffset,
            metadata = Metadata.manualEntry(clientRecordId = "vitallog_sleep_${sleep.endTimeMs}"),
            title = sleep.notes.ifBlank { null },
            notes = null,
            stages = stages
        )
        return runCatching {
            client.insertRecords(listOf(record))
            true
        }.getOrDefault(false)
    }

    private suspend fun <T : Record> readAllRecords(
        client: HealthConnectClient,
        recordType: KClass<T>,
        range: TimeRangeFilter
    ): List<T> {
        val all = mutableListOf<T>()
        var token: String? = null
        var pages = 0
        while (pages < MAX_PAGINATION_PAGES) {
            val res = client.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = range,
                    pageToken = token
                )
            )
            all.addAll(res.records)
            token = res.pageToken
            pages++
            if (token.isNullOrBlank()) break
        }
        return all
    }

    private suspend fun insertVitalIfNew(
        db: VitalLogDatabase,
        timestampMs: Long,
        type: VitalType,
        primary: Float,
        secondary: Float? = null,
        unit: String,
        device: String,
        extId: String
    ): Int {
        if (db.vitalMeasurementDao().countByExternalId(extId) > 0 ||
            db.vitalMeasurementDao().countNearTimestamp(type, timestampMs, 120_000L) > 0
        ) return 0
        db.vitalMeasurementDao().insert(
            VitalMeasurementEntity(
                timestampMs = timestampMs,
                type = type,
                primaryValue = primary,
                secondaryValue = secondary,
                unit = unit,
                source = DataSourceType.HEALTH_CONNECT,
                deviceName = device,
                externalId = extId
            )
        )
        return 1
    }

    private fun mapExerciseType(exerciseType: Int): String = when (exerciseType) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "RUNNING"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "CYCLING"
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "WALKING"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "SWIMMING"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE,
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "STRENGTH"
        else -> "WORKOUT"
    }
}
