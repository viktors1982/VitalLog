package com.vitallog.health.domain

import com.vitallog.health.data.model.SignalQualityGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class HrvAnalysisEngineTest {

    @Test
    fun `exact mathematical identities hold for rMSSD, pNN50, SD1, and SD2`() {
        // Alternating +60/-60 ms step series around 1000 ms (60 bpm) -> every successive diff is ±60 ms
        // Wait: 970, 1030, 970, 1030... -> |diff| = 60 ms -> rMSSD = 60.0 ms, pNN50 = 100%
        val rr = List(80) { i -> if (i % 2 == 0) 970.0 else 1030.0 }
        val result = HrvAnalysisEngine.analyze(rr)
        assertNotNull(result)
        assertEquals(60.0f, result!!.meanHrBpm, 0.2f)
        assertEquals(60.0f, result.rmssdMs, 0.5f)
        assertEquals(100.0f, result.pnn50Pct, 0.1f)
        // Exact Poincaré identity: SD1 = SDSD / sqrt(2)
        assertEquals(result.sdsdMs / sqrt(2.0).toFloat(), result.sd1Ms, 0.05f)
        assertTrue(result.sd2Ms >= 0f)
        assertEquals(0f, result.artifactPct, 0.01f)
        assertEquals(SignalQualityGrade.A_PLUS, result.qualityGrade)
    }

    @Test
    fun `artifact filter detects and linearly interpolates ectopic and out-of-range spikes`() {
        val clean = List(60) { 900.0 + (it % 4) * 5.0 }
        val corrupted = clean.toMutableList()
        corrupted[10] = 180.0   // impossible low (<280 ms)
        corrupted[25] = 2800.0  // impossible high (>2200 ms)
        corrupted[40] = 1450.0  // ectopic jump (>20% above local median ~907 ms)

        val filtered = HrvAnalysisEngine.filterArtifacts(corrupted)
        assertEquals(setOf(10, 25, 40), filtered.artifactIndices)
        assertEquals(5.0f, filtered.artifactPct, 0.1f)
        // Interpolated values should sit cleanly near ~905 ms
        assertTrue(filtered.cleanedRrMs[10] in 895.0..920.0)
        assertTrue(filtered.cleanedRrMs[25] in 895.0..920.0)
        assertTrue(filtered.cleanedRrMs[40] in 895.0..920.0)
    }

    @Test
    fun `4Hz FFT spectral analysis recovers synthetic HF respiration peak and LF Mayer peak accurately`() {
        // Pure 0.25 Hz (15 breaths/min) HF sinusoid sampled beat-by-beat around 800 ms
        val hfSeries = mutableListOf<Double>()
        var t = 0.0
        while (t < 120.0) {
            val rr = 800.0 + 45.0 * sin(2.0 * PI * 0.25 * t)
            hfSeries.add(rr)
            t += rr / 1000.0
        }
        val hfRes = HrvAnalysisEngine.analyze(hfSeries)!!
        assertTrue("HF should dominate LF for 0.25Hz wave: hf=${hfRes.spectral.hfPowerMs2} lf=${hfRes.spectral.lfPowerMs2}",
            hfRes.spectral.hfPowerMs2 > hfRes.spectral.lfPowerMs2 * 5f)
        assertEquals(15.0f, hfRes.spectral.edrBreathsPerMin, 1.0f)

        // Pure 0.10 Hz (6 breaths/min resonance) LF sinusoid -> should yield high LF power & high coherence at 6 bpm!
        val lfSeries = mutableListOf<Double>()
        t = 0.0
        while (t < 120.0) {
            val rr = 900.0 + 60.0 * sin(2.0 * PI * 0.10 * t)
            lfSeries.add(rr)
            t += rr / 1000.0
        }
        val lfRes = HrvAnalysisEngine.analyze(lfSeries)!!
        assertTrue("LF should dominate HF for 0.10Hz wave: lf=${lfRes.spectral.lfPowerMs2} hf=${lfRes.spectral.hfPowerMs2}",
            lfRes.spectral.lfPowerMs2 > lfRes.spectral.hfPowerMs2 * 4f)
        val coherence = HrvAnalysisEngine.computeBreathingCoherence(lfSeries, targetBreathsPerMin = 6.0f)
        assertTrue("Expected high RSA coherence >= 80, got $coherence", coherence >= 80)
    }

    @Test
    fun `clinical simulator series yields physiologically sane HRV, DFA-alpha1, and Baevsky SI`() {
        val rr = ClinicalSignalSimulator.generateRrSeries(durationSec = 90, baseHrBpm = 56.0, seed = 7L)
        val analysis = HrvAnalysisEngine.analyze(rr)
        assertNotNull(analysis)
        assertEquals(56f, analysis!!.meanHrBpm, 2.5f)
        assertTrue(analysis.rmssdMs in 20f..140f)
        assertTrue(analysis.baevskyStressIndex in 15f..400f)
        assertTrue(analysis.dfaAlpha1 in 0.2f..1.8f)
        assertTrue(analysis.hrvScore0to100 in 40..95)
    }

    @Test
    fun `artifact filter catches 3-to-5 beat consecutive motion-artifact bursts and handles 30min recordings`() {
        val clean = List(80) { 900.0 + (it % 4) * 5.0 }
        val burstCorrupted = clean.toMutableList()
        // Inject a 5-beat consecutive strap-slip burst (1450 ms, inside physiological bounds 280..2200)
        for (i in 35..39) burstCorrupted[i] = 1450.0

        val filtered = HrvAnalysisEngine.filterArtifacts(burstCorrupted)
        assertEquals(setOf(35, 36, 37, 38, 39), filtered.artifactIndices)
        for (i in 35..39) {
            assertTrue("Interpolated burst beat $i should return near ~905 ms, got ${filtered.cleanedRrMs[i]}",
                filtered.cleanedRrMs[i] in 895.0..925.0)
        }

        // Long 35-minute recording (~2100 beats) must analyze cleanly with finite spectral & DFA metrics
        val longSeries = ClinicalSignalSimulator.generateRrSeries(durationSec = 2100, baseHrBpm = 60.0, seed = 99L)
        assertTrue(longSeries.size > 2000)
        val longAnalysis = HrvAnalysisEngine.analyze(longSeries)
        assertNotNull(longAnalysis)
        assertTrue(longAnalysis!!.rmssdMs.isFinite() && longAnalysis.rmssdMs > 5f)
        assertTrue(longAnalysis.dfaAlpha1.isFinite())
        assertTrue(longAnalysis.spectral.totalPowerMs2.isFinite() && longAnalysis.spectral.totalPowerMs2 > 0f)
    }

    @Test
    fun `empty, short, and NaN inputs degrade cleanly without crashing`() {
        assertNull(HrvAnalysisEngine.analyze(emptyList()))
        assertNull(HrvAnalysisEngine.analyze(listOf(800.0, 810.0, 820.0)))
        assertNull(HrvAnalysisEngine.analyze(listOf(Double.NaN, Double.POSITIVE_INFINITY, 50.0, 5000.0)))
        assertEquals(0, HrvAnalysisEngine.computeBreathingCoherence(emptyList()))
    }
}
