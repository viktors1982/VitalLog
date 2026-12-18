package com.vitallog.health.domain

import com.vitallog.health.data.model.BloodPressureGattReading
import com.vitallog.health.data.model.HeartRateGattReading
import com.vitallog.health.data.model.PulseOximeterGattReading
import com.vitallog.health.data.model.ThermometerGattReading
import com.vitallog.health.data.model.WeightScaleGattReading
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Deterministic physiological signal synthesizer for built-in BLE Sensor Demo Mode
 * and repeatable testing without physical chest straps / oximeters / BP cuffs.
 */
object ClinicalSignalSimulator {

    /**
     * Generates a physiologically realistic beat-to-beat R-R interval series combining:
     * - Base resting HR (e.g., 58 bpm -> ~1034 ms)
     * - HF Respiratory Sinus Arrhythmia (RSA) oscillation at [respirationHz] (e.g., 0.22 Hz = 13.2 br/min)
     * - LF Mayer wave sympathetic/baroreflex oscillation at 0.10 Hz
     * - Mild Gaussian micro-variability
     */
    fun generateRrSeries(
        durationSec: Int = 60,
        baseHrBpm: Double = 58.0,
        rsaAmplitudeMs: Double = 45.0,
        lfAmplitudeMs: Double = 22.0,
        respirationHz: Double = 0.22,
        noiseStdMs: Double = 6.0,
        seed: Long = 42L
    ): List<Double> {
        val rng = Random(seed)
        val baseRrMs = 60_000.0 / baseHrBpm.coerceIn(38.0, 160.0)
        val out = mutableListOf<Double>()
        var elapsedSec = 0.0
        while (elapsedSec < durationSec.coerceAtLeast(10)) {
            val rsa = rsaAmplitudeMs * sin(2.0 * PI * respirationHz * elapsedSec)
            val lf = lfAmplitudeMs * sin(2.0 * PI * 0.10 * elapsedSec + 0.8)
            val jitter = (rng.nextDouble() + rng.nextDouble() - 1.0) * noiseStdMs * 1.73
            val rr = (baseRrMs + rsa + lf + jitter).coerceIn(350.0, 1800.0)
            out.add(rr)
            elapsedSec += rr / 1000.0
        }
        return out
    }

    fun nextSimulatedHeartRateTick(
        elapsedSec: Double,
        targetRespirationHz: Double = 0.20,
        baseHrBpm: Double = 58.0,
        nowMs: Long = System.currentTimeMillis()
    ): HeartRateGattReading {
        val baseRrMs = 60_000.0 / baseHrBpm
        val rsa = 52.0 * sin(2.0 * PI * targetRespirationHz * elapsedSec)
        val lf = 20.0 * sin(2.0 * PI * 0.10 * elapsedSec)
        val rrMs = (baseRrMs + rsa + lf).coerceIn(450.0, 1500.0)
        val hr = (60_000.0 / rrMs).roundToInt()
        return HeartRateGattReading(
            timestampMs = nowMs,
            heartRateBpm = hr,
            sensorContactSupported = true,
            sensorContactDetected = true,
            energyExpendedKj = null,
            rrIntervalsMs = listOf(rrMs)
        )
    }

    fun simulatedPulseOximeter(nowMs: Long = System.currentTimeMillis()): PulseOximeterGattReading =
        PulseOximeterGattReading(
            timestampMs = nowMs,
            spo2Pct = 98.0f,
            pulseRateBpm = 58.0f,
            pulseAmplitudeIndex = 4.6f,
            isContinuous = true,
            motionArtifact = false,
            lowPerfusion = false
        )

    fun simulatedBloodPressure(nowMs: Long = System.currentTimeMillis()): BloodPressureGattReading =
        BloodPressureGattReading(
            timestampMs = nowMs,
            systolicMmHg = 116f,
            diastolicMmHg = 74f,
            meanArterialPressureMmHg = 88f,
            pulseRateBpm = 59f,
            irregularPulseDetected = false,
            bodyMovementDetected = false,
            cuffFitLoose = false,
            measuredInKpa = false
        )

    fun simulatedWeight(nowMs: Long = System.currentTimeMillis()): WeightScaleGattReading =
        WeightScaleGattReading(
            timestampMs = nowMs,
            weightKg = 76.4f,
            bmi = 24.1f,
            heightCm = 178f,
            measuredInImperial = false
        )

    fun simulatedThermometer(nowMs: Long = System.currentTimeMillis()): ThermometerGattReading =
        ThermometerGattReading(
            timestampMs = nowMs,
            temperatureC = 36.55f,
            temperatureType = "Body",
            measuredInFahrenheit = false
        )
}
