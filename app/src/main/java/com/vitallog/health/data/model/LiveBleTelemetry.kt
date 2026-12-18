package com.vitallog.health.data.model

data class BleDiscoveredDevice(
    val address: String,
    val name: String,
    val rssi: Int,
    val advertisedProfiles: Set<BleProfileType>,
    val lastSeenMs: Long
)

enum class BleConnectionStatus {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    SIMULATING
}

data class HeartRateGattReading(
    val timestampMs: Long,
    val heartRateBpm: Int,
    val sensorContactSupported: Boolean,
    val sensorContactDetected: Boolean,
    val energyExpendedKj: Int?,
    val rrIntervalsMs: List<Double>
)

data class PulseOximeterGattReading(
    val timestampMs: Long,
    val spo2Pct: Float,
    val pulseRateBpm: Float,
    val pulseAmplitudeIndex: Float?,
    val isContinuous: Boolean,
    val motionArtifact: Boolean,
    val lowPerfusion: Boolean
)

data class BloodPressureGattReading(
    val timestampMs: Long,
    val systolicMmHg: Float,
    val diastolicMmHg: Float,
    val meanArterialPressureMmHg: Float,
    val pulseRateBpm: Float?,
    val irregularPulseDetected: Boolean,
    val bodyMovementDetected: Boolean,
    val cuffFitLoose: Boolean,
    val measuredInKpa: Boolean
)

data class WeightScaleGattReading(
    val timestampMs: Long,
    val weightKg: Float,
    val bmi: Float?,
    val heightCm: Float?,
    val measuredInImperial: Boolean
)

data class ThermometerGattReading(
    val timestampMs: Long,
    val temperatureC: Float,
    val temperatureType: String,
    val measuredInFahrenheit: Boolean
)

data class LiveBleState(
    val status: BleConnectionStatus = BleConnectionStatus.DISCONNECTED,
    val bluetoothEnabled: Boolean = false,
    val unfilteredScan: Boolean = false,
    val connectedDeviceName: String? = null,
    val connectedDeviceAddress: String? = null,
    val activeProfiles: Set<BleProfileType> = emptySet(),
    val batteryLevelPct: Int? = null,
    val bodySensorLocation: String? = null,
    val discoveredDevices: List<BleDiscoveredDevice> = emptyList(),
    val latestHeartRate: HeartRateGattReading? = null,
    val latestPulseOximeter: PulseOximeterGattReading? = null,
    val latestBloodPressure: BloodPressureGattReading? = null,
    val latestWeight: WeightScaleGattReading? = null,
    val latestTemperature: ThermometerGattReading? = null,
    val liveRrBufferMs: List<Double> = emptyList(),
    val statusMessage: String = ""
)
