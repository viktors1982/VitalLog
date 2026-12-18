package com.vitallog.health.domain

import com.vitallog.health.data.local.FlightExposureEntity
import com.vitallog.health.data.model.DataSourceType
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil

enum class FlightLogParseError {
    EMPTY_INPUT,
    MALFORMED_JSON,
    UNSUPPORTED_FORMAT,
    UNSUPPORTED_VERSION,
    MISSING_FLIGHTS_ARRAY,
    NO_VALID_FLIGHTS
}

sealed interface FlightLogParseOutcome {
    data class Success(
        val flights: List<FlightExposureEntity>,
        val skippedInvalidCount: Int = 0,
        val exportedAtUtc: String = "",
        val persistedRolling12mMicroSv: Double? = null
    ) : FlightLogParseOutcome

    data class Failure(
        val error: FlightLogParseError,
        val message: String
    ) : FlightLogParseOutcome
}

enum class CosmicRadiationTier {
    NONE,
    LOW,
    MODERATE,
    ELEVATED,
    ABOVE_PUBLIC_LIMIT,
    ABOVE_AIRCREW_LIMIT
}

data class CosmicRadiationLedger(
    val rolling12mMicroSv: Double = 0.0,
    val rolling12mMilliSv: Double = 0.0,
    val lifetimeMicroSv: Double = 0.0,
    val lifetimeMilliSv: Double = 0.0,
    val publicAnnualLimitPct: Double = 0.0,
    val aircrewAnnualLimitPct: Double = 0.0,
    val rolling12mFlightCount: Int = 0,
    val lifetimeFlightCount: Int = 0,
    val totalDistanceKm: Double = 0.0,
    val tier: CosmicRadiationTier = CosmicRadiationTier.NONE
)

enum class CircadianShiftDirection {
    NONE,
    EASTWARD,
    WESTWARD
}

data class CircadianRecoveryStatus(
    val active: Boolean = false,
    val flightRoute: String = "",
    val aircraftCode: String = "",
    val timezoneDeltaHours: Double = 0.0,
    val direction: CircadianShiftDirection = CircadianShiftDirection.NONE,
    val totalRecoveryDays: Float = 0f,
    val elapsedDays: Float = 0f,
    val remainingDays: Float = 0f,
    val remainingHours: Int = 0,
    val progressPct: Float = 0f,
    val estimatedPhaseLagHours: Float = 0f,
    val arrivalTimeMs: Long = 0L
)

data class PostFlightConfounderStatus(
    val active: Boolean = false,
    val flightRoute: String = "",
    val aircraftCode: String = "",
    val hoursSinceLanding: Float = 0f,
    val hoursRemainingInWindow: Float = 0f,
    val maxCabinAltitudeM: Double = 0.0,
    val minCabinPressureHpa: Double = 0.0,
    val flightDurationMin: Int = 0,
    val maxTurbulenceG: Float = 1.0f,
    val reasons: List<String> = emptyList()
)

data class FlightSynergySummary(
    val hasFlights: Boolean = false,
    val totalFlights: Int = 0,
    val radiation: CosmicRadiationLedger = CosmicRadiationLedger(),
    val circadianRecovery: CircadianRecoveryStatus = CircadianRecoveryStatus(),
    val postFlightConfounder: PostFlightConfounderStatus = PostFlightConfounderStatus(),
    val recentFlights: List<FlightExposureEntity> = emptyList()
)

/**
 * Pure-Kotlin Offline Aviation Physiology Synergy Engine (`FlightLog → VitalLog`).
 *
 * - Parses FlightLog's native `FlightLogBackup` v1 JSON exports (zero cloud / zero internet)
 * - Tracks rolling 12-month & lifetime ionizing cosmic radiation against ICRP public (1 mSv/yr)
 *   and aircrew occupational (20 mSv/yr) limits
 * - Models active circadian phase-shift / jet-lag adjustment windows (~1.0d/h eastward, ~0.7d/h westward)
 * - Flags a 48h post-flight cabin hypoxia / travel stress confounder for Illness Radar & Recovery
 */
object FlightLogSynergyEngine {

    const val BACKUP_FORMAT = "FlightLogBackup"
    const val SUPPORTED_VERSION = 1

    const val ICRP_PUBLIC_ANNUAL_LIMIT_MICRO_SV = 1000.0      // 1.0 mSv / year (ICRP 103)
    const val ICRP_AIRCREW_ANNUAL_LIMIT_MICRO_SV = 20_000.0   // 20.0 mSv / year occupational reference

    const val MIN_CIRCADIAN_SHIFT_HOURS = 1.5
    const val EASTWARD_DAYS_PER_HOUR = 1.0
    const val WESTWARD_DAYS_PER_HOUR = 0.7
    const val MAX_EASTWARD_RECOVERY_DAYS = 12.0
    const val MAX_WESTWARD_RECOVERY_DAYS = 9.0

    const val CONFOUNDER_WINDOW_HOURS = 48L
    const val CONFOUNDER_CABIN_ALT_THRESHOLD_M = 1500.0
    const val CONFOUNDER_CABIN_PRESSURE_THRESHOLD_HPA = 850.0
    const val MIN_PLAUSIBLE_CABIN_PRESSURE_HPA = 100.0
    const val MAX_PLAUSIBLE_CABIN_PRESSURE_HPA = 1200.0
    const val CONFOUNDER_MIN_DURATION_MS = 2L * 3_600_000L

    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L
    private const val ROLLING_12M_MS = 365L * DAY_MS

    private val isoUtc = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    /**
     * Parses a `FlightLogBackup` v1 JSON string produced by `FlightLog`'s `FlightExporter.toBackupJson`.
     * Gracefully tolerates missing/optional fields and rejects malformed JSON or wrong formats with clear errors.
     */
    fun parseFlightLogBackupJson(
        rawJson: String,
        importedAtMs: Long = System.currentTimeMillis(),
        source: DataSourceType = DataSourceType.FLIGHTLOG_IMPORT
    ): FlightLogParseOutcome {
        val cleaned = rawJson.trim().removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) {
            return FlightLogParseOutcome.Failure(
                FlightLogParseError.EMPTY_INPUT,
                "Backup file is empty."
            )
        }
        val root = try {
            JSONObject(cleaned)
        } catch (e: Exception) {
            return FlightLogParseOutcome.Failure(
                FlightLogParseError.MALFORMED_JSON,
                "Malformed JSON: ${e.message ?: "unable to parse object"}"
            )
        }

        val format = safeOptString(root, "format")
        if (format != BACKUP_FORMAT) {
            return FlightLogParseOutcome.Failure(
                FlightLogParseError.UNSUPPORTED_FORMAT,
                "Unsupported backup format '${format.ifBlank { "unknown" }}' (expected '$BACKUP_FORMAT')."
            )
        }

        if (root.has("version") && !root.isNull("version")) {
            val version = parseExactInt(root.opt("version"))
            if (version != SUPPORTED_VERSION) {
                return FlightLogParseOutcome.Failure(
                    FlightLogParseError.UNSUPPORTED_VERSION,
                    "Unsupported FlightLogBackup version '${root.opt("version")}' (supported: v$SUPPORTED_VERSION)."
                )
            }
        }

        val flightsArr = root.optJSONArray("flights")
            ?: return FlightLogParseOutcome.Failure(
                FlightLogParseError.MISSING_FLIGHTS_ARRAY,
                "Missing 'flights' array in FlightLogBackup."
            )

        val exportedAtUtc = safeOptString(root, "exportedAt")
        val deduped = LinkedHashMap<String, FlightExposureEntity>()
        var skippedInvalid = 0

        for (i in 0 until flightsArr.length()) {
            val fo = flightsArr.optJSONObject(i)
            if (fo == null) {
                skippedInvalid++
                continue
            }

            val pointsArr = fo.optJSONArray("points")
            var minPointTs = Long.MAX_VALUE
            var maxPointTs = 0L
            var maxPointCabinAlt = 0.0
            var minPointCabinHpa = 0.0
            var maxPointVertG = 0.0

            if (pointsArr != null) {
                for (k in 0 until pointsArr.length()) {
                    val po = pointsArr.optJSONObject(k) ?: continue
                    val ptTs = safeOptLong(po, "t", 0L)
                    if (ptTs > 0L) {
                        if (ptTs < minPointTs) minPointTs = ptTs
                        if (ptTs > maxPointTs) maxPointTs = ptTs
                    }
                    val ca = safeOptDouble(po, "ca", 0.0)
                    if (ca > maxPointCabinAlt) maxPointCabinAlt = ca
                    val cp = safeOptDouble(po, "cp", 0.0)
                    if (cp in MIN_PLAUSIBLE_CABIN_PRESSURE_HPA..MAX_PLAUSIBLE_CABIN_PRESSURE_HPA &&
                        (minPointCabinHpa == 0.0 || cp < minPointCabinHpa)
                    ) {
                        minPointCabinHpa = cp
                    }
                    val vg = safeOptDouble(po, "vg", 0.0)
                    if (vg > maxPointVertG) maxPointVertG = vg
                }
            }

            val rawStartMs = safeOptLong(fo, "startTimeMs", 0L)
            val startTimeMs = when {
                rawStartMs > 0L -> rawStartMs
                minPointTs != Long.MAX_VALUE -> minPointTs
                else -> {
                    skippedInvalid++
                    continue
                }
            }

            val scheduledMin = safeOptInt(fo, "scheduledDurationMin", 0).coerceIn(0, 48 * 60)
            val scheduledDurationMs = scheduledMin * 60_000L
            val rawEndMs = safeOptLong(fo, "endTimeMs", 0L)
            val endTimeMs = when {
                rawEndMs >= startTimeMs && rawEndMs > 0L -> rawEndMs
                maxPointTs >= startTimeMs && maxPointTs > 0L -> maxPointTs
                scheduledMin > 0 && startTimeMs <= Long.MAX_VALUE - scheduledDurationMs -> startTimeMs + scheduledDurationMs
                else -> startTimeMs
            }

            val originIata = safeOptString(fo, "originIata").trim().uppercase().take(8)
            val destIata = safeOptString(fo, "destIata").trim().uppercase().take(8)
            val aircraftCode = safeOptString(fo, "aircraftCode").trim().uppercase().take(12)

            val rawDistFlown = safeOptDouble(fo, "distanceFlownM", 0.0).coerceAtLeast(0.0)
            val rawGcDist = safeOptDouble(fo, "greatCircleDistanceM", 0.0).coerceAtLeast(0.0)
            val distanceFlownM = if (rawDistFlown > 0.0) rawDistFlown else rawGcDist

            val rawCabinAlt = safeOptDouble(fo, "maxCabinAltitudeM", 0.0)
            val maxCabinAltitudeM = (if (rawCabinAlt > 0.0) rawCabinAlt else maxPointCabinAlt)
                .coerceIn(0.0, 15_000.0)

            val rawCabinHpa = safeOptDouble(fo, "minCabinPressureHpa", 0.0)
            val validTopLevelHpa = rawCabinHpa.takeIf {
                it in MIN_PLAUSIBLE_CABIN_PRESSURE_HPA..MAX_PLAUSIBLE_CABIN_PRESSURE_HPA
            } ?: 0.0
            val minCabinPressureHpa = if (validTopLevelHpa > 0.0) validTopLevelHpa else minPointCabinHpa

            val cosmicDoseMicroSv = safeOptDouble(fo, "cosmicDoseMicroSv", 0.0)
                .coerceIn(0.0, 50_000.0)

            val timezoneDeltaHours = safeOptDouble(fo, "timezoneDeltaHours", 0.0)
                .coerceIn(-14.0, 14.0)

            val rawTurbG = safeOptDouble(fo, "maxTurbulenceG", 0.0)
            val maxTurbulenceG = (when {
                rawTurbG > 0.0 -> rawTurbG
                maxPointVertG > 0.0 -> maxPointVertG
                else -> 1.0
            }).toFloat().coerceIn(0.0f, 10.0f)

            val keyOrigin = originIata.ifBlank { "UNK" }
            val keyDest = destIata.ifBlank { "UNK" }
            val flightKey = "FL_${startTimeMs}_${keyOrigin}_${keyDest}"

            deduped[flightKey] = FlightExposureEntity(
                flightKey = flightKey,
                startTimeMs = startTimeMs,
                endTimeMs = endTimeMs,
                originIata = originIata,
                destIata = destIata,
                aircraftCode = aircraftCode,
                distanceFlownM = distanceFlownM,
                maxCabinAltitudeM = maxCabinAltitudeM,
                minCabinPressureHpa = minCabinPressureHpa,
                cosmicDoseMicroSv = cosmicDoseMicroSv,
                timezoneDeltaHours = timezoneDeltaHours,
                maxTurbulenceG = maxTurbulenceG,
                source = source,
                importedAtMs = importedAtMs
            )
        }

        val parsed = deduped.values.sortedByDescending { it.endTimeMs }
        if (parsed.isEmpty()) {
            return FlightLogParseOutcome.Failure(
                FlightLogParseError.NO_VALID_FLIGHTS,
                "No valid flight records found in FlightLogBackup."
            )
        }

        return FlightLogParseOutcome.Success(
            flights = parsed,
            skippedInvalidCount = skippedInvalid,
            exportedAtUtc = exportedAtUtc
        )
    }

    /**
     * Evaluates all 3 aviation physiology insights from locally persisted flights:
     * 1. Ionizing Cosmic Radiation Cumulative Ledger (12-month & lifetime vs ICRP 1 mSv / 20 mSv)
     * 2. Active Circadian Phase-Shift / Jet-Lag Recovery Window
     * 3. Active 48h Post-Flight Cabin Hypoxia / Travel Stress Confounder
     */
    fun evaluate(
        flights: List<FlightExposureEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): FlightSynergySummary {
        if (flights.isEmpty()) return FlightSynergySummary()

        val sorted = flights.sortedByDescending { it.endTimeMs }
        val radiation = computeRadiationLedger(sorted, nowMs)
        val circadian = computeCircadianRecovery(sorted, nowMs)
        val confounder = computePostFlightConfounder(sorted, nowMs)

        return FlightSynergySummary(
            hasFlights = true,
            totalFlights = sorted.size,
            radiation = radiation,
            circadianRecovery = circadian,
            postFlightConfounder = confounder,
            recentFlights = sorted.take(10)
        )
    }

    fun computeRadiationLedger(
        flights: List<FlightExposureEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): CosmicRadiationLedger {
        if (flights.isEmpty()) return CosmicRadiationLedger()
        val cutoff12m = nowMs - ROLLING_12M_MS

        var rolling12mMicroSv = 0.0
        var rollingCount = 0
        var lifetimeMicroSv = 0.0
        var totalDistanceM = 0.0

        for (f in flights) {
            val dose = f.cosmicDoseMicroSv.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val dist = f.distanceFlownM.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            lifetimeMicroSv += dose
            totalDistanceM += dist
            if (f.endTimeMs >= cutoff12m && f.startTimeMs <= nowMs + DAY_MS) {
                rolling12mMicroSv += dose
                rollingCount++
            }
        }

        val publicPct = (rolling12mMicroSv / ICRP_PUBLIC_ANNUAL_LIMIT_MICRO_SV) * 100.0
        val aircrewPct = (rolling12mMicroSv / ICRP_AIRCREW_ANNUAL_LIMIT_MICRO_SV) * 100.0

        val tier = when {
            rolling12mMicroSv <= 0.0 && lifetimeMicroSv <= 0.0 -> CosmicRadiationTier.NONE
            rolling12mMicroSv >= ICRP_AIRCREW_ANNUAL_LIMIT_MICRO_SV -> CosmicRadiationTier.ABOVE_AIRCREW_LIMIT
            rolling12mMicroSv >= ICRP_PUBLIC_ANNUAL_LIMIT_MICRO_SV -> CosmicRadiationTier.ABOVE_PUBLIC_LIMIT
            rolling12mMicroSv >= 700.0 -> CosmicRadiationTier.ELEVATED
            rolling12mMicroSv >= 250.0 -> CosmicRadiationTier.MODERATE
            else -> CosmicRadiationTier.LOW
        }

        return CosmicRadiationLedger(
            rolling12mMicroSv = rolling12mMicroSv,
            rolling12mMilliSv = rolling12mMicroSv / 1000.0,
            lifetimeMicroSv = lifetimeMicroSv,
            lifetimeMilliSv = lifetimeMicroSv / 1000.0,
            publicAnnualLimitPct = publicPct,
            aircrewAnnualLimitPct = aircrewPct,
            rolling12mFlightCount = rollingCount,
            lifetimeFlightCount = flights.size,
            totalDistanceKm = totalDistanceM / 1000.0,
            tier = tier
        )
    }

    /**
     * Computes circadian adjustment window duration in days for a given timezone delta:
     * - Eastward (`delta > 0`, phase advance): ~1.0 day per hour, capped at 12.0 days
     * - Westward (`delta < 0`, phase delay): ~0.7 days per hour, capped at 9.0 days
     * - Below 1.5h shift: 0.0 days
     */
    fun computeCircadianWindowDays(timezoneDeltaHours: Double): Double {
        if (!timezoneDeltaHours.isFinite()) return 0.0
        val absDelta = abs(timezoneDeltaHours)
        if (absDelta < MIN_CIRCADIAN_SHIFT_HOURS) return 0.0
        return if (timezoneDeltaHours > 0.0) {
            (absDelta * EASTWARD_DAYS_PER_HOUR).coerceAtMost(MAX_EASTWARD_RECOVERY_DAYS)
        } else {
            (absDelta * WESTWARD_DAYS_PER_HOUR).coerceAtMost(MAX_WESTWARD_RECOVERY_DAYS)
        }
    }

    fun computeCircadianRecovery(
        flights: List<FlightExposureEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): CircadianRecoveryStatus {
        val landedShiftingDesc = flights
            .filter { f ->
                f.endTimeMs in 1L..nowMs &&
                    f.timezoneDeltaHours.isFinite() &&
                    computeCircadianWindowDays(f.timezoneDeltaHours) > 0.0
            }
            .sortedByDescending { it.endTimeMs }

        val latestShifting = landedShiftingDesc.firstOrNull() ?: return CircadianRecoveryStatus()
        val latestIsEastward = latestShifting.timezoneDeltaHours > 0.0

        // Walk backward through same-direction shifting flights, stopping at any opposing-direction
        // shift (e.g. a return trip supersedes prior outbound jet-lag), and pick the active flight
        // with the longest remaining adaptation window so a small connecting hop never hides a major shift.
        var dominantFlight: FlightExposureEntity? = null
        var dominantRemainingDays = 0.0
        for (f in landedShiftingDesc) {
            val isEastward = f.timezoneDeltaHours > 0.0
            if (isEastward != latestIsEastward) break
            val totalDays = computeCircadianWindowDays(f.timezoneDeltaHours)
            val elapsedDays = ((nowMs - f.endTimeMs).toDouble() / DAY_MS).coerceAtLeast(0.0)
            val remainingDays = totalDays - elapsedDays
            if (remainingDays > dominantRemainingDays) {
                dominantRemainingDays = remainingDays
                dominantFlight = f
            }
        }
        val latestActiveShifting = dominantFlight ?: return CircadianRecoveryStatus()

        val totalDays = computeCircadianWindowDays(latestActiveShifting.timezoneDeltaHours)
        val elapsedDays = ((nowMs - latestActiveShifting.endTimeMs).toDouble() / DAY_MS).coerceAtLeast(0.0)
        val remainingDays = (totalDays - elapsedDays).coerceAtLeast(0.0)
        if (remainingDays <= 0.0) return CircadianRecoveryStatus()

        val direction = if (latestActiveShifting.timezoneDeltaHours > 0.0) {
            CircadianShiftDirection.EASTWARD
        } else {
            CircadianShiftDirection.WESTWARD
        }
        val progress = (elapsedDays / totalDays).toFloat().coerceIn(0f, 1f)
        val phaseLagHours = (abs(latestActiveShifting.timezoneDeltaHours) * (remainingDays / totalDays))
            .toFloat()
            .coerceAtLeast(0f)

        return CircadianRecoveryStatus(
            active = true,
            flightRoute = formatRoute(latestActiveShifting.originIata, latestActiveShifting.destIata),
            aircraftCode = latestActiveShifting.aircraftCode,
            timezoneDeltaHours = latestActiveShifting.timezoneDeltaHours,
            direction = direction,
            totalRecoveryDays = totalDays.toFloat(),
            elapsedDays = elapsedDays.toFloat(),
            remainingDays = remainingDays.toFloat(),
            remainingHours = ceil(remainingDays * 24.0).toInt().coerceAtLeast(1),
            progressPct = progress,
            estimatedPhaseLagHours = phaseLagHours,
            arrivalTimeMs = latestActiveShifting.endTimeMs
        )
    }

    /**
     * Checks whether a single flight meets cabin hypoxia / physiological travel stress criteria:
     * - Peak cabin altitude >= 1500 m, OR
     * - Min cabin pressure <= 850 hPa (when barometer pressure > 0 was recorded), OR
     * - Flight duration >= 2 hours.
     */
    fun qualifyingConfounderReasons(flight: FlightExposureEntity): List<String> {
        val reasons = mutableListOf<String>()
        if (flight.maxCabinAltitudeM.isFinite() && flight.maxCabinAltitudeM >= CONFOUNDER_CABIN_ALT_THRESHOLD_M) {
            reasons.add("CABIN_ALTITUDE")
        }
        if (flight.minCabinPressureHpa.isFinite() &&
            flight.minCabinPressureHpa in MIN_PLAUSIBLE_CABIN_PRESSURE_HPA..CONFOUNDER_CABIN_PRESSURE_THRESHOLD_HPA
        ) {
            reasons.add("LOW_CABIN_PRESSURE")
        }
        val durationMs = (flight.endTimeMs - flight.startTimeMs).coerceAtLeast(0L)
        if (durationMs >= CONFOUNDER_MIN_DURATION_MS) {
            reasons.add("FLIGHT_DURATION")
        }
        return reasons
    }

    fun computePostFlightConfounder(
        flights: List<FlightExposureEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): PostFlightConfounderStatus {
        val windowMs = CONFOUNDER_WINDOW_HOURS * HOUR_MS
        val qualifying = flights
            .filter { f ->
                val elapsed = nowMs - f.endTimeMs
                f.endTimeMs > 0L && elapsed in 0L..windowMs && qualifyingConfounderReasons(f).isNotEmpty()
            }
            .maxByOrNull { it.endTimeMs }
            ?: return PostFlightConfounderStatus()

        val elapsedMs = (nowMs - qualifying.endTimeMs).coerceAtLeast(0L)
        val hoursSince = elapsedMs.toFloat() / HOUR_MS.toFloat()
        val hoursRemaining = (CONFOUNDER_WINDOW_HOURS.toFloat() - hoursSince).coerceAtLeast(0f)
        val durationMin = ((qualifying.endTimeMs - qualifying.startTimeMs).coerceAtLeast(0L) / 60_000L).toInt()

        return PostFlightConfounderStatus(
            active = true,
            flightRoute = formatRoute(qualifying.originIata, qualifying.destIata),
            aircraftCode = qualifying.aircraftCode,
            hoursSinceLanding = hoursSince,
            hoursRemainingInWindow = hoursRemaining,
            maxCabinAltitudeM = qualifying.maxCabinAltitudeM,
            minCabinPressureHpa = qualifying.minCabinPressureHpa,
            flightDurationMin = durationMin,
            maxTurbulenceG = qualifying.maxTurbulenceG,
            reasons = qualifyingConfounderReasons(qualifying)
        )
    }

    /**
     * Generates a realistic `FlightLogBackup` v1 JSON containing 3 flights (`RIX→LHR`, `LHR→JFK`, `RIX→NRT`)
     * so users can test the complete offline `FlightLog → VitalLog` synergy pipeline in one tap.
     */
    fun createDemoBackupJson(nowMs: Long = System.currentTimeMillis()): String {
        val rixLhrEnd = nowMs - 45L * DAY_MS
        val rixLhrStart = rixLhrEnd - 175L * 60_000L // 2h 55m

        val lhrJfkEnd = nowMs - 14L * DAY_MS
        val lhrJfkStart = lhrJfkEnd - 470L * 60_000L // 7h 50m

        val rixNrtEnd = nowMs - 14L * HOUR_MS        // Landed 14h ago -> active 48h confounder & +7h eastward jet-lag
        val rixNrtStart = rixNrtEnd - 645L * 60_000L // 10h 45m

        val flightsArr = JSONArray()
            .put(
                JSONObject()
                    .put("title", "RIX → LHR · BT651")
                    .put("flightNumber", "BT651")
                    .put("airline", "airBaltic")
                    .put("aircraftCode", "A223")
                    .put("originIata", "RIX")
                    .put("destIata", "LHR")
                    .put("startTimeMs", rixLhrStart)
                    .put("endTimeMs", rixLhrEnd)
                    .put("scheduledDurationMin", 175)
                    .put("distanceFlownM", 1_680_000.0)
                    .put("greatCircleDistanceM", 1_672_000.0)
                    .put("maxAltitudeM", 11_582.0)
                    .put("maxCabinAltitudeM", 1_950.0)
                    .put("minCabinPressureHpa", 800.5)
                    .put("maxTurbulenceG", 1.28)
                    .put("cosmicDoseMicroSv", 14.8)
                    .put("timezoneDeltaHours", -2.0)
                    .put("isSimulated", true)
            )
            .put(
                JSONObject()
                    .put("title", "LHR → JFK · BA175")
                    .put("flightNumber", "BA175")
                    .put("airline", "British Airways")
                    .put("aircraftCode", "B789")
                    .put("originIata", "LHR")
                    .put("destIata", "JFK")
                    .put("startTimeMs", lhrJfkStart)
                    .put("endTimeMs", lhrJfkEnd)
                    .put("scheduledDurationMin", 470)
                    .put("distanceFlownM", 5_565_000.0)
                    .put("greatCircleDistanceM", 5_540_000.0)
                    .put("maxAltitudeM", 11_887.0)
                    .put("maxCabinAltitudeM", 1_829.0)
                    .put("minCabinPressureHpa", 812.0)
                    .put("maxTurbulenceG", 1.42)
                    .put("cosmicDoseMicroSv", 46.5)
                    .put("timezoneDeltaHours", -5.0)
                    .put("isSimulated", true)
            )
            .put(
                JSONObject()
                    .put("title", "RIX → NRT · JL414")
                    .put("flightNumber", "JL414")
                    .put("airline", "Japan Airlines")
                    .put("aircraftCode", "A359")
                    .put("originIata", "RIX")
                    .put("destIata", "NRT")
                    .put("startTimeMs", rixNrtStart)
                    .put("endTimeMs", rixNrtEnd)
                    .put("scheduledDurationMin", 645)
                    .put("distanceFlownM", 8_340_000.0)
                    .put("greatCircleDistanceM", 8_210_000.0)
                    .put("maxAltitudeM", 12_192.0)
                    .put("maxCabinAltitudeM", 1_890.0)
                    .put("minCabinPressureHpa", 806.0)
                    .put("maxTurbulenceG", 1.36)
                    .put("cosmicDoseMicroSv", 68.2)
                    .put("timezoneDeltaHours", 7.0)
                    .put("isSimulated", true)
            )

        return JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", SUPPORTED_VERSION)
            .put("exportedAt", isoUtc.format(Instant.ofEpochMilli(nowMs)))
            .put("flights", flightsArr)
            .toString(2)
    }

    /**
     * Parses the built-in 3-flight demo backup and assigns stable `DEMO_*` keys so repeated 1-tap imports
     * update cleanly in place without creating duplicate rows.
     */
    fun createDemoFlights(nowMs: Long = System.currentTimeMillis()): List<FlightExposureEntity> {
        val outcome = parseFlightLogBackupJson(
            rawJson = createDemoBackupJson(nowMs),
            importedAtMs = nowMs,
            source = DataSourceType.SIMULATOR
        )
        return when (outcome) {
            is FlightLogParseOutcome.Success -> outcome.flights.map { f ->
                f.copy(flightKey = "DEMO_${f.originIata}_${f.destIata}")
            }
            is FlightLogParseOutcome.Failure -> emptyList()
        }
    }

    fun formatRoute(originIata: String, destIata: String): String {
        val o = originIata.trim().uppercase()
        val d = destIata.trim().uppercase()
        return when {
            o.isNotBlank() && d.isNotBlank() -> "$o→$d"
            o.isNotBlank() -> o
            d.isNotBlank() -> d
            else -> "FLIGHT"
        }
    }

    /**
     * Converts floating-point post-flight elapsed hours into complementary integer display hours
     * (`elapsedHours + remainingHours == 48`) so UI copy never shows inconsistent sums like `15h ago · 34h left`.
     */
    fun complementaryConfounderHours(hoursSinceLanding: Float): Pair<Int, Int> {
        val safeElapsed = if (hoursSinceLanding.isFinite()) hoursSinceLanding.coerceIn(0f, CONFOUNDER_WINDOW_HOURS.toFloat()) else 0f
        val elapsedH = kotlin.math.floor(safeElapsed.toDouble()).toInt().coerceIn(0, CONFOUNDER_WINDOW_HOURS.toInt())
        val remainingH = (CONFOUNDER_WINDOW_HOURS.toInt() - elapsedH).coerceAtLeast(0)
        return elapsedH to remainingH
    }

    private fun parseExactInt(raw: Any?): Int? = when (raw) {
        is Int -> raw
        is Long -> if (raw in Int.MIN_VALUE..Int.MAX_VALUE) raw.toInt() else null
        is Number -> {
            val d = raw.toDouble()
            if (d.isFinite() && d == kotlin.math.floor(d) && d >= Int.MIN_VALUE && d <= Int.MAX_VALUE) d.toInt() else null
        }
        is String -> raw.trim().toIntOrNull()
        else -> null
    }

    private fun safeOptString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        return obj.opt(key) as? String ?: ""
    }

    private fun safeOptDouble(obj: JSONObject, key: String, defaultValue: Double): Double {
        if (!obj.has(key) || obj.isNull(key)) return defaultValue
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else defaultValue
    }

    private fun safeOptLong(obj: JSONObject, key: String, defaultValue: Long): Long {
        if (!obj.has(key) || obj.isNull(key)) return defaultValue
        val raw = obj.opt(key)
        return when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull() ?: defaultValue
            else -> defaultValue
        }
    }

    private fun safeOptInt(obj: JSONObject, key: String, defaultValue: Int): Int {
        if (!obj.has(key) || obj.isNull(key)) return defaultValue
        val raw = obj.opt(key)
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull() ?: defaultValue
            else -> defaultValue
        }
    }
}
