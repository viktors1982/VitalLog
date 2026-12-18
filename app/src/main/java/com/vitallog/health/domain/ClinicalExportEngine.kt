package com.vitallog.health.domain

import com.vitallog.health.data.local.ExternalLoadEntity
import com.vitallog.health.data.local.FlightExposureEntity
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.local.LabResultEntity
import com.vitallog.health.data.local.MedicalVaultItemEntity
import com.vitallog.health.data.local.MedicationDoseLogEntity
import com.vitallog.health.data.local.MedicationEntity
import com.vitallog.health.data.local.SleepLogEntity
import com.vitallog.health.data.local.VitalMeasurementEntity
import com.vitallog.health.data.model.BodyPosture
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.HrvProtocol
import com.vitallog.health.data.model.MedicalVaultCategory
import com.vitallog.health.data.model.VitalType
import com.vitallog.health.data.prefs.VitalLogSettings
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class VitalBackupSnapshot(
    val hrvSessions: List<HrvSessionEntity>,
    val vitals: List<VitalMeasurementEntity>,
    val sleepLogs: List<SleepLogEntity>,
    val externalLoadDays: List<ExternalLoadEntity>,
    val medications: List<MedicationEntity>,
    val doseLogs: List<MedicationDoseLogEntity>,
    val labResults: List<LabResultEntity>,
    val vaultItems: List<MedicalVaultItemEntity>,
    val flightExposures: List<FlightExposureEntity> = emptyList(),
    val bloodType: String = "",
    val iceName: String = "",
    val icePhone: String = "",
    val iceAllergies: String = "",
    val iceConditions: String = ""
)

data class SecurityAuditCheck(
    val id: String,
    val passed: Boolean,
    val weight: Int
)

data class PrivacySecurityAuditReport(
    val score0to100: Int,
    val checks: List<SecurityAuditCheck>
)

/**
 * Full Lossless Medical Backup Serializer/Parser, Printable Physician Summary Generator,
 * FHIR-lite R4 Bundle Exporter, CSV Exporter, and 7-Check Offline Medical Security Audit.
 */
object ClinicalExportEngine {

    const val BACKUP_FORMAT = "vitallog_backup"
    private val isoUtc = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    fun serializeFullBackupJson(snapshot: VitalBackupSnapshot): String {
        val hrvArr = JSONArray()
        for (h in snapshot.hrvSessions) {
            hrvArr.put(
                JSONObject()
                    .put("timestampMs", h.timestampMs)
                    .put("durationSec", h.durationSec)
                    .put("protocol", h.protocol.name)
                    .put("posture", h.posture.name)
                    .put("source", h.source.name)
                    .put("deviceName", h.deviceName)
                    .put("meanHrBpm", h.meanHrBpm.toDouble())
                    .put("minHrBpm", h.minHrBpm.toDouble())
                    .put("maxHrBpm", h.maxHrBpm.toDouble())
                    .put("rmssdMs", h.rmssdMs.toDouble())
                    .put("lnRmssd", h.lnRmssd.toDouble())
                    .put("sdnnMs", h.sdnnMs.toDouble())
                    .put("pnn50Pct", h.pnn50Pct.toDouble())
                    .put("sd1Ms", h.sd1Ms.toDouble())
                    .put("sd2Ms", h.sd2Ms.toDouble())
                    .put("baevskyStressIndex", h.baevskyStressIndex.toDouble())
                    .put("dfaAlpha1", h.dfaAlpha1.toDouble())
                    .put("lfPowerMs2", h.lfPowerMs2.toDouble())
                    .put("hfPowerMs2", h.hfPowerMs2.toDouble())
                    .put("lfHfRatio", h.lfHfRatio.toDouble())
                    .put("respirationRateBpm", h.respirationRateBpm.toDouble())
                    .put("artifactPct", h.artifactPct.toDouble())
                    .put("sampleCount", h.sampleCount)
                    .put("rrIntervalsJson", h.rrIntervalsJson)
                    .put("notes", h.notes)
            )
        }

        val vitalArr = JSONArray()
        for (v in snapshot.vitals) {
            val obj = JSONObject()
                .put("timestampMs", v.timestampMs)
                .put("type", v.type.name)
                .put("primaryValue", v.primaryValue.toDouble())
                .put("unit", v.unit)
                .put("source", v.source.name)
                .put("deviceName", v.deviceName)
                .put("flagIrregular", v.flagIrregular)
                .put("contextTag", v.contextTag)
                .put("notes", v.notes)
            if (v.secondaryValue != null) obj.put("secondaryValue", v.secondaryValue.toDouble())
            if (v.tertiaryValue != null) obj.put("tertiaryValue", v.tertiaryValue.toDouble())
            vitalArr.put(obj)
        }

        val sleepArr = JSONArray()
        for (s in snapshot.sleepLogs) {
            val obj = JSONObject()
                .put("startTimeMs", s.startTimeMs)
                .put("endTimeMs", s.endTimeMs)
                .put("totalSleepMin", s.totalSleepMin)
                .put("deepMin", s.deepMin)
                .put("remMin", s.remMin)
                .put("lightMin", s.lightMin)
                .put("awakeMin", s.awakeMin)
                .put("source", s.source.name)
                .put("notes", s.notes)
            if (s.avgHrBpm != null) obj.put("avgHrBpm", s.avgHrBpm.toDouble())
            if (s.minSpo2Pct != null) obj.put("minSpo2Pct", s.minSpo2Pct.toDouble())
            sleepArr.put(obj)
        }

        val loadArr = JSONArray()
        for (l in snapshot.externalLoadDays) {
            loadArr.put(
                JSONObject()
                    .put("dateIso", l.dateIso)
                    .put("dailyLoad", l.dailyLoad.toDouble())
                    .put("ctlFitness", l.ctlFitness.toDouble())
                    .put("atlFatigue", l.atlFatigue.toDouble())
                    .put("tsbForm", l.tsbForm.toDouble())
                    .put("acwrRatio", l.acwrRatio.toDouble())
                    .put("distanceMeters", l.distanceMeters)
                    .put("activeDurationMin", l.activeDurationMin)
                    .put("sessionCount", l.sessionCount)
                    .put("source", l.source.name)
                    .put("updatedAtMs", l.updatedAtMs)
            )
        }

        val medArr = JSONArray()
        for (m in snapshot.medications) {
            medArr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("name", m.name)
                    .put("dosage", m.dosage)
                    .put("scheduleText", m.scheduleText)
                    .put("active", m.active)
                    .put("prescribedBy", m.prescribedBy)
                    .put("notes", m.notes)
                    .put("createdAtMs", m.createdAtMs)
            )
        }

        val doseArr = JSONArray()
        for (d in snapshot.doseLogs) {
            doseArr.put(
                JSONObject()
                    .put("medicationId", d.medicationId)
                    .put("takenAtMs", d.takenAtMs)
                    .put("skipped", d.skipped)
                    .put("note", d.note)
            )
        }

        val labArr = JSONArray()
        for (lab in snapshot.labResults) {
            val obj = JSONObject()
                .put("testedAtMs", lab.testedAtMs)
                .put("biomarkerCode", lab.biomarkerCode)
                .put("displayName", lab.displayName)
                .put("value", lab.value.toDouble())
                .put("unit", lab.unit)
                .put("labName", lab.labName)
                .put("notes", lab.notes)
            if (lab.refLow != null) obj.put("refLow", lab.refLow.toDouble())
            if (lab.refHigh != null) obj.put("refHigh", lab.refHigh.toDouble())
            labArr.put(obj)
        }

        val vaultArr = JSONArray()
        for (item in snapshot.vaultItems) {
            vaultArr.put(
                JSONObject()
                    .put("recordedAtMs", item.recordedAtMs)
                    .put("category", item.category.name)
                    .put("title", item.title)
                    .put("details", item.details)
                    .put("severityOrStatus", item.severityOrStatus)
                    .put("issuerOrClinic", item.issuerOrClinic)
                    .put("previousHashSha256", item.previousHashSha256)
                    .put("recordHashSha256", item.recordHashSha256)
            )
        }

        val flightArr = JSONArray()
        for (f in snapshot.flightExposures) {
            flightArr.put(
                JSONObject()
                    .put("flightKey", f.flightKey)
                    .put("startTimeMs", f.startTimeMs)
                    .put("endTimeMs", f.endTimeMs)
                    .put("originIata", f.originIata)
                    .put("destIata", f.destIata)
                    .put("aircraftCode", f.aircraftCode)
                    .put("distanceFlownM", f.distanceFlownM)
                    .put("maxCabinAltitudeM", f.maxCabinAltitudeM)
                    .put("minCabinPressureHpa", f.minCabinPressureHpa)
                    .put("cosmicDoseMicroSv", f.cosmicDoseMicroSv)
                    .put("timezoneDeltaHours", f.timezoneDeltaHours)
                    .put("maxTurbulenceG", f.maxTurbulenceG.toDouble())
                    .put("source", f.source.name)
                    .put("importedAtMs", f.importedAtMs)
            )
        }

        val iceObj = JSONObject()
            .put("bloodType", snapshot.bloodType)
            .put("iceName", snapshot.iceName)
            .put("icePhone", snapshot.icePhone)
            .put("iceAllergies", snapshot.iceAllergies)
            .put("iceConditions", snapshot.iceConditions)

        return JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", 1)
            .put("exportedAtUtc", isoUtc.format(Instant.now()))
            .put("iceProfile", iceObj)
            .put("hrvSessions", hrvArr)
            .put("vitals", vitalArr)
            .put("sleepLogs", sleepArr)
            .put("externalLoadDays", loadArr)
            .put("medications", medArr)
            .put("medicationDoseLogs", doseArr)
            .put("labResults", labArr)
            .put("vaultItems", vaultArr)
            .put("flightExposures", flightArr)
            .toString(2)
    }

    fun parseFullBackupJson(rawJson: String): VitalBackupSnapshot? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        if (root.optString("format") != BACKUP_FORMAT) return null

        val hrv = mutableListOf<HrvSessionEntity>()
        val hrvArr = root.optJSONArray("hrvSessions") ?: JSONArray()
        for (i in 0 until hrvArr.length()) {
            val o = hrvArr.optJSONObject(i) ?: continue
            hrv.add(
                HrvSessionEntity(
                    timestampMs = o.optLong("timestampMs"),
                    durationSec = o.optInt("durationSec", 60),
                    protocol = HrvProtocol.entries.firstOrNull { it.name == o.optString("protocol") }
                        ?: HrvProtocol.MORNING_READINESS,
                    posture = BodyPosture.entries.firstOrNull { it.name == o.optString("posture") }
                        ?: BodyPosture.SUPINE,
                    source = DataSourceType.entries.firstOrNull { it.name == o.optString("source") }
                        ?: DataSourceType.BLE_SENSOR,
                    deviceName = o.optString("deviceName", ""),
                    meanHrBpm = o.optDouble("meanHrBpm", 60.0).toFloat(),
                    minHrBpm = o.optDouble("minHrBpm", 52.0).toFloat(),
                    maxHrBpm = o.optDouble("maxHrBpm", 70.0).toFloat(),
                    rmssdMs = o.optDouble("rmssdMs", 45.0).toFloat(),
                    lnRmssd = o.optDouble("lnRmssd", 3.8).toFloat(),
                    sdnnMs = o.optDouble("sdnnMs", 55.0).toFloat(),
                    pnn50Pct = o.optDouble("pnn50Pct", 20.0).toFloat(),
                    sd1Ms = o.optDouble("sd1Ms", 32.0).toFloat(),
                    sd2Ms = o.optDouble("sd2Ms", 70.0).toFloat(),
                    baevskyStressIndex = o.optDouble("baevskyStressIndex", 95.0).toFloat(),
                    dfaAlpha1 = o.optDouble("dfaAlpha1", 1.0).toFloat(),
                    lfPowerMs2 = o.optDouble("lfPowerMs2", 600.0).toFloat(),
                    hfPowerMs2 = o.optDouble("hfPowerMs2", 800.0).toFloat(),
                    lfHfRatio = o.optDouble("lfHfRatio", 0.75).toFloat(),
                    respirationRateBpm = o.optDouble("respirationRateBpm", 13.0).toFloat(),
                    artifactPct = o.optDouble("artifactPct", 0.0).toFloat(),
                    sampleCount = o.optInt("sampleCount", 60),
                    rrIntervalsJson = o.optString("rrIntervalsJson", "[]"),
                    notes = o.optString("notes", "")
                )
            )
        }

        val vitals = mutableListOf<VitalMeasurementEntity>()
        val vitalArr = root.optJSONArray("vitals") ?: JSONArray()
        for (i in 0 until vitalArr.length()) {
            val o = vitalArr.optJSONObject(i) ?: continue
            val type = VitalType.entries.firstOrNull { it.name == o.optString("type") } ?: continue
            vitals.add(
                VitalMeasurementEntity(
                    timestampMs = o.optLong("timestampMs"),
                    type = type,
                    primaryValue = o.optDouble("primaryValue").toFloat(),
                    secondaryValue = if (o.has("secondaryValue")) o.optDouble("secondaryValue").toFloat() else null,
                    tertiaryValue = if (o.has("tertiaryValue")) o.optDouble("tertiaryValue").toFloat() else null,
                    unit = o.optString("unit", ""),
                    source = DataSourceType.entries.firstOrNull { it.name == o.optString("source") }
                        ?: DataSourceType.MANUAL,
                    deviceName = o.optString("deviceName", ""),
                    flagIrregular = o.optBoolean("flagIrregular", false),
                    contextTag = o.optString("contextTag", ""),
                    notes = o.optString("notes", "")
                )
            )
        }

        val sleeps = mutableListOf<SleepLogEntity>()
        val sleepArr = root.optJSONArray("sleepLogs") ?: JSONArray()
        for (i in 0 until sleepArr.length()) {
            val o = sleepArr.optJSONObject(i) ?: continue
            sleeps.add(
                SleepLogEntity(
                    startTimeMs = o.optLong("startTimeMs"),
                    endTimeMs = o.optLong("endTimeMs"),
                    totalSleepMin = o.optInt("totalSleepMin"),
                    deepMin = o.optInt("deepMin"),
                    remMin = o.optInt("remMin"),
                    lightMin = o.optInt("lightMin"),
                    awakeMin = o.optInt("awakeMin"),
                    avgHrBpm = if (o.has("avgHrBpm")) o.optDouble("avgHrBpm").toFloat() else null,
                    minSpo2Pct = if (o.has("minSpo2Pct")) o.optDouble("minSpo2Pct").toFloat() else null,
                    source = DataSourceType.entries.firstOrNull { it.name == o.optString("source") }
                        ?: DataSourceType.MANUAL,
                    notes = o.optString("notes", "")
                )
            )
        }

        val loads = mutableListOf<ExternalLoadEntity>()
        val loadArr = root.optJSONArray("externalLoadDays") ?: JSONArray()
        for (i in 0 until loadArr.length()) {
            val o = loadArr.optJSONObject(i) ?: continue
            val iso = o.optString("dateIso")
            if (iso.isBlank()) continue
            loads.add(
                ExternalLoadEntity(
                    dateIso = iso,
                    dailyLoad = o.optDouble("dailyLoad").toFloat(),
                    ctlFitness = o.optDouble("ctlFitness").toFloat(),
                    atlFatigue = o.optDouble("atlFatigue").toFloat(),
                    tsbForm = o.optDouble("tsbForm").toFloat(),
                    acwrRatio = o.optDouble("acwrRatio").toFloat(),
                    distanceMeters = o.optDouble("distanceMeters"),
                    activeDurationMin = o.optInt("activeDurationMin"),
                    sessionCount = o.optInt("sessionCount"),
                    source = DataSourceType.entries.firstOrNull { it.name == o.optString("source") }
                        ?: DataSourceType.VEKTORLOG_IMPORT,
                    updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                )
            )
        }

        val meds = mutableListOf<MedicationEntity>()
        val medArr = root.optJSONArray("medications") ?: JSONArray()
        for (i in 0 until medArr.length()) {
            val o = medArr.optJSONObject(i) ?: continue
            meds.add(
                MedicationEntity(
                    id = o.optLong("id", 0L),
                    name = o.optString("name"),
                    dosage = o.optString("dosage"),
                    scheduleText = o.optString("scheduleText"),
                    active = o.optBoolean("active", true),
                    prescribedBy = o.optString("prescribedBy", ""),
                    notes = o.optString("notes", ""),
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
                )
            )
        }

        val doseLogs = mutableListOf<MedicationDoseLogEntity>()
        val doseArr = root.optJSONArray("medicationDoseLogs") ?: JSONArray()
        for (i in 0 until doseArr.length()) {
            val o = doseArr.optJSONObject(i) ?: continue
            val medId = o.optLong("medicationId", 0L)
            val takenAt = o.optLong("takenAtMs", 0L)
            if (medId <= 0L || takenAt <= 0L) continue
            doseLogs.add(
                MedicationDoseLogEntity(
                    medicationId = medId,
                    takenAtMs = takenAt,
                    skipped = o.optBoolean("skipped", false),
                    note = o.optString("note", "")
                )
            )
        }

        val labs = mutableListOf<LabResultEntity>()
        val labArr = root.optJSONArray("labResults") ?: JSONArray()
        for (i in 0 until labArr.length()) {
            val o = labArr.optJSONObject(i) ?: continue
            labs.add(
                LabResultEntity(
                    testedAtMs = o.optLong("testedAtMs"),
                    biomarkerCode = o.optString("biomarkerCode"),
                    displayName = o.optString("displayName"),
                    value = o.optDouble("value").toFloat(),
                    unit = o.optString("unit"),
                    refLow = if (o.has("refLow")) o.optDouble("refLow").toFloat() else null,
                    refHigh = if (o.has("refHigh")) o.optDouble("refHigh").toFloat() else null,
                    labName = o.optString("labName", ""),
                    notes = o.optString("notes", "")
                )
            )
        }

        val vaultItems = mutableListOf<MedicalVaultItemEntity>()
        val vaultArr = root.optJSONArray("vaultItems") ?: JSONArray()
        var runningPrev = MedicalVaultCryptoEngine.GENESIS_HASH
        for (i in 0 until vaultArr.length()) {
            val o = vaultArr.optJSONObject(i) ?: continue
            val prevInFile = o.optString("previousHashSha256", "").ifBlank { runningPrev }
            val hashInFile = o.optString("recordHashSha256", "")
            val base = MedicalVaultItemEntity(
                recordedAtMs = o.optLong("recordedAtMs"),
                category = MedicalVaultCategory.entries.firstOrNull { it.name == o.optString("category") }
                    ?: MedicalVaultCategory.CLINICAL_NOTE,
                title = o.optString("title"),
                details = o.optString("details"),
                severityOrStatus = o.optString("severityOrStatus", ""),
                issuerOrClinic = o.optString("issuerOrClinic", ""),
                previousHashSha256 = prevInFile,
                recordHashSha256 = hashInFile
            )
            val resolvedHash = hashInFile.ifBlank {
                MedicalVaultCryptoEngine.computeVaultRecordHash(base, prevInFile)
            }
            vaultItems.add(base.copy(previousHashSha256 = prevInFile, recordHashSha256 = resolvedHash))
            runningPrev = resolvedHash
        }

        val flights = mutableListOf<FlightExposureEntity>()
        val flightArr = root.optJSONArray("flightExposures") ?: JSONArray()
        for (i in 0 until flightArr.length()) {
            val o = flightArr.optJSONObject(i) ?: continue
            val startMs = o.optLong("startTimeMs", 0L)
            if (startMs <= 0L) continue
            val endMs = o.optLong("endTimeMs", startMs).coerceAtLeast(startMs)
            val origin = safeJsonString(o, "originIata").trim().uppercase().take(8)
            val dest = safeJsonString(o, "destIata").trim().uppercase().take(8)
            val key = safeJsonString(o, "flightKey").ifBlank {
                "FL_${startMs}_${origin.ifBlank { "UNK" }}_${dest.ifBlank { "UNK" }}"
            }
            val rawDist = safeJsonDouble(o, "distanceFlownM", 0.0).coerceAtLeast(0.0)
            val rawCabinAlt = safeJsonDouble(o, "maxCabinAltitudeM", 0.0).coerceIn(0.0, 15_000.0)
            val rawCabinHpa = safeJsonDouble(o, "minCabinPressureHpa", 0.0).let { hpa ->
                if (hpa in FlightLogSynergyEngine.MIN_PLAUSIBLE_CABIN_PRESSURE_HPA..FlightLogSynergyEngine.MAX_PLAUSIBLE_CABIN_PRESSURE_HPA) hpa else 0.0
            }
            val rawCosmic = safeJsonDouble(o, "cosmicDoseMicroSv", 0.0).coerceIn(0.0, 50_000.0)
            val rawTz = safeJsonDouble(o, "timezoneDeltaHours", 0.0).coerceIn(-14.0, 14.0)
            val rawTurb = safeJsonDouble(o, "maxTurbulenceG", 1.0).toFloat().coerceIn(0.0f, 10.0f)
            flights.add(
                FlightExposureEntity(
                    flightKey = key,
                    startTimeMs = startMs,
                    endTimeMs = endMs,
                    originIata = origin,
                    destIata = dest,
                    aircraftCode = safeJsonString(o, "aircraftCode").trim().uppercase().take(12),
                    distanceFlownM = rawDist,
                    maxCabinAltitudeM = rawCabinAlt,
                    minCabinPressureHpa = rawCabinHpa,
                    cosmicDoseMicroSv = rawCosmic,
                    timezoneDeltaHours = rawTz,
                    maxTurbulenceG = rawTurb,
                    source = DataSourceType.entries.firstOrNull { it.name == safeJsonString(o, "source") }
                        ?: DataSourceType.FLIGHTLOG_IMPORT,
                    importedAtMs = o.optLong("importedAtMs", System.currentTimeMillis())
                )
            )
        }

        val ice = root.optJSONObject("iceProfile")
        return VitalBackupSnapshot(
            hrvSessions = hrv,
            vitals = vitals,
            sleepLogs = sleeps,
            externalLoadDays = loads,
            medications = meds,
            doseLogs = doseLogs,
            labResults = labs,
            vaultItems = vaultItems,
            flightExposures = flights,
            bloodType = ice?.optString("bloodType", "").orEmpty(),
            iceName = ice?.optString("iceName", "").orEmpty(),
            icePhone = ice?.optString("icePhone", "").orEmpty(),
            iceAllergies = ice?.optString("iceAllergies", "").orEmpty(),
            iceConditions = ice?.optString("iceConditions", "").orEmpty()
        )
    }

    /**
     * Generates a clean, printable Physician Visit Clinical Summary in Markdown.
     */
    fun exportPhysicianMarkdownReport(
        readiness: VitalReadinessReport,
        bpSummary: BloodPressureSummary?,
        bodySummary: BodyMetabolicSummary?,
        sleepSummary: SleepSummary?,
        medications: List<MedicationEntity>,
        evaluatedLabs: List<EvaluatedLabResult>,
        vaultItems: List<MedicalVaultItemEntity>,
        settings: VitalLogSettings
    ): ExportDocument {
        val sb = StringBuilder(2048)
        sb.appendLine("# VitalLog — Clinical Health & Biometrics Summary")
        sb.appendLine()
        sb.appendLine("- **Generated (UTC):** ${isoUtc.format(Instant.now())}")
        sb.appendLine("- **Data Privacy:** 100% Local On-Device (0 INTERNET permission)")
        if (settings.bloodType.isNotBlank()) sb.appendLine("- **Blood Type:** ${settings.bloodType}")
        if (settings.iceAllergiesSummary.isNotBlank()) sb.appendLine("- **Allergies (ICE):** ${settings.iceAllergiesSummary}")
        if (settings.iceMedicalConditions.isNotBlank()) sb.appendLine("- **Conditions:** ${settings.iceMedicalConditions}")
        sb.appendLine()

        sb.appendLine("## 1. Autonomic Recovery & Readiness")
        sb.appendLine("| Metric | Value |")
        sb.appendLine("|---|---|")
        sb.appendLine("| Vital Readiness Score | ${readiness.readinessScore}/100 (${readiness.tier.name}) |")
        sb.appendLine("| Vital Battery Energy | ${readiness.vitalBatteryPct}% |")
        readiness.latestRmssdMs?.let {
            sb.appendLine(String.format(Locale.US, "| Latest HRV rMSSD | %.1f ms (z = %+.2f) |", it, readiness.hrvZScore))
        }
        readiness.latestRhrBpm?.let {
            sb.appendLine(String.format(Locale.US, "| Resting Heart Rate | %.0f bpm (baseline %.0f bpm) |", it, readiness.baseline.baselineRhrBpm))
            val cardio = ClinicalBiometricsEngine.estimateCardioFitness(settings.userAge, it)
            sb.appendLine(String.format(Locale.US, "| Est. Cardio Fitness (VO₂max) | %.1f mL/kg/min (%s, HRmax %d bpm) |", cardio.vo2MaxMlKgMin, cardio.fitnessTier, cardio.estimatedHrMaxBpm))
        }
        sb.appendLine(String.format(Locale.US, "| VektorLog Load Coupling | CTL %.1f / ATL %.1f / TSB %+.1f / ACWR %.2f (%s) |",
            readiness.coupling.ctlFitness, readiness.coupling.atlFatigue, readiness.coupling.tsbForm,
            readiness.coupling.acwrRatio, readiness.coupling.quadrant.name))
        if (readiness.symptomRadar.warningActive) {
            val confounderSuffix = if (readiness.symptomRadar.confoundedByTravel) {
                " *(Confounded by Recent Flight / Cabin Altitude Stress: ${readiness.symptomRadar.postFlightConfounder?.flightRoute.orEmpty()})*"
            } else ""
            sb.appendLine("| Early Warning Radar | **ACTIVE**: ${readiness.symptomRadar.triggers.joinToString(", ")}$confounderSuffix |")
        }
        if (readiness.flightSynergy.hasFlights) {
            val rad = readiness.flightSynergy.radiation
            sb.appendLine(
                String.format(
                    Locale.US,
                    "| Aviation Cosmic Radiation (FlightLog) | 12m %.1f µSv (%.3f mSv, %.1f%% of 1 mSv ICRP public limit) · Lifetime %.1f µSv (%d flights) |",
                    rad.rolling12mMicroSv, rad.rolling12mMilliSv, rad.publicAnnualLimitPct,
                    rad.lifetimeMicroSv, rad.lifetimeFlightCount
                )
            )
            if (readiness.flightSynergy.circadianRecovery.active) {
                val jl = readiness.flightSynergy.circadianRecovery
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "| Active Circadian Shift | %s (%+.1fh %s) · %.1fd remaining (est. %.1fh phase lag) |",
                        jl.flightRoute, jl.timezoneDeltaHours, jl.direction.name, jl.remainingDays, jl.estimatedPhaseLagHours
                    )
                )
            }
            if (readiness.flightSynergy.postFlightConfounder.active) {
                val cf = readiness.flightSynergy.postFlightConfounder
                val stressDetails = buildList {
                    if (cf.maxCabinAltitudeM >= 100.0) {
                        add(String.format(Locale.US, "Cabin %.0fm", cf.maxCabinAltitudeM))
                    }
                    if (cf.minCabinPressureHpa >= FlightLogSynergyEngine.MIN_PLAUSIBLE_CABIN_PRESSURE_HPA) {
                        add(String.format(Locale.US, "%.0f hPa", cf.minCabinPressureHpa))
                    }
                    if (cf.flightDurationMin > 0) {
                        add("${cf.flightDurationMin / 60}h ${cf.flightDurationMin % 60}m")
                    }
                }
                val suffix = if (stressDetails.isNotEmpty()) " · ${stressDetails.joinToString(" / ")}" else ""
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "| 48h Post-Flight Confounder | %s (%.1fh ago%s) |",
                        cf.flightRoute, cf.hoursSinceLanding, suffix
                    )
                )
            }
        }
        sb.appendLine()

        if (bpSummary != null) {
            sb.appendLine("## 2. Blood Pressure (Home Clinical Summary)")
            sb.appendLine(String.format(Locale.US, "- **Latest:** %.0f/%.0f mmHg (MAP %.0f, PP %.0f) — **%s**",
                bpSummary.latestSystolic, bpSummary.latestDiastolic, bpSummary.latestMapMmHg,
                bpSummary.pulsePressureMmHg, bpSummary.category.name))
            sb.appendLine(String.format(Locale.US, "- **7-Day Average:** %.0f/%.0f mmHg (%d readings total)",
                bpSummary.avg7dSystolic, bpSummary.avg7dDiastolic, bpSummary.readingCount))
            if (bpSummary.irregularPulseCount30d > 0) {
                sb.appendLine("- **Irregular Pulse Flags (30d):** ${bpSummary.irregularPulseCount30d}")
            }
            sb.appendLine()
        }

        if (bodySummary != null || sleepSummary != null) {
            sb.appendLine("## 3. Body Composition & Sleep")
            bodySummary?.let {
                sb.appendLine(String.format(Locale.US, "- **Weight:** %.1f kg (7d EWMA %.1f kg, %+.2f kg/wk) · BMI %.1f (%s) · BMR %d kcal",
                    it.latestWeightKg, it.ewmaWeightKg, it.weeklyDeltaKg, it.bmi, it.bmiCategory, it.bmrKcal))
            }
            sleepSummary?.let {
                sb.appendLine(String.format(Locale.US, "- **Sleep (7d avg):** %.1f h · Efficiency %.0f%% · 14d Debt %.1f h · Regularity %d/100",
                    it.avgDurationMin7d / 60f, it.avgEfficiencyPct, it.sleepDebt14dHours, it.bedtimeRegularityScore))
            }
            sb.appendLine()
        }

        val activeMeds = medications.filter { it.active }
        if (activeMeds.isNotEmpty()) {
            sb.appendLine("## 4. Active Medications")
            activeMeds.forEach { m ->
                sb.appendLine("- **${m.name}** ${m.dosage} — ${m.scheduleText}" +
                    if (m.prescribedBy.isNotBlank()) " *(Prescriber: ${m.prescribedBy})*" else "")
            }
            sb.appendLine()
        }

        if (evaluatedLabs.isNotEmpty()) {
            sb.appendLine("## 5. Lab Biomarkers")
            sb.appendLine("| Biomarker | Value | Reference | Status |")
            sb.appendLine("|---|---|---|---|")
            evaluatedLabs.take(30).forEach { e ->
                val ref = if (e.effectiveLow != null && e.effectiveHigh != null) {
                    String.format(Locale.US, "%.1f–%.1f", e.effectiveLow, e.effectiveHigh)
                } else "—"
                sb.appendLine(String.format(Locale.US, "| %s | %.2f %s | %s | %s |",
                    e.entity.displayName, e.entity.value, e.entity.unit, ref, e.flag.name))
            }
            val derived = LabBiomarkerEngine.computeDerivedRatios(evaluatedLabs.map { it.entity })
            if (derived.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("### Derived Cardiometabolic Indices")
                derived.forEach { r ->
                    sb.appendLine(String.format(Locale.US, "- **%s:** %.2f %s (%s · %s)", r.displayName, r.value, r.unit, r.referenceNote, r.flag.name))
                }
            }
            sb.appendLine()
        }

        val chain = MedicalVaultCryptoEngine.verifyRecordChain(vaultItems)
        sb.appendLine("## 6. Medical Vault Integrity")
        sb.appendLine("- Records: ${chain.totalRecords} · SHA-256 Chain Verified: **${if (chain.valid) "PASS" else "FAIL"}** · Head `${chain.chainHeadHashShort}`")

        return ExportDocument(
            fileName = "vitallog_physician_summary_${System.currentTimeMillis() / 1000L}.md",
            mimeType = "text/markdown",
            content = sb.toString()
        )
    }

    /**
     * Generates a standards-aligned FHIR-lite R4 Bundle JSON for clinical portability.
     */
    fun exportFhirBundleJson(
        vitals: List<VitalMeasurementEntity>,
        hrvSessions: List<HrvSessionEntity>,
        medications: List<MedicationEntity>,
        labs: List<LabResultEntity>
    ): ExportDocument {
        val entries = JSONArray()
        for (v in vitals.take(200)) {
            val obs = JSONObject()
                .put("resourceType", "Observation")
                .put("status", "final")
                .put("effectiveDateTime", isoUtc.format(Instant.ofEpochMilli(v.timestampMs)))
            if (v.type == VitalType.BLOOD_PRESSURE && v.secondaryValue != null) {
                obs.put(
                    "code",
                    JSONObject()
                        .put("coding", JSONArray().put(JSONObject().put("system", "http://loinc.org").put("code", "85354-9").put("display", "Blood pressure panel")))
                        .put("text", v.type.name)
                )
                val components = JSONArray()
                    .put(
                        JSONObject()
                            .put("code", JSONObject().put("coding", JSONArray().put(JSONObject().put("system", "http://loinc.org").put("code", "8480-6").put("display", "Systolic blood pressure"))))
                            .put("valueQuantity", JSONObject().put("value", v.primaryValue.toDouble()).put("unit", "mmHg"))
                    )
                    .put(
                        JSONObject()
                            .put("code", JSONObject().put("coding", JSONArray().put(JSONObject().put("system", "http://loinc.org").put("code", "8462-4").put("display", "Diastolic blood pressure"))))
                            .put("valueQuantity", JSONObject().put("value", v.secondaryValue.toDouble()).put("unit", "mmHg"))
                    )
                obs.put("component", components)
            } else {
                obs.put("code", JSONObject().put("text", v.type.name))
                obs.put("valueQuantity", JSONObject().put("value", v.primaryValue.toDouble()).put("unit", v.unit))
                if (v.secondaryValue != null) {
                    obs.put("secondaryValue", v.secondaryValue.toDouble())
                }
            }
            entries.put(JSONObject().put("resource", obs))
        }
        for (h in hrvSessions.take(100)) {
            val obs = JSONObject()
                .put("resourceType", "Observation")
                .put("status", "final")
                .put("effectiveDateTime", isoUtc.format(Instant.ofEpochMilli(h.timestampMs)))
                .put("code", JSONObject().put("text", "HRV_RMSSD"))
                .put("valueQuantity", JSONObject().put("value", h.rmssdMs.toDouble()).put("unit", "ms"))
            entries.put(JSONObject().put("resource", obs))
        }
        for (m in medications) {
            val stmt = JSONObject()
                .put("resourceType", "MedicationStatement")
                .put("status", if (m.active) "active" else "stopped")
                .put("medicationCodeableConcept", JSONObject().put("text", "${m.name} ${m.dosage}".trim()))
                .put("dosage", JSONArray().put(JSONObject().put("text", m.scheduleText)))
            entries.put(JSONObject().put("resource", stmt))
        }
        for (l in labs.take(200)) {
            val obs = JSONObject()
                .put("resourceType", "Observation")
                .put("status", "final")
                .put("effectiveDateTime", isoUtc.format(Instant.ofEpochMilli(l.testedAtMs)))
                .put("code", JSONObject().put("text", l.displayName))
                .put("valueQuantity", JSONObject().put("value", l.value.toDouble()).put("unit", l.unit))
            entries.put(JSONObject().put("resource", obs))
        }

        val bundle = JSONObject()
            .put("resourceType", "Bundle")
            .put("type", "collection")
            .put("timestamp", isoUtc.format(Instant.now()))
            .put("entry", entries)

        return ExportDocument(
            fileName = "vitallog_fhir_bundle_${System.currentTimeMillis() / 1000L}.fhir.json",
            mimeType = "application/fhir+json",
            content = bundle.toString(2)
        )
    }

    fun exportVitalsCsv(
        vitals: List<VitalMeasurementEntity>,
        hrvSessions: List<HrvSessionEntity>
    ): ExportDocument {
        val sb = StringBuilder(2048)
        sb.appendLine("timestamp_ms,iso_utc,category,primary_value,secondary_value,tertiary_value,unit,source,notes")
        for (h in hrvSessions) {
            sb.appendLine(
                String.format(
                    Locale.US,
                    "%d,%s,HRV_RMSSD,%.2f,%.1f,%.2f,ms,%s,%s",
                    h.timestampMs,
                    isoUtc.format(Instant.ofEpochMilli(h.timestampMs)),
                    h.rmssdMs,
                    h.meanHrBpm,
                    h.dfaAlpha1,
                    h.source.name,
                    csvSafe(h.notes)
                )
            )
        }
        for (v in vitals) {
            sb.appendLine(
                String.format(
                    Locale.US,
                    "%d,%s,%s,%.2f,%s,%s,%s,%s,%s",
                    v.timestampMs,
                    isoUtc.format(Instant.ofEpochMilli(v.timestampMs)),
                    v.type.name,
                    v.primaryValue,
                    v.secondaryValue?.let { String.format(Locale.US, "%.2f", it) } ?: "",
                    v.tertiaryValue?.let { String.format(Locale.US, "%.2f", it) } ?: "",
                    csvSafe(v.unit),
                    v.source.name,
                    csvSafe(v.notes)
                )
            )
        }
        return ExportDocument(
            fileName = "vitallog_biometrics_${System.currentTimeMillis() / 1000L}.csv",
            mimeType = "text/csv",
            content = sb.toString()
        )
    }

    /**
     * 7-Check Medical Privacy & Security Posture Audit (0-100).
     */
    fun evaluateSecurityAudit(
        hasZeroInternetPermission: Boolean,
        settings: VitalLogSettings,
        vaultChainValid: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): PrivacySecurityAuditReport {
        val recentBackup = settings.lastVaultExportMs > 0L && (nowMs - settings.lastVaultExportMs) <= 30L * 86_400_000L
        val iceConfigured = settings.iceContactName.isNotBlank() || settings.bloodType.isNotBlank()
        val pinConfigured = settings.appLockEnabled && settings.appLockPinHash.isNotBlank()

        val checks = listOf(
            SecurityAuditCheck("ZERO_INTERNET_APK", hasZeroInternetPermission, 25),
            SecurityAuditCheck("FLAG_SECURE_SHIELD", settings.flagSecureEnabled, 15),
            SecurityAuditCheck("PIN_VAULT_LOCK", pinConfigured, 20),
            SecurityAuditCheck("NO_CLOUD_BACKUP", true, 10), // Manifest allowBackup=false
            SecurityAuditCheck("VAULT_CHAIN_INTACT", vaultChainValid, 10),
            SecurityAuditCheck("RECENT_ENCRYPTED_EXPORT", recentBackup, 10),
            SecurityAuditCheck("ICE_EMERGENCY_CARD", iceConfigured, 10)
        )
        val score = checks.filter { it.passed }.sumOf { it.weight }.coerceIn(0, 100)
        return PrivacySecurityAuditReport(score0to100 = score, checks = checks)
    }

    private fun safeJsonString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        return obj.opt(key) as? String ?: ""
    }

    private fun safeJsonDouble(obj: JSONObject, key: String, defaultValue: Double): Double {
        if (!obj.has(key) || obj.isNull(key)) return defaultValue
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else defaultValue
    }

    private fun csvSafe(raw: String): String {
        val noBreaks = raw.replace('\n', ' ').replace('\r', ' ')
        val neutralized = if (noBreaks.isNotEmpty() && noBreaks[0] in charArrayOf('=', '+', '-', '@', '\t')) {
            "'$noBreaks"
        } else {
            noBreaks
        }
        val escaped = neutralized.replace("\"", "\"\"")
        return if (escaped.contains(',') || escaped.contains('"') || escaped.contains('\'')) "\"$escaped\"" else escaped
    }
}
