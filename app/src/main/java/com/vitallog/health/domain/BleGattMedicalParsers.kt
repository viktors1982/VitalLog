package com.vitallog.health.domain

import com.vitallog.health.data.model.BleProfileType
import com.vitallog.health.data.model.BloodPressureGattReading
import com.vitallog.health.data.model.HeartRateGattReading
import com.vitallog.health.data.model.PulseOximeterGattReading
import com.vitallog.health.data.model.ThermometerGattReading
import com.vitallog.health.data.model.WeightScaleGattReading
import java.util.UUID
import kotlin.math.pow

/**
 * Pure Kotlin Bluetooth SIG Open BLE GATT Medical Profile Binary Parsers.
 *
 * Implements exact little-endian wire formats including IEEE-11073 16-bit SFLOAT
 * and 32-bit FLOAT decoding with full special-value and truncation protection:
 * - 0x180D Heart Rate Service (0x2A37 HR + multi R-R intervals in 1/1024s, 0x2A38 Location)
 * - 0x1822 Pulse Oximeter Service (0x2A5E Spot-Check, 0x2A5F Continuous)
 * - 0x1810 Blood Pressure Service (0x2A35 BP mmHg/kPa + MAP + irregular pulse flag)
 * - 0x181D Weight Scale Service (0x2A9D Weight kg/lb + BMI + height)
 * - 0x1809 Health Thermometer Service (0x2A1C Temperature °C/°F + site type)
 * - 0x180F Battery Service (0x2A19 Battery %)
 */
object BleGattMedicalParsers {

    private const val BT_BASE_UUID_SUFFIX = "-0000-1000-8000-00805f9b34fb"

    fun sigUuid(shortHex: String): UUID =
        UUID.fromString("0000${shortHex.lowercase()}$BT_BASE_UUID_SUFFIX")

    // Standard GATT Service UUIDs
    val SERVICE_HEART_RATE: UUID = sigUuid("180d")
    val SERVICE_PULSE_OXIMETER: UUID = sigUuid("1822")
    val SERVICE_BLOOD_PRESSURE: UUID = sigUuid("1810")
    val SERVICE_WEIGHT_SCALE: UUID = sigUuid("181d")
    val SERVICE_HEALTH_THERMOMETER: UUID = sigUuid("1809")
    val SERVICE_BATTERY: UUID = sigUuid("180f")

    val ALL_MEDICAL_SERVICES: List<UUID> = listOf(
        SERVICE_HEART_RATE,
        SERVICE_PULSE_OXIMETER,
        SERVICE_BLOOD_PRESSURE,
        SERVICE_WEIGHT_SCALE,
        SERVICE_HEALTH_THERMOMETER
    )

    // Standard GATT Characteristic & Descriptor UUIDs
    val CHAR_HEART_RATE_MEASUREMENT: UUID = sigUuid("2a37")
    val CHAR_BODY_SENSOR_LOCATION: UUID = sigUuid("2a38")
    val CHAR_PLX_SPOT_CHECK: UUID = sigUuid("2a5e")
    val CHAR_PLX_CONTINUOUS: UUID = sigUuid("2a5f")
    val CHAR_BLOOD_PRESSURE_MEASUREMENT: UUID = sigUuid("2a35")
    val CHAR_WEIGHT_MEASUREMENT: UUID = sigUuid("2a9d")
    val CHAR_TEMPERATURE_MEASUREMENT: UUID = sigUuid("2a1c")
    val CHAR_BATTERY_LEVEL: UUID = sigUuid("2a19")
    val DESCRIPTOR_CCCD: UUID = sigUuid("2902")

    private const val KPA_TO_MMHG = 7.5006168f
    private const val LB_TO_KG = 0.45359237f
    private const val INCH_TO_CM = 2.54f

    fun profileForServiceUuid(uuid: UUID): BleProfileType? = when (uuid) {
        SERVICE_HEART_RATE -> BleProfileType.HEART_RATE_0X180D
        SERVICE_PULSE_OXIMETER -> BleProfileType.PULSE_OXIMETER_0X1822
        SERVICE_BLOOD_PRESSURE -> BleProfileType.BLOOD_PRESSURE_0X1810
        SERVICE_WEIGHT_SCALE -> BleProfileType.WEIGHT_SCALE_0X181D
        SERVICE_HEALTH_THERMOMETER -> BleProfileType.THERMOMETER_0X1809
        else -> null
    }

    /**
     * Decodes IEEE-11073 16-bit SFLOAT (little-endian 2 bytes).
     * Bits 15..12 = 4-bit signed exponent, Bits 11..0 = 12-bit signed mantissa.
     */
    fun decodeSFloat(bytes: ByteArray, offset: Int): Float {
        if (offset < 0 || offset + 1 >= bytes.size) return Float.NaN
        val raw = uint16Le(bytes, offset)
        val mantissaRaw = raw and 0x0FFF
        val exponentRaw = (raw ushr 12) and 0x000F

        // IEEE-11073 SFLOAT special values (exponent == 0)
        if (exponentRaw == 0) {
            when (mantissaRaw) {
                0x07FF, 0x0800, 0x0801 -> return Float.NaN // NaN, NRes, RFU
                0x07FE -> return Float.POSITIVE_INFINITY
                0x0802 -> return Float.NEGATIVE_INFINITY
            }
        }

        val mantissa = if ((mantissaRaw and 0x0800) != 0) mantissaRaw - 0x1000 else mantissaRaw
        val exponent = if ((exponentRaw and 0x0008) != 0) exponentRaw - 0x0010 else exponentRaw
        return (mantissa.toDouble() * 10.0.pow(exponent.toDouble())).toFloat()
    }

    /**
     * Decodes IEEE-11073 32-bit FLOAT (little-endian 4 bytes).
     * Byte 3 = 8-bit signed exponent, Bytes 0..2 = 24-bit signed mantissa.
     */
    fun decodeFloat32(bytes: ByteArray, offset: Int): Float {
        if (offset < 0 || offset + 3 >= bytes.size) return Float.NaN
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val exponent = bytes[offset + 3].toInt() // already signed int8 (-128..127)
        val mantissaRaw = b0 or (b1 shl 8) or (b2 shl 16)

        if (exponent == 0) {
            when (mantissaRaw) {
                0x007FFFFF, 0x00800000, 0x00800001 -> return Float.NaN
                0x007FFFFE -> return Float.POSITIVE_INFINITY
                0x00800002 -> return Float.NEGATIVE_INFINITY
            }
        }

        val mantissa = if ((mantissaRaw and 0x00800000) != 0) {
            mantissaRaw - 0x01000000
        } else {
            mantissaRaw
        }
        return (mantissa.toDouble() * 10.0.pow(exponent.toDouble())).toFloat()
    }

    /**
     * Parses GATT 0x2A37 Heart Rate Measurement (Polar H10, Garmin HRM, Coospo, Wahoo, etc.).
     * Extracts 8-bit/16-bit HR, contact flags, Energy Expended, and all R-R intervals in ms (1/1024s ticks).
     */
    fun parseHeartRateMeasurement(
        bytes: ByteArray,
        timestampMs: Long = System.currentTimeMillis()
    ): HeartRateGattReading? {
        if (bytes.size < 2) return null
        val flags = bytes[0].toInt() and 0xFF
        val isUint16Hr = (flags and 0x01) != 0
        val contactBits = (flags ushr 1) and 0x03
        val sensorContactSupported = (contactBits and 0x02) != 0
        val sensorContactDetected = contactBits == 0x03
        val hasEnergyExpended = (flags and 0x08) != 0
        val hasRrIntervals = (flags and 0x10) != 0

        var idx = 1
        val heartRate = if (isUint16Hr) {
            if (idx + 1 >= bytes.size) return null
            val v = uint16Le(bytes, idx)
            idx += 2
            v
        } else {
            val v = bytes[idx].toInt() and 0xFF
            idx += 1
            v
        }

        val energyExpended = if (hasEnergyExpended) {
            if (idx + 1 >= bytes.size) return null
            val v = uint16Le(bytes, idx)
            idx += 2
            v
        } else {
            null
        }

        val rrList = mutableListOf<Double>()
        if (hasRrIntervals) {
            while (idx + 1 < bytes.size) {
                val rawTick = uint16Le(bytes, idx)
                idx += 2
                if (rawTick > 0) {
                    rrList.add(rawTick * 1000.0 / 1024.0)
                }
            }
        }

        return HeartRateGattReading(
            timestampMs = timestampMs,
            heartRateBpm = heartRate,
            sensorContactSupported = sensorContactSupported,
            sensorContactDetected = sensorContactDetected,
            energyExpendedKj = energyExpended,
            rrIntervalsMs = rrList
        )
    }

    fun parseBodySensorLocation(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return when (bytes[0].toInt() and 0xFF) {
            0 -> "Other"
            1 -> "Chest"
            2 -> "Wrist"
            3 -> "Finger"
            4 -> "Hand"
            5 -> "Ear Lobe"
            6 -> "Foot"
            else -> "Unknown"
        }
    }

    /**
     * Parses GATT 0x2A5E PLX Spot-Check Measurement (Pulse Oximeter Service 0x1822).
     */
    fun parsePlxSpotCheck(
        bytes: ByteArray,
        timestampMs: Long = System.currentTimeMillis()
    ): PulseOximeterGattReading? {
        if (bytes.size < 5) return null
        val flags = bytes[0].toInt() and 0xFF
        val hasTimestamp = (flags and 0x01) != 0
        val hasMeasurementStatus = (flags and 0x02) != 0
        val hasDeviceSensorStatus = (flags and 0x04) != 0
        val hasPai = (flags and 0x08) != 0

        val spo2 = decodeSFloat(bytes, 1)
        val pr = decodeSFloat(bytes, 3)
        if (!spo2.isFinite() || !pr.isFinite()) return null

        var idx = 5
        if (hasTimestamp) {
            if (idx + 7 > bytes.size) return null
            idx += 7
        }
        var motionArtifact = false
        var lowPerfusion = false
        if (hasMeasurementStatus) {
            if (idx + 2 > bytes.size) return null
            val status = uint16Le(bytes, idx)
            // Bluetooth SIG PLX v1.0.1 Measurement Status:
            // Bit 13 = Measurement Unavailable, Bit 14 = Questionable Measurement, Bit 15 = Invalid Measurement
            if ((status and ((1 shl 13) or (1 shl 14) or (1 shl 15))) != 0) {
                motionArtifact = true
            }
            idx += 2
        }
        if (hasDeviceSensorStatus) {
            if (idx + 3 > bytes.size) return null
            val devStatus = (bytes[idx].toInt() and 0xFF) or
                ((bytes[idx + 1].toInt() and 0xFF) shl 8) or
                ((bytes[idx + 2].toInt() and 0xFF) shl 16)
            // Bluetooth SIG PLX v1.0.1 Device & Sensor Status:
            // Bit 5 = Low Perfusion Detected; Bits 4/6/10/13 = Poor/Erratic/Interference/Displaced
            if ((devStatus and (1 shl 5)) != 0) lowPerfusion = true
            if ((devStatus and ((1 shl 4) or (1 shl 6) or (1 shl 10) or (1 shl 13))) != 0) {
                motionArtifact = true
            }
            idx += 3
        }
        val pai = if (hasPai) {
            if (idx + 2 > bytes.size) return null
            decodeSFloat(bytes, idx).takeIf { it.isFinite() }
        } else {
            null
        }

        return PulseOximeterGattReading(
            timestampMs = timestampMs,
            spo2Pct = spo2.coerceIn(0f, 100f),
            pulseRateBpm = pr.coerceIn(0f, 300f),
            pulseAmplitudeIndex = pai,
            isContinuous = false,
            motionArtifact = motionArtifact,
            lowPerfusion = lowPerfusion
        )
    }

    /**
     * Parses GATT 0x2A5F PLX Continuous Measurement (Pulse Oximeter Service 0x1822).
     */
    fun parsePlxContinuous(
        bytes: ByteArray,
        timestampMs: Long = System.currentTimeMillis()
    ): PulseOximeterGattReading? {
        if (bytes.size < 5) return null
        val flags = bytes[0].toInt() and 0xFF
        val hasFast = (flags and 0x01) != 0
        val hasSlow = (flags and 0x02) != 0
        val hasMeasurementStatus = (flags and 0x04) != 0
        val hasDeviceSensorStatus = (flags and 0x08) != 0
        val hasPai = (flags and 0x10) != 0

        val spo2 = decodeSFloat(bytes, 1)
        val pr = decodeSFloat(bytes, 3)
        if (!spo2.isFinite() || !pr.isFinite()) return null

        var idx = 5
        if (hasFast) {
            if (idx + 4 > bytes.size) return null
            idx += 4
        }
        if (hasSlow) {
            if (idx + 4 > bytes.size) return null
            idx += 4
        }

        var motionArtifact = false
        var lowPerfusion = false
        if (hasMeasurementStatus) {
            if (idx + 2 > bytes.size) return null
            val status = uint16Le(bytes, idx)
            if ((status and ((1 shl 13) or (1 shl 14) or (1 shl 15))) != 0) {
                motionArtifact = true
            }
            idx += 2
        }
        if (hasDeviceSensorStatus) {
            if (idx + 3 > bytes.size) return null
            val devStatus = (bytes[idx].toInt() and 0xFF) or
                ((bytes[idx + 1].toInt() and 0xFF) shl 8) or
                ((bytes[idx + 2].toInt() and 0xFF) shl 16)
            if ((devStatus and (1 shl 5)) != 0) lowPerfusion = true
            if ((devStatus and ((1 shl 4) or (1 shl 6) or (1 shl 10) or (1 shl 13))) != 0) {
                motionArtifact = true
            }
            idx += 3
        }
        val pai = if (hasPai) {
            if (idx + 2 > bytes.size) return null
            decodeSFloat(bytes, idx).takeIf { it.isFinite() }
        } else {
            null
        }

        return PulseOximeterGattReading(
            timestampMs = timestampMs,
            spo2Pct = spo2.coerceIn(0f, 100f),
            pulseRateBpm = pr.coerceIn(0f, 300f),
            pulseAmplitudeIndex = pai,
            isContinuous = true,
            motionArtifact = motionArtifact,
            lowPerfusion = lowPerfusion
        )
    }

    /**
     * Parses GATT 0x2A35 Blood Pressure Measurement (Blood Pressure Service 0x1810).
     * Automatically converts kPa to mmHg if flag bit 0 is set.
     */
    fun parseBloodPressureMeasurement(
        bytes: ByteArray,
        timestampMs: Long = System.currentTimeMillis()
    ): BloodPressureGattReading? {
        if (bytes.size < 7) return null
        val flags = bytes[0].toInt() and 0xFF
        val isKpa = (flags and 0x01) != 0
        val hasTimestamp = (flags and 0x02) != 0
        val hasPulseRate = (flags and 0x04) != 0
        val hasUserId = (flags and 0x08) != 0
        val hasStatus = (flags and 0x10) != 0

        val rawSys = decodeSFloat(bytes, 1)
        val rawDia = decodeSFloat(bytes, 3)
        val rawMap = decodeSFloat(bytes, 5)
        if (!rawSys.isFinite() || !rawDia.isFinite() || rawSys <= 0f || rawDia <= 0f || rawSys < rawDia) return null

        val factor = if (isKpa) KPA_TO_MMHG else 1f
        val sys = rawSys * factor
        val dia = rawDia * factor
        val map = if (rawMap.isFinite()) rawMap * factor else (dia + (sys - dia) / 3f)

        var idx = 7
        if (hasTimestamp) {
            if (idx + 7 > bytes.size) return null
            idx += 7
        }
        val pulseRate = if (hasPulseRate) {
            if (idx + 2 > bytes.size) return null
            val pr = decodeSFloat(bytes, idx).takeIf { it.isFinite() }
            idx += 2
            pr
        } else {
            null
        }
        if (hasUserId) {
            if (idx + 1 > bytes.size) return null
            idx += 1
        }

        var bodyMovement = false
        var cuffFitLoose = false
        var irregularPulse = false
        if (hasStatus) {
            if (idx + 2 > bytes.size) return null
            val status = uint16Le(bytes, idx)
            bodyMovement = (status and 0x01) != 0
            cuffFitLoose = (status and 0x02) != 0
            irregularPulse = (status and 0x04) != 0
        }

        return BloodPressureGattReading(
            timestampMs = timestampMs,
            systolicMmHg = sys,
            diastolicMmHg = dia,
            meanArterialPressureMmHg = map,
            pulseRateBpm = pulseRate,
            irregularPulseDetected = irregularPulse,
            bodyMovementDetected = bodyMovement,
            cuffFitLoose = cuffFitLoose,
            measuredInKpa = isKpa
        )
    }

    /**
     * Parses GATT 0x2A9D Weight Measurement (Weight Scale Service 0x181D).
     * SI resolution = 0.005 kg; Imperial resolution = 0.01 lb (auto-converted to kg).
     */
    fun parseWeightMeasurement(
        bytes: ByteArray,
        timestampMs: Long = System.currentTimeMillis()
    ): WeightScaleGattReading? {
        if (bytes.size < 3) return null
        val flags = bytes[0].toInt() and 0xFF
        val isImperial = (flags and 0x01) != 0
        val hasTimestamp = (flags and 0x02) != 0
        val hasUserId = (flags and 0x04) != 0
        val hasBmiAndHeight = (flags and 0x08) != 0

        val rawWeight = uint16Le(bytes, 1)
        if (rawWeight == 0xFFFF || rawWeight == 0) return null // Unsuccessful or invalid zero measurement
        val weightKg = if (isImperial) {
            rawWeight * 0.01f * LB_TO_KG
        } else {
            rawWeight * 0.005f
        }

        var idx = 3
        if (hasTimestamp) {
            if (idx + 7 > bytes.size) return null
            idx += 7
        }
        if (hasUserId) {
            if (idx + 1 > bytes.size) return null
            idx += 1
        }
        var bmi: Float? = null
        var heightCm: Float? = null
        if (hasBmiAndHeight) {
            if (idx + 4 > bytes.size) return null
            val rawBmi = uint16Le(bytes, idx)
            val rawHeight = uint16Le(bytes, idx + 2)
            if (rawBmi != 0xFFFF) bmi = rawBmi * 0.1f
            if (rawHeight != 0xFFFF) {
                heightCm = if (isImperial) {
                    rawHeight * 0.1f * INCH_TO_CM
                } else {
                    rawHeight * 0.1f // 0.001 m == 0.1 cm
                }
            }
        }

        return WeightScaleGattReading(
            timestampMs = timestampMs,
            weightKg = weightKg,
            bmi = bmi,
            heightCm = heightCm,
            measuredInImperial = isImperial
        )
    }

    /**
     * Parses GATT 0x2A1C Temperature Measurement (Health Thermometer Service 0x1809).
     * Automatically converts Fahrenheit to Celsius if flag bit 0 is set.
     */
    fun parseTemperatureMeasurement(
        bytes: ByteArray,
        timestampMs: Long = System.currentTimeMillis()
    ): ThermometerGattReading? {
        if (bytes.size < 5) return null
        val flags = bytes[0].toInt() and 0xFF
        val isFahrenheit = (flags and 0x01) != 0
        val hasTimestamp = (flags and 0x02) != 0
        val hasTempType = (flags and 0x04) != 0

        val rawTemp = decodeFloat32(bytes, 1)
        if (!rawTemp.isFinite()) return null
        val tempC = if (isFahrenheit) (rawTemp - 32f) * 5f / 9f else rawTemp

        var idx = 5
        if (hasTimestamp) {
            if (idx + 7 > bytes.size) return null
            idx += 7
        }
        val typeLabel = if (hasTempType && idx < bytes.size) {
            when (bytes[idx].toInt() and 0xFF) {
                1 -> "Armpit"
                2 -> "Body"
                3 -> "Ear"
                4 -> "Finger"
                5 -> "GI Tract"
                6 -> "Mouth"
                7 -> "Rectum"
                8 -> "Toe"
                9 -> "Tympanum"
                else -> "Body"
            }
        } else {
            "Body"
        }

        return ThermometerGattReading(
            timestampMs = timestampMs,
            temperatureC = tempC,
            temperatureType = typeLabel,
            measuredInFahrenheit = isFahrenheit
        )
    }

    fun parseBatteryLevel(bytes: ByteArray): Int? {
        if (bytes.isEmpty()) return null
        return (bytes[0].toInt() and 0xFF).coerceIn(0, 100)
    }

    private fun uint16Le(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}
