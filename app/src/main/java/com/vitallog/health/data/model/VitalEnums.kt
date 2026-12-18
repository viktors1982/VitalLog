package com.vitallog.health.data.model

enum class AppThemeMode {
    OLED_BLACK,
    DARK,
    LIGHT,
    SYSTEM
}

enum class UnitSystem {
    METRIC,
    IMPERIAL
}

enum class BiologicalSex {
    MALE,
    FEMALE,
    UNSPECIFIED
}

enum class VitalType {
    BLOOD_PRESSURE,
    SPO2,
    WEIGHT,
    BODY_TEMP,
    RESTING_HR,
    RESPIRATORY_RATE,
    BLOOD_GLUCOSE
}

enum class DataSourceType {
    BLE_SENSOR,
    HEALTH_CONNECT,
    VEKTORLOG_IMPORT,
    FLIGHTLOG_IMPORT,
    MANUAL,
    SIMULATOR
}

enum class HrvProtocol {
    MORNING_READINESS,
    RESONANCE_BREATHING,
    ORTHOSTATIC,
    FREE_CAPTURE
}

enum class BodyPosture {
    SUPINE,
    SEATED,
    STANDING
}

enum class BreathingPattern(
    val inhaleSec: Float,
    val holdInSec: Float,
    val exhaleSec: Float,
    val holdOutSec: Float,
    val targetBreathsPerMin: Float
) {
    RESONANCE_6BPM(4.5f, 0f, 5.5f, 0f, 6.0f),
    COHERENCE_5_5BPM(5.5f, 0f, 5.5f, 0f, 5.45f),
    BOX_4444(4.0f, 4.0f, 4.0f, 4.0f, 3.75f),
    RELAX_478(4.0f, 7.0f, 8.0f, 0f, 3.16f)
}

enum class MedicalVaultCategory {
    ALLERGY,
    CONDITION,
    VACCINATION,
    PROCEDURE,
    CLINICAL_NOTE,
    ICE_CONTACT
}

enum class BleProfileType(val shortUuidHex: String) {
    HEART_RATE_0X180D("180D"),
    PULSE_OXIMETER_0X1822("1822"),
    BLOOD_PRESSURE_0X1810("1810"),
    WEIGHT_SCALE_0X181D("181D"),
    THERMOMETER_0X1809("1809")
}

enum class ReadinessTier {
    PEAK,
    OPTIMAL,
    MODERATE,
    STRAINED,
    RECOVERY_NEEDED
}

enum class CouplingQuadrant {
    PEAK_SUPERCOMPENSATION,
    PRODUCTIVE_ADAPTATION,
    FUNCTIONAL_OVERREACHING,
    OVERREACHING_WARNING,
    NON_TRAINING_STRESSOR,
    DETRAINING_BASELINE
}

enum class TrainingPrescription {
    HIGH_INTENSITY_OR_RACE,
    THRESHOLD_TEMPO,
    AEROBIC_BASE_Z2,
    ACTIVE_RECOVERY_Z1,
    FULL_REST_AND_MONITOR
}

enum class BloodPressureCategory {
    HYPOTENSION,
    NORMAL,
    ELEVATED,
    HYPERTENSION_STAGE_1,
    HYPERTENSION_STAGE_2,
    HYPERTENSIVE_CRISIS
}

enum class LabFlag {
    CRITICAL_LOW,
    LOW,
    OPTIMAL,
    BORDERLINE,
    HIGH,
    CRITICAL_HIGH
}

enum class SignalQualityGrade {
    A_PLUS,
    A,
    B,
    C,
    D
}
