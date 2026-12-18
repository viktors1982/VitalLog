package com.vitallog.health.domain

import com.vitallog.health.data.local.ExternalLoadEntity
import com.vitallog.health.data.local.HrvSessionEntity
import com.vitallog.health.data.model.CouplingQuadrant
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.TrainingPrescription
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.zip.GZIPInputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

data class ParsedExternalWorkout(
    val startedAtMs: Long,
    val endedAtMs: Long,
    val modeName: String,
    val distanceMeters: Double,
    val elevationGainMeters: Double,
    val avgSpeedMps: Float,
    val effortLoad: Float
)

data class VektorLogImportResult(
    val importedWorkouts: Int,
    val dailyLoadDays: List<ExternalLoadEntity>,
    val latestCtl: Float,
    val latestAtl: Float,
    val latestTsb: Float,
    val latestAcwr: Float,
    val encryptedSource: Boolean
)

data class LoadRecoveryCouplingAnalysis(
    val ctlFitness: Float,
    val atlFatigue: Float,
    val tsbForm: Float,
    val acwrRatio: Float,
    val last7DaysLoad: Float,
    val hrvZScore: Float,
    val rhrDeltaBpm: Float,
    val quadrant: CouplingQuadrant,
    val prescription: TrainingPrescription,
    val lag0LoadToHrvCorr: Float?,
    val lag1LoadToHrvCorr: Float?,
    val lag2LoadToHrvCorr: Float?,
    val pairedDaysCount: Int
)

/**
 * Direct Offline Synergy Engine linking VektorLog (External Load: GPS / CTL / ATL / TSB / ACWR)
 * with VitalLog (Internal Recovery: HRV ln(rMSSD), RHR, Sleep, Temperature, SpO2).
 *
 * - Reads VektorLog `vektorlog_backup` JSON exports natively
 * - Transparently detects & decrypts VektorLog `.vlvault.json` AES-256-GCM vaults
 * - Replicates VektorLog's Banister Impulse-Response (42d CTL / 7d ATL / TSB / ACWR) model
 * - Computes the 2D Autonomic-Load Coupling Quadrant and Lag 0/1/2 Load-to-HRV Pearson correlation
 */
object VektorLogSynergyEngine {

    private const val VEKTORLOG_VAULT_FORMAT = "VEKTORLOG_VAULT_V1"
    private const val VEKTORLOG_KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val VEKTORLOG_CIPHER_LABEL = "AES-256-GCM"
    private const val VEKTORLOG_COMPRESSION_LABEL = "GZIP"
    private const val VEKTORLOG_VAULT_LEGACY_AAD = "VEKTORLOG_VAULT_V1|AES-256-GCM|GZIP"
    private const val CTL_TAU_DAYS = 42.0
    private const val ATL_TAU_DAYS = 7.0
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun isVektorLogEncryptedVault(rawContent: String): Boolean {
        val trimmed = rawContent.removePrefix("\uFEFF").trimStart()
        if (!trimmed.startsWith("{") || !trimmed.contains(VEKTORLOG_VAULT_FORMAT)) return false
        return runCatching {
            val root = JSONObject(trimmed)
            root.optString("format") == VEKTORLOG_VAULT_FORMAT && root.has("ciphertextB64")
        }.getOrDefault(false)
    }

    /**
     * Decrypts an encrypted VektorLog `.vlvault.json` export directly inside VitalLog (zero cloud).
     * Supports BOTH current VektorLog v2 header-bound AAD (`aadVersion >= 2`) and legacy v1 envelopes.
     */
    fun decryptVektorLogVault(vaultJson: String, passphrase: CharArray): String? {
        if (passphrase.isEmpty()) return null
        val root = runCatching { JSONObject(vaultJson.removePrefix("\uFEFF")) }.getOrNull() ?: return null
        val format = root.optString("format", "")
        if (format != VEKTORLOG_VAULT_FORMAT) return null

        val aadVersion = root.optInt("aadVersion", 1)
        val kdf = root.optString("kdf", if (aadVersion >= 2) "" else VEKTORLOG_KDF_ALGORITHM)
        val cipherLabel = root.optString("cipher", if (aadVersion >= 2) "" else VEKTORLOG_CIPHER_LABEL)
        val compression = root.optString("compression", if (aadVersion >= 2) "" else VEKTORLOG_COMPRESSION_LABEL)
        if (kdf != VEKTORLOG_KDF_ALGORITHM || cipherLabel != VEKTORLOG_CIPHER_LABEL || compression != VEKTORLOG_COMPRESSION_LABEL) {
            return null
        }

        val iterations = root.optInt("iterations", 120_000)
        if (iterations !in 1_000..1_000_000) return null
        val b64 = Base64.getDecoder()
        val salt = runCatching { b64.decode(root.getString("saltB64")) }.getOrNull() ?: return null
        val iv = runCatching { b64.decode(root.getString("ivB64")) }.getOrNull() ?: return null
        val ciphertext = runCatching { b64.decode(root.getString("ciphertextB64")) }.getOrNull() ?: return null
        if (salt.size < 8 || iv.size != 12 || ciphertext.size < 16) return null

        val createdAtUtc = root.optString("createdAtUtc", "")
        val aadBytes = if (aadVersion >= 2) {
            "$format|$kdf|$iterations|$cipherLabel|$compression|$createdAtUtc".toByteArray(StandardCharsets.UTF_8)
        } else {
            VEKTORLOG_VAULT_LEGACY_AAD.toByteArray(StandardCharsets.UTF_8)
        }

        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        val keyBytes = try {
            SecretKeyFactory.getInstance(VEKTORLOG_KDF_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }

        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(aadBytes)
            val compressed = cipher.doFinal(ciphertext)
            val out = ByteArrayOutputStream()
            GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = gis.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > 64 * 1024 * 1024) return null
                    out.write(buf, 0, n)
                }
            }
            String(out.toByteArray(), StandardCharsets.UTF_8)
        } catch (_: AEADBadTagException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            keyBytes.fill(0)
        }
    }

    /**
     * Parses a VektorLog full backup JSON (`format == "vektorlog_backup"`) and computes
     * daily Banister CTL / ATL / TSB / ACWR records matching VektorLog's TrainingLoadEngine.
     */
    fun importVektorLogBackupJson(
        rawJson: String,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        encryptedSource: Boolean = false
    ): VektorLogImportResult? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        if (root.optString("format") != "vektorlog_backup") return null
        val tracksArr = root.optJSONArray("tracks") ?: return null

        val workouts = mutableListOf<ParsedExternalWorkout>()
        for (i in 0 until tracksArr.length()) {
            val t = tracksArr.optJSONObject(i) ?: continue
            val mode = t.optString("transportMode", "WALKING").uppercase()
            val startedAtMs = t.optLong("startedAtMs", 0L)
            if (startedAtMs <= 0L) continue
            val pts = t.optJSONArray("points")

            var distM = 0.0
            var elevGainM = 0.0
            var minTs = startedAtMs
            var maxTs = t.optLong("endedAtMs", startedAtMs).coerceAtLeast(startedAtMs)
            if (pts != null && pts.length() >= 2) {
                var prevLat = Double.NaN
                var prevLon = Double.NaN
                var prevAlt = Double.NaN
                var prevTs = 0L
                for (j in 0 until pts.length()) {
                    val p = pts.optJSONObject(j) ?: continue
                    val ts = p.optLong("ts", 0L)
                    if (ts > 0L) {
                        if (ts < minTs) minTs = ts
                        if (ts > maxTs) maxTs = ts
                    }
                    val lat = p.optDouble("lat", Double.NaN)
                    val lon = p.optDouble("lon", Double.NaN)
                    val alt = p.optDouble("alt", Double.NaN)
                    if (prevLat.isFinite() && prevLon.isFinite() && lat.isFinite() && lon.isFinite()) {
                        val step = haversineMeters(prevLat, prevLon, lat, lon)
                        val dtSec = if (ts > prevTs && prevTs > 0L) (ts - prevTs) / 1000.0 else 0.0
                        val speedOk = if (dtSec > 0.0) (step / dtSec) <= 45.0 else step <= 500.0
                        if (step in 0.5..5000.0 && speedOk) distM += step
                    }
                    if (prevAlt.isFinite() && alt.isFinite()) {
                        val dAlt = alt - prevAlt
                        if (dAlt in 0.8..80.0) elevGainM += dAlt
                    }
                    if (lat.isFinite() && lon.isFinite()) {
                        prevLat = lat
                        prevLon = lon
                        if (ts > 0L) prevTs = ts
                    }
                    if (alt.isFinite()) prevAlt = alt
                }
            } else {
                // Fallback if summary fields were exported directly
                distM = t.optDouble("distanceMeters", 0.0).coerceAtLeast(0.0)
                elevGainM = t.optDouble("elevationGainM", 0.0).coerceAtLeast(0.0)
            }

            val safeEndMs = maxOf(maxTs, minTs)
            val durationMs = (safeEndMs - minTs).coerceAtLeast(60_000L)
            val avgSpeedMps = (distM / (durationMs / 1000.0)).toFloat().coerceIn(0f, 30f)
            val load = computeEffortLoad(
                modeName = mode,
                movingDurationMs = durationMs,
                distanceMeters = distM,
                elevationGainM = elevGainM,
                avgSpeedMps = avgSpeedMps
            )
            if (load > 0f) {
                workouts.add(
                    ParsedExternalWorkout(
                        startedAtMs = minTs,
                        endedAtMs = safeEndMs,
                        modeName = mode,
                        distanceMeters = distM,
                        elevationGainMeters = elevGainM,
                        avgSpeedMps = avgSpeedMps,
                        effortLoad = load
                    )
                )
            }
        }

        val dailyEntities = computeDailyBanisterSeries(
            workouts = workouts,
            source = DataSourceType.VEKTORLOG_IMPORT,
            today = today,
            zoneId = zoneId
        )
        val latest = dailyEntities.lastOrNull()
        return VektorLogImportResult(
            importedWorkouts = workouts.size,
            dailyLoadDays = dailyEntities,
            latestCtl = latest?.ctlFitness ?: 0f,
            latestAtl = latest?.atlFatigue ?: 0f,
            latestTsb = latest?.tsbForm ?: 0f,
            latestAcwr = latest?.acwrRatio ?: 0f,
            encryptedSource = encryptedSource
        )
    }

    /**
     * Computes GPS Effort Score matching VektorLog's `TrainingLoadEngine.computeTrackEffortLoad`.
     * Motorized commutes (Driving/Transit/Flight) yield 0 training load.
     */
    fun computeEffortLoad(
        modeName: String,
        movingDurationMs: Long,
        distanceMeters: Double,
        elevationGainM: Double,
        avgSpeedMps: Float
    ): Float {
        val normalized = modeName.uppercase()
        val activeFactor = when {
            normalized.contains("RUN") -> 1.15
            normalized.contains("CYCL") || normalized.contains("BIKE") -> 0.85
            normalized.contains("WALK") || normalized.contains("HIKE") -> 0.55
            normalized.contains("SWIM") || normalized.contains("ROW") || normalized.contains("STRENGTH") || normalized.contains("WORKOUT") -> 0.90
            else -> return 0f
        }
        val movingHours = (movingDurationMs / 3_600_000.0).coerceIn(0.0, 24.0)
        if (movingHours <= 0.001) return 0f

        val refSpeed = when {
            normalized.contains("RUN") -> 3.33
            normalized.contains("CYCL") || normalized.contains("BIKE") -> 7.5
            normalized.contains("WALK") || normalized.contains("HIKE") -> 1.4
            else -> 2.0
        }
        val effectiveSpeed = if (avgSpeedMps.isFinite() && avgSpeedMps > 0.2f) {
            avgSpeedMps.toDouble()
        } else if (distanceMeters > 10.0) {
            (distanceMeters / (movingHours * 3600.0)).coerceAtLeast(0.3)
        } else {
            refSpeed * 0.85
        }
        val intensityFactor = (effectiveSpeed / refSpeed).coerceIn(0.45, 1.45)
        val climbBonus = (elevationGainM.coerceAtLeast(0.0) / 100.0) * 6.5
        val baseLoad = movingHours * intensityFactor * intensityFactor * 85.0 * activeFactor
        return (baseLoad + climbBonus).toFloat().coerceIn(0f, 600f)
    }

    /**
     * Simulates 42-day CTL / 7-day ATL / TSB / ACWR from a list of workouts or daily loads.
     */
    fun computeDailyBanisterSeries(
        workouts: List<ParsedExternalWorkout>,
        source: DataSourceType,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): List<ExternalLoadEntity> {
        val dailyLoad = HashMap<LocalDate, Float>()
        val dailyDist = HashMap<LocalDate, Double>()
        val dailyMin = HashMap<LocalDate, Int>()
        val dailyCount = HashMap<LocalDate, Int>()
        var earliest = today.minusDays(89)

        for (w in workouts) {
            if (w.effortLoad <= 0f) continue
            val d = Instant.ofEpochMilli(w.startedAtMs).atZone(zoneId).toLocalDate()
            if (d.isAfter(today)) continue
            dailyLoad[d] = (dailyLoad[d] ?: 0f) + w.effortLoad
            dailyDist[d] = (dailyDist[d] ?: 0.0) + w.distanceMeters
            dailyMin[d] = (dailyMin[d] ?: 0) + ((w.endedAtMs - w.startedAtMs).coerceAtLeast(0L) / 60_000L).toInt()
            dailyCount[d] = (dailyCount[d] ?: 0) + 1
            if (d.isBefore(earliest)) earliest = d
        }

        val startDate = if (earliest.isBefore(today.minusDays(180))) today.minusDays(180) else earliest
        val alphaCtl = 1.0 - exp(-1.0 / CTL_TAU_DAYS)
        val alphaAtl = 1.0 - exp(-1.0 / ATL_TAU_DAYS)

        var ctl = 0.0
        var atl = 0.0
        val result = mutableListOf<ExternalLoadEntity>()
        val keepFrom = today.minusDays(59)
        var cursor = startDate

        while (!cursor.isAfter(today)) {
            val load = (dailyLoad[cursor] ?: 0f).toDouble()
            ctl += (load - ctl) * alphaCtl
            atl += (load - atl) * alphaAtl
            val tsb = ctl - atl
            val acwr = if (ctl >= 2.0) (atl / ctl).toFloat() else if (atl > 0.5) 1.0f else 0f

            if (!cursor.isBefore(keepFrom)) {
                result.add(
                    ExternalLoadEntity(
                        dateIso = cursor.toString(),
                        dailyLoad = load.toFloat(),
                        ctlFitness = ctl.toFloat(),
                        atlFatigue = atl.toFloat(),
                        tsbForm = tsb.toFloat(),
                        acwrRatio = acwr,
                        distanceMeters = dailyDist[cursor] ?: 0.0,
                        activeDurationMin = dailyMin[cursor] ?: 0,
                        sessionCount = dailyCount[cursor] ?: 0,
                        source = source,
                        updatedAtMs = nowMs
                    )
                )
            }
            cursor = cursor.plusDays(1)
        }
        return result
    }

    /**
     * Recomputes CTL/ATL/TSB/ACWR cleanly when adding or updating a single daily manual load entry.
     */
    fun recomputeWithDailyOverride(
        existingDays: List<ExternalLoadEntity>,
        date: LocalDate,
        dailyLoad: Float,
        distanceMeters: Double = 0.0,
        activeMinutes: Int = 0,
        source: DataSourceType = DataSourceType.MANUAL,
        today: LocalDate = LocalDate.now(),
        nowMs: Long = System.currentTimeMillis()
    ): List<ExternalLoadEntity> {
        val map = existingDays.associateBy { runCatching { LocalDate.parse(it.dateIso) }.getOrNull() }
            .filterKeys { it != null }
            .mapKeys { it.key!! }
            .toMutableMap()

        val existing = map[date]
        map[date] = ExternalLoadEntity(
            dateIso = date.toString(),
            dailyLoad = dailyLoad.coerceIn(0f, 800f),
            ctlFitness = 0f,
            atlFatigue = 0f,
            tsbForm = 0f,
            acwrRatio = 0f,
            distanceMeters = if (distanceMeters > 0.0) distanceMeters else (existing?.distanceMeters ?: 0.0),
            activeDurationMin = if (activeMinutes > 0) activeMinutes else (existing?.activeDurationMin ?: 0),
            sessionCount = (existing?.sessionCount ?: 0).coerceAtLeast(if (dailyLoad > 0f) 1 else 0),
            source = source,
            updatedAtMs = nowMs
        )

        val earliest = (map.keys.minOrNull() ?: today.minusDays(59)).let {
            if (it.isBefore(today.minusDays(180))) today.minusDays(180) else it
        }
        val startDate = if (earliest.isAfter(today.minusDays(59))) today.minusDays(59) else earliest
        val alphaCtl = 1.0 - exp(-1.0 / CTL_TAU_DAYS)
        val alphaAtl = 1.0 - exp(-1.0 / ATL_TAU_DAYS)

        var ctl = 0.0
        var atl = 0.0
        val out = mutableListOf<ExternalLoadEntity>()
        var cursor = startDate
        while (!cursor.isAfter(today)) {
            val src = map[cursor]
            val load = (src?.dailyLoad ?: 0f).toDouble()
            ctl += (load - ctl) * alphaCtl
            atl += (load - atl) * alphaAtl
            val tsb = ctl - atl
            val acwr = if (ctl >= 2.0) (atl / ctl).toFloat() else if (atl > 0.5) 1.0f else 0f
            out.add(
                ExternalLoadEntity(
                    dateIso = cursor.toString(),
                    dailyLoad = load.toFloat(),
                    ctlFitness = ctl.toFloat(),
                    atlFatigue = atl.toFloat(),
                    tsbForm = tsb.toFloat(),
                    acwrRatio = acwr,
                    distanceMeters = src?.distanceMeters ?: 0.0,
                    activeDurationMin = src?.activeDurationMin ?: 0,
                    sessionCount = src?.sessionCount ?: 0,
                    source = src?.source ?: source,
                    updatedAtMs = nowMs
                )
            )
            cursor = cursor.plusDays(1)
        }
        return out
    }

    /**
     * Synthesizes External VektorLog Load (ACWR, CTL, ATL, TSB) with Internal VitalLog Recovery
     * (HRV Z-Score, RHR deviation) into the 2D Autonomic-Load Coupling Quadrant and Daily Prescription.
     */
    fun analyzeCoupling(
        externalLoadDays: List<ExternalLoadEntity>,
        hrvSessions: List<HrvSessionEntity>,
        hrvZScore: Float,
        rhrDeltaBpm: Float,
        illnessWarningActive: Boolean,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): LoadRecoveryCouplingAnalysis {
        val sortedLoad = externalLoadDays.sortedBy { it.dateIso }
        val latest = sortedLoad.lastOrNull()
        var ctlVal = (latest?.ctlFitness ?: 0f).toDouble()
        var atlVal = (latest?.atlFatigue ?: 0f).toDouble()
        // Decay stale CTL/ATL forward to `today` when the last imported day is in the past
        val latestDate = latest?.let { runCatching { LocalDate.parse(it.dateIso) }.getOrNull() }
        if (latestDate != null && latestDate.isBefore(today)) {
            val missedDays = java.time.temporal.ChronoUnit.DAYS.between(latestDate, today).coerceIn(0L, 180L)
            if (missedDays > 0L) {
                val ctlDecay = exp(-missedDays.toDouble() / CTL_TAU_DAYS)
                val atlDecay = exp(-missedDays.toDouble() / ATL_TAU_DAYS)
                ctlVal *= ctlDecay
                atlVal *= atlDecay
            }
        }
        val ctl = ctlVal.toFloat()
        val atl = atlVal.toFloat()
        val tsb = (ctlVal - atlVal).toFloat()
        val acwr = if (ctlVal >= 2.0) (atlVal / ctlVal).toFloat() else if (atlVal > 0.5) 1.0f else 0f
        val cutoff7 = today.minusDays(6).toString()
        val todayIso = today.toString()
        val last7 = sortedLoad
            .filter { it.dateIso >= cutoff7 && it.dateIso <= todayIso }
            .sumOf { it.dailyLoad.toDouble() }
            .toFloat()

        val quadrant = when {
            illnessWarningActive || (acwr < 1.05f && hrvZScore <= -1.0f && rhrDeltaBpm >= 3.0f) ->
                CouplingQuadrant.NON_TRAINING_STRESSOR
            acwr >= 1.35f && (hrvZScore <= -0.75f || rhrDeltaBpm >= 4.0f) ->
                CouplingQuadrant.OVERREACHING_WARNING
            acwr >= 1.25f && hrvZScore > -0.75f ->
                CouplingQuadrant.FUNCTIONAL_OVERREACHING
            ctl >= 5f && tsb >= 5f && hrvZScore >= 0.35f ->
                CouplingQuadrant.PEAK_SUPERCOMPENSATION
            ctl >= 5f && acwr in 0.75f..1.30f && hrvZScore >= -0.50f ->
                CouplingQuadrant.PRODUCTIVE_ADAPTATION
            else -> CouplingQuadrant.DETRAINING_BASELINE
        }

        val prescription = when (quadrant) {
            CouplingQuadrant.PEAK_SUPERCOMPENSATION -> TrainingPrescription.HIGH_INTENSITY_OR_RACE
            CouplingQuadrant.PRODUCTIVE_ADAPTATION ->
                if (hrvZScore >= 0.0f) TrainingPrescription.THRESHOLD_TEMPO else TrainingPrescription.AEROBIC_BASE_Z2
            CouplingQuadrant.FUNCTIONAL_OVERREACHING -> TrainingPrescription.ACTIVE_RECOVERY_Z1
            CouplingQuadrant.OVERREACHING_WARNING -> TrainingPrescription.FULL_REST_AND_MONITOR
            CouplingQuadrant.NON_TRAINING_STRESSOR -> TrainingPrescription.FULL_REST_AND_MONITOR
            CouplingQuadrant.DETRAINING_BASELINE ->
                if (hrvZScore < -0.75f) TrainingPrescription.ACTIVE_RECOVERY_Z1 else TrainingPrescription.AEROBIC_BASE_Z2
        }

        // Daily average ln(rMSSD) mapped by date for lag 0/1/2 Pearson correlations
        val hrvByDate = hrvSessions
            .groupBy { Instant.ofEpochMilli(it.timestampMs).atZone(zoneId).toLocalDate() }
            .mapValues { (_, list) -> list.map { it.lnRmssd.toDouble() }.average() }

        val firstActiveLoadDate = sortedLoad
            .firstOrNull { it.dailyLoad > 0f }
            ?.let { runCatching { LocalDate.parse(it.dateIso) }.getOrNull() }

        val loadByDate = sortedLoad.mapNotNull { entry ->
            val d = runCatching { LocalDate.parse(entry.dateIso) }.getOrNull() ?: return@mapNotNull null
            if (firstActiveLoadDate != null && d.isBefore(firstActiveLoadDate)) return@mapNotNull null
            d to entry.dailyLoad.toDouble()
        }.toMap()

        val lag0 = pearsonLagCorrelation(loadByDate, hrvByDate, lagDays = 0)
        val lag1 = pearsonLagCorrelation(loadByDate, hrvByDate, lagDays = 1)
        val lag2 = pearsonLagCorrelation(loadByDate, hrvByDate, lagDays = 2)
        val paired = loadByDate.keys.count { d -> hrvByDate.containsKey(d.plusDays(1)) }

        return LoadRecoveryCouplingAnalysis(
            ctlFitness = ctl,
            atlFatigue = atl,
            tsbForm = tsb,
            acwrRatio = acwr,
            last7DaysLoad = last7,
            hrvZScore = hrvZScore,
            rhrDeltaBpm = rhrDeltaBpm,
            quadrant = quadrant,
            prescription = prescription,
            lag0LoadToHrvCorr = lag0,
            lag1LoadToHrvCorr = lag1,
            lag2LoadToHrvCorr = lag2,
            pairedDaysCount = paired
        )
    }

    internal fun pearsonLagCorrelation(
        loadByDate: Map<LocalDate, Double>,
        hrvByDate: Map<LocalDate, Double>,
        lagDays: Long
    ): Float? {
        val xs = mutableListOf<Double>()
        val ys = mutableListOf<Double>()
        for ((d, load) in loadByDate) {
            val y = hrvByDate[d.plusDays(lagDays)] ?: continue
            xs.add(load)
            ys.add(y)
        }
        if (xs.size < 4) return null
        val meanX = xs.average()
        val meanY = ys.average()
        var num = 0.0
        var denX = 0.0
        var denY = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - meanX
            val dy = ys[i] - meanY
            num += dx * dy
            denX += dx * dx
            denY += dy * dy
        }
        val denom = sqrt(denX * denY)
        if (denom <= 1e-9) return null
        return (num / denom).toFloat().coerceIn(-1f, 1f)
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
    }
}
