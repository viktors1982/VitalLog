package com.vitallog.health.domain

import com.vitallog.health.data.model.BleProfileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleGattMedicalParsersTest {

    @Test
    fun `decodeSFloat handles positive, negative exponent, negative mantissa, and IEEE-11073 specials`() {
        // 98 (mantissa=98, exp=0) -> 0x0062 -> [0x62, 0x00]
        assertEquals(98f, BleGattMedicalParsers.decodeSFloat(byteArrayOf(0x62, 0x00), 0), 0.001f)

        // 118.5 = 1185 * 10^-1 -> mantissa=0x4A1, exp=-1 (0xF) -> 0xF4A1 -> [0xA1, 0xF4]
        assertEquals(118.5f, BleGattMedicalParsers.decodeSFloat(byteArrayOf(0xA1.toByte(), 0xF4.toByte()), 0), 0.01f)

        // -12.5 = -125 * 10^-1 -> mantissa=(-125 and 0xFFF)=0xF83, exp=0xF -> 0xFF83 -> [0x83, 0xFF]
        assertEquals(-12.5f, BleGattMedicalParsers.decodeSFloat(byteArrayOf(0x83.toByte(), 0xFF.toByte()), 0), 0.01f)

        // NaN (0x07FF) & NRes (0x0800)
        assertTrue(BleGattMedicalParsers.decodeSFloat(byteArrayOf(0xFF.toByte(), 0x07), 0).isNaN())
        assertTrue(BleGattMedicalParsers.decodeSFloat(byteArrayOf(0x00, 0x08), 0).isNaN())
        assertTrue(BleGattMedicalParsers.decodeSFloat(byteArrayOf(0xFE.toByte(), 0x07), 0).isInfinite())

        // Out-of-bounds truncation returns NaN safely
        assertTrue(BleGattMedicalParsers.decodeSFloat(byteArrayOf(0x01), 0).isNaN())
    }

    @Test
    fun `parseHeartRateMeasurement decodes 8-bit HR, contact flags, energy, and multi 1-1024s R-R intervals`() {
        // Flags: 0x1E = uint8 HR (0), contact supported & detected (0x06), energy present (0x08), RR present (0x10)
        // HR = 62 bpm, Energy = 310 kJ (0x0136), RR1 = 1024 ticks (1000.0 ms), RR2 = 973 ticks (950.195 ms)
        val payload = byteArrayOf(
            0x1E,
            62,
            0x36, 0x01,
            0x00, 0x04, // 1024 -> 1000.0 ms
            0xCD.toByte(), 0x03 // 973 -> 950.1953 ms
        )
        val parsed = BleGattMedicalParsers.parseHeartRateMeasurement(payload, 1000L)
        assertNotNull(parsed)
        assertEquals(62, parsed!!.heartRateBpm)
        assertTrue(parsed.sensorContactSupported)
        assertTrue(parsed.sensorContactDetected)
        assertEquals(310, parsed.energyExpendedKj)
        assertEquals(2, parsed.rrIntervalsMs.size)
        assertEquals(1000.0, parsed.rrIntervalsMs[0], 0.01)
        assertEquals(950.1953, parsed.rrIntervalsMs[1], 0.01)
    }

    @Test
    fun `parseHeartRateMeasurement decodes 16-bit HR and rejects truncated payloads`() {
        // Flags: 0x11 = uint16 HR + RR present; HR = 260 (0x0104), RR = 512 ticks (500.0 ms)
        val payload = byteArrayOf(0x11, 0x04, 0x01, 0x00, 0x02)
        val parsed = BleGattMedicalParsers.parseHeartRateMeasurement(payload)
        assertNotNull(parsed)
        assertEquals(260, parsed!!.heartRateBpm)
        assertEquals(1, parsed.rrIntervalsMs.size)
        assertEquals(500.0, parsed.rrIntervalsMs[0], 0.01)

        // Truncated
        assertNull(BleGattMedicalParsers.parseHeartRateMeasurement(byteArrayOf()))
        assertNull(BleGattMedicalParsers.parseHeartRateMeasurement(byteArrayOf(0x01, 0x64)))
    }

    @Test
    fun `parsePlxSpotCheck and parsePlxContinuous decode SpO2, PR, PAI, and Bluetooth SIG PLX status flags`() {
        // Spot-check: flags=0x0E (measStatus + devSensorStatus + PAI), SpO2=97 (0x0061), PR=64 (0x0040)
        // Bluetooth SIG PLX v1.0.1: measStatus bit 14 (Questionable) = 0x4000, devStatus bit 5 (Low Perfusion) = 0x000020, PAI = 4.5 (0xF02D)
        val spot = byteArrayOf(
            0x0E,
            0x61, 0x00,
            0x40, 0x00,
            0x00, 0x40,
            0x20, 0x00, 0x00,
            0x2D, 0xF0.toByte()
        )
        val parsedSpot = BleGattMedicalParsers.parsePlxSpotCheck(spot)
        assertNotNull(parsedSpot)
        assertEquals(97f, parsedSpot!!.spo2Pct, 0.01f)
        assertEquals(64f, parsedSpot.pulseRateBpm, 0.01f)
        assertTrue(parsedSpot.motionArtifact)
        assertTrue(parsedSpot.lowPerfusion)
        assertEquals(4.5f, parsedSpot.pulseAmplitudeIndex!!, 0.05f)
        assertFalse(parsedSpot.isContinuous)

        // Continuous: flags=0x00, SpO2=99, PR=56
        val cont = byteArrayOf(0x00, 0x63, 0x00, 0x38, 0x00)
        val parsedCont = BleGattMedicalParsers.parsePlxContinuous(cont)
        assertNotNull(parsedCont)
        assertEquals(99f, parsedCont!!.spo2Pct, 0.01f)
        assertEquals(56f, parsedCont.pulseRateBpm, 0.01f)
        assertTrue(parsedCont.isContinuous)

        // Truncated Continuous packet advertising Fast+Slow flags (0x03) without payload must be rejected
        assertNull(BleGattMedicalParsers.parsePlxContinuous(byteArrayOf(0x03, 0x63, 0x00, 0x38, 0x00)))
    }

    @Test
    fun `parseBloodPressureMeasurement handles mmHg, kPa auto-conversion, pulse rate, and irregular pulse flag`() {
        // mmHg: flags=0x14 (pulseRate + status), Sys=122 (0x007A), Dia=78 (0x004E), MAP=93 (0x005D), PR=64 (0x0040), status=0x0004 (irregular)
        val mmhg = byteArrayOf(
            0x14,
            0x7A, 0x00,
            0x4E, 0x00,
            0x5D, 0x00,
            0x40, 0x00,
            0x04, 0x00
        )
        val p1 = BleGattMedicalParsers.parseBloodPressureMeasurement(mmhg)
        assertNotNull(p1)
        assertEquals(122f, p1!!.systolicMmHg, 0.1f)
        assertEquals(78f, p1.diastolicMmHg, 0.1f)
        assertEquals(93f, p1.meanArterialPressureMmHg, 0.1f)
        assertEquals(64f, p1.pulseRateBpm!!, 0.1f)
        assertTrue(p1.irregularPulseDetected)
        assertFalse(p1.measuredInKpa)

        // kPa: flags=0x01, Sys=16.0 kPa (160*10^-1 = 0xF0A0) -> ~120.0 mmHg, Dia=10.0 kPa (100*10^-1 = 0xF064) -> ~75.0 mmHg
        val kpa = byteArrayOf(
            0x01,
            0xA0.toByte(), 0xF0.toByte(),
            0x64, 0xF0.toByte(),
            0x78, 0xF0.toByte()
        )
        val p2 = BleGattMedicalParsers.parseBloodPressureMeasurement(kpa)
        assertNotNull(p2)
        assertTrue(p2!!.measuredInKpa)
        assertEquals(120.0f, p2.systolicMmHg, 0.2f)
        assertEquals(75.0f, p2.diastolicMmHg, 0.2f)
    }

    @Test
    fun `parseWeightMeasurement handles SI kg with BMI+height and Imperial lb auto-conversion`() {
        // SI: flags=0x08 (BMI+height), weight = 75.500 kg -> raw = 15100 (0x3AFC), BMI = 23.8 (238 = 0x00EE), height = 178.0 cm (1780 mm = 0x06F4)
        val si = byteArrayOf(
            0x08,
            0xFC.toByte(), 0x3A,
            0xEE.toByte(), 0x00,
            0xF4.toByte(), 0x06
        )
        val pSi = BleGattMedicalParsers.parseWeightMeasurement(si)
        assertNotNull(pSi)
        assertEquals(75.5f, pSi!!.weightKg, 0.01f)
        assertEquals(23.8f, pSi.bmi!!, 0.05f)
        assertEquals(178.0f, pSi.heightCm!!, 0.1f)
        assertFalse(pSi.measuredInImperial)

        // Imperial: flags=0x01, weight = 165.00 lb (raw = 16500 = 0x4074) -> 74.84 kg
        val imp = byteArrayOf(0x01, 0x74, 0x40)
        val pImp = BleGattMedicalParsers.parseWeightMeasurement(imp)
        assertNotNull(pImp)
        assertTrue(pImp!!.measuredInImperial)
        assertEquals(74.84f, pImp.weightKg, 0.05f)

        // Unsuccessful measurement marker (0xFFFF) and bogus 0x0000 weight return null
        assertNull(BleGattMedicalParsers.parseWeightMeasurement(byteArrayOf(0x00, 0xFF.toByte(), 0xFF.toByte())))
        assertNull(BleGattMedicalParsers.parseWeightMeasurement(byteArrayOf(0x00, 0x00, 0x00)))
        // Inverted blood pressure (systolic < diastolic) returns null
        assertNull(BleGattMedicalParsers.parseBloodPressureMeasurement(byteArrayOf(0x00, 0x46, 0x00, 0x78, 0x00, 0x5A, 0x00)))
    }

    @Test
    fun `parseTemperatureMeasurement handles IEEE-11073 FLOAT32 Celsius and Fahrenheit conversion`() {
        // Celsius: flags=0x04 (tempType), 36.65 C = 3665 * 10^-2 -> mantissa 0x000E51, exp -2 (0xFE), type=6 (Mouth)
        val cBytes = byteArrayOf(0x04, 0x51, 0x0E, 0x00, 0xFE.toByte(), 0x06)
        val pC = BleGattMedicalParsers.parseTemperatureMeasurement(cBytes)
        assertNotNull(pC)
        assertEquals(36.65f, pC!!.temperatureC, 0.01f)
        assertEquals("Mouth", pC.temperatureType)
        assertFalse(pC.measuredInFahrenheit)

        // Fahrenheit: flags=0x01, 98.6 F = 986 * 10^-1 -> mantissa 0x0003DA, exp -1 (0xFF) -> 37.0 C
        val fBytes = byteArrayOf(0x01, 0xDA.toByte(), 0x03, 0x00, 0xFF.toByte())
        val pF = BleGattMedicalParsers.parseTemperatureMeasurement(fBytes)
        assertNotNull(pF)
        assertEquals(37.0f, pF!!.temperatureC, 0.02f)
        assertTrue(pF.measuredInFahrenheit)
    }

    @Test
    fun `service UUID mapping recognizes all 5 open BLE medical profiles`() {
        assertEquals(BleProfileType.HEART_RATE_0X180D, BleGattMedicalParsers.profileForServiceUuid(BleGattMedicalParsers.SERVICE_HEART_RATE))
        assertEquals(BleProfileType.PULSE_OXIMETER_0X1822, BleGattMedicalParsers.profileForServiceUuid(BleGattMedicalParsers.SERVICE_PULSE_OXIMETER))
        assertEquals(BleProfileType.BLOOD_PRESSURE_0X1810, BleGattMedicalParsers.profileForServiceUuid(BleGattMedicalParsers.SERVICE_BLOOD_PRESSURE))
        assertEquals(BleProfileType.WEIGHT_SCALE_0X181D, BleGattMedicalParsers.profileForServiceUuid(BleGattMedicalParsers.SERVICE_WEIGHT_SCALE))
        assertEquals(BleProfileType.THERMOMETER_0X1809, BleGattMedicalParsers.profileForServiceUuid(BleGattMedicalParsers.SERVICE_HEALTH_THERMOMETER))
    }
}
