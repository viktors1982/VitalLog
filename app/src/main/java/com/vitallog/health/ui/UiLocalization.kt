package com.vitallog.health.ui

import androidx.annotation.StringRes
import com.vitallog.health.R
import com.vitallog.health.data.model.BiologicalSex
import com.vitallog.health.data.model.BloodPressureCategory
import com.vitallog.health.data.model.CouplingQuadrant
import com.vitallog.health.data.model.LabFlag
import com.vitallog.health.data.model.ReadinessTier
import com.vitallog.health.data.model.TrainingPrescription
import com.vitallog.health.domain.CircadianShiftDirection
import com.vitallog.health.domain.CosmicRadiationTier
import com.vitallog.health.domain.DfaAlpha1Zone
import com.vitallog.health.domain.FlightLogParseError

@StringRes
fun ReadinessTier.labelRes(): Int = when (this) {
    ReadinessTier.PEAK -> R.string.tier_peak
    ReadinessTier.OPTIMAL -> R.string.tier_optimal
    ReadinessTier.MODERATE -> R.string.tier_moderate
    ReadinessTier.STRAINED -> R.string.tier_strained
    ReadinessTier.RECOVERY_NEEDED -> R.string.tier_recovery
}

@StringRes
fun CouplingQuadrant.labelRes(): Int = when (this) {
    CouplingQuadrant.PEAK_SUPERCOMPENSATION -> R.string.quad_peak
    CouplingQuadrant.PRODUCTIVE_ADAPTATION -> R.string.quad_productive
    CouplingQuadrant.FUNCTIONAL_OVERREACHING -> R.string.quad_functional
    CouplingQuadrant.OVERREACHING_WARNING -> R.string.quad_warning
    CouplingQuadrant.NON_TRAINING_STRESSOR -> R.string.quad_stressor
    CouplingQuadrant.DETRAINING_BASELINE -> R.string.quad_detraining
}

@StringRes
fun TrainingPrescription.labelRes(): Int = when (this) {
    TrainingPrescription.HIGH_INTENSITY_OR_RACE -> R.string.rx_high_intensity
    TrainingPrescription.THRESHOLD_TEMPO -> R.string.rx_threshold
    TrainingPrescription.AEROBIC_BASE_Z2 -> R.string.rx_aerobic_z2
    TrainingPrescription.ACTIVE_RECOVERY_Z1 -> R.string.rx_recovery_z1
    TrainingPrescription.FULL_REST_AND_MONITOR -> R.string.rx_full_rest
}

@StringRes
fun BloodPressureCategory.labelRes(): Int = when (this) {
    BloodPressureCategory.NORMAL -> R.string.bp_normal
    BloodPressureCategory.ELEVATED -> R.string.bp_elevated
    BloodPressureCategory.HYPERTENSION_STAGE_1 -> R.string.bp_stage1
    BloodPressureCategory.HYPERTENSION_STAGE_2 -> R.string.bp_stage2
    BloodPressureCategory.HYPERTENSIVE_CRISIS -> R.string.bp_crisis
    BloodPressureCategory.HYPOTENSION -> R.string.bp_hypotension
}

@StringRes
fun DfaAlpha1Zone.labelRes(): Int = when (this) {
    DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2 -> R.string.hrv_dfa_zone_aerobic
    DfaAlpha1Zone.AEROBIC_THRESHOLD_VT1 -> R.string.hrv_dfa_zone_threshold
    DfaAlpha1Zone.ANAEROBIC_OR_FATIGUE -> R.string.hrv_dfa_zone_anaerobic
}

@StringRes
fun orthostaticStatusLabelRes(statusCode: String): Int = when (statusCode) {
    "SYMPATHETIC_OVERREACH" -> R.string.hrv_ortho_overreach
    "MODERATE_FATIGUE" -> R.string.hrv_ortho_moderate
    "PARASYMPATHETIC_SATURATION" -> R.string.hrv_ortho_saturation
    else -> R.string.hrv_ortho_balanced
}

@StringRes
fun LabFlag.labelRes(): Int = when (this) {
    LabFlag.OPTIMAL -> R.string.lab_flag_optimal
    LabFlag.BORDERLINE -> R.string.lab_flag_borderline
    LabFlag.LOW -> R.string.lab_flag_low
    LabFlag.HIGH -> R.string.lab_flag_high
    LabFlag.CRITICAL_LOW -> R.string.lab_flag_critical_low
    LabFlag.CRITICAL_HIGH -> R.string.lab_flag_critical_high
}

@StringRes
fun BiologicalSex.labelRes(): Int = when (this) {
    BiologicalSex.MALE -> R.string.sex_male
    BiologicalSex.FEMALE -> R.string.sex_female
    BiologicalSex.UNSPECIFIED -> R.string.sex_unspecified
}

@StringRes
fun symptomTriggerLabelRes(code: String): Int = when (code) {
    "HRV_SUPPRESSED" -> R.string.trigger_hrv_suppressed
    "RHR_ELEVATED" -> R.string.trigger_rhr_elevated
    "TEMP_ELEVATED" -> R.string.trigger_temp_elevated
    "SPO2_DROP" -> R.string.trigger_spo2_drop
    "HRV_UNSTABLE_CV" -> R.string.trigger_hrv_unstable
    else -> R.string.readiness_symptom_radar
}

@StringRes
fun readinessFactorLabelRes(key: String): Int = when (key) {
    "HRV" -> R.string.factor_hrv
    "RHR" -> R.string.factor_rhr
    "SLEEP" -> R.string.factor_sleep
    "LOAD" -> R.string.factor_load
    "PHYSIO" -> R.string.factor_physio
    else -> R.string.factor_hrv
}

@StringRes
fun fitnessTierLabelRes(tier: String): Int = when (tier) {
    "SUPERIOR" -> R.string.fitness_superior
    "EXCELLENT" -> R.string.fitness_excellent
    "GOOD" -> R.string.fitness_good
    "FAIR" -> R.string.fitness_fair
    else -> R.string.fitness_below_avg
}

@StringRes
fun spo2StatusLabelRes(code: String): Int = when (code) {
    "NORMAL" -> R.string.spo2_normal
    "MILD_HYPOXEMIA" -> R.string.spo2_mild_hypoxemia
    else -> R.string.spo2_critical_low
}

@StringRes
fun temperatureStatusLabelRes(code: String): Int = when (code) {
    "HYPOTHERMIA" -> R.string.temp_hypothermia
    "NORMAL" -> R.string.temp_normal
    "LOW_GRADE" -> R.string.temp_low_grade
    "FEVER" -> R.string.temp_fever
    else -> R.string.temp_high_fever
}

@StringRes
fun bmiCategoryLabelRes(code: String): Int = when (code) {
    "UNDERWEIGHT" -> R.string.bmi_underweight
    "NORMAL" -> R.string.bmi_normal
    "OVERWEIGHT" -> R.string.bmi_overweight
    else -> R.string.bmi_obese
}

@StringRes
fun hrZoneLabelRes(zone: Int): Int = when (zone) {
    1 -> R.string.zone_1_label
    2 -> R.string.zone_2_label
    3 -> R.string.zone_3_label
    4 -> R.string.zone_4_label
    else -> R.string.zone_5_label
}

@StringRes
fun securityAuditCheckLabelRes(id: String): Int = when (id) {
    "ZERO_INTERNET_APK" -> R.string.audit_zero_internet
    "FLAG_SECURE_SHIELD" -> R.string.audit_flag_secure
    "PIN_VAULT_LOCK" -> R.string.audit_pin_lock
    "NO_CLOUD_BACKUP" -> R.string.audit_no_cloud_backup
    "VAULT_CHAIN_INTACT" -> R.string.audit_vault_chain
    "RECENT_ENCRYPTED_EXPORT" -> R.string.audit_recent_export
    "ICE_EMERGENCY_CARD" -> R.string.audit_ice_card
    else -> R.string.security_audit_title
}

@StringRes
fun CosmicRadiationTier.labelRes(): Int = when (this) {
    CosmicRadiationTier.NONE -> R.string.flight_rad_tier_none
    CosmicRadiationTier.LOW -> R.string.flight_rad_tier_low
    CosmicRadiationTier.MODERATE -> R.string.flight_rad_tier_moderate
    CosmicRadiationTier.ELEVATED -> R.string.flight_rad_tier_elevated
    CosmicRadiationTier.ABOVE_PUBLIC_LIMIT -> R.string.flight_rad_tier_public_limit
    CosmicRadiationTier.ABOVE_AIRCREW_LIMIT -> R.string.flight_rad_tier_aircrew_limit
}

@StringRes
fun CircadianShiftDirection.labelRes(): Int = when (this) {
    CircadianShiftDirection.EASTWARD -> R.string.flight_jetlag_eastward
    CircadianShiftDirection.WESTWARD -> R.string.flight_jetlag_westward
    CircadianShiftDirection.NONE -> R.string.flight_jetlag_clear
}

@StringRes
fun FlightLogParseError.labelRes(): Int = when (this) {
    FlightLogParseError.EMPTY_INPUT -> R.string.flight_err_empty
    FlightLogParseError.MALFORMED_JSON -> R.string.flight_err_malformed
    FlightLogParseError.UNSUPPORTED_FORMAT -> R.string.flight_err_format
    FlightLogParseError.UNSUPPORTED_VERSION -> R.string.flight_err_version
    FlightLogParseError.MISSING_FLIGHTS_ARRAY -> R.string.flight_err_missing_flights
    FlightLogParseError.NO_VALID_FLIGHTS -> R.string.flight_err_no_valid_flights
}
