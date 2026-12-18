package com.vitallog.health.ui

import androidx.annotation.StringRes
import com.vitallog.health.R
import com.vitallog.health.data.model.BloodPressureCategory
import com.vitallog.health.data.model.CouplingQuadrant
import com.vitallog.health.data.model.ReadinessTier
import com.vitallog.health.data.model.TrainingPrescription
import com.vitallog.health.domain.DfaAlpha1Zone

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
